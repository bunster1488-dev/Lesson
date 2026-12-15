package app.lesson.data

import android.content.Context
import android.util.Base64
import androidx.room.withTransaction
import app.lesson.ai.LessonChatStore
import app.lesson.ai.LessonStudySessionCodec
import app.lesson.alarmless.AlarmLessBackup
import app.lesson.lessupdate.LessUpdateStore
import app.lesson.lessupdate.StudyReminder
import app.lesson.ai.RemoteAiConfig
import app.lesson.ai.RemoteAiConfigStore
import app.lesson.diary.CloudVisionOcr
import app.lesson.ui.PreferencesStore
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal object PortableLessonBackup {
    private const val FORMAT = "lesson-encrypted-backup"
    const val MAX_FILE_BYTES = 32 * 1024 * 1024

    data class Provider(val slot: String, val name: String, val config: RemoteAiConfig)
    data class Snapshot(
        val school: String,
        val settings: JSONObject,
        val chats: JSONArray,
        val studySessions: List<LessonAiSessionEntity>,
        val providers: List<Provider>,
        val cloudVision: String?,
        val remoteEnabled: Boolean,
        val alarmLess: AlarmLessBackup.Snapshot? = null,
        val lessUpdate: List<StudyReminder>? = null,
    )

    fun isEncrypted(text: String) = parseArchiveJson(text).optString("format") == FORMAT

    suspend fun export(context: Context, repository: LessonRepository, password: String): String {
        val school = repository.exportJson()
        val settings = PreferencesStore(context).backupSettings()
        val chats = LessonChatStore(context).snapshot()
        val studySessions = LessonDatabase.get(context).dao().recentAiSessions()
        val providers = JSONArray()
        fun add(slot: String, config: RemoteAiConfig, name: String = "") {
            providers.put(JSONObject().put("slot", slot).put("name", name)
                .put("endpoint", config.endpoint).put("model", config.model).put("key", config.apiKey))
        }
        RemoteAiConfigStore.load(context)?.let { add("main", it) }
        RemoteAiConfigStore.load(context, diary = true)?.let { add("diary", it) }
        RemoteAiConfigStore.namedProviders(context).forEach {
            add("named", checkNotNull(RemoteAiConfigStore.loadNamed(context, it.name)), it.name)
        }
        val payload = JSONObject()
            .put("school", school)
            .put("settings", settings)
            .put("chats", chats)
            .put("alarmLess", AlarmLessBackup.encode(context, LessonRepository.parseBackup(school)))
            .put("lessUpdate", LessUpdateStore.get(context).backup())
            .put("studySessions", JSONArray().apply {
                studySessions.forEach {
                    put(JSONObject().put("id", it.sessionKey).put("subject", it.subjectId)
                        .put("updatedAt", it.updatedAt).put("payload", it.payload))
                }
            })
            .put("providers", providers)
            .put("remoteEnabled", RemoteAiConfigStore.isEnabled(context))
            .put("cloudVision", CloudVisionOcr.decryptKey(context) ?: JSONObject.NULL)
        return seal(payload.toString(), password)
    }

    internal fun seal(payload: String, password: String): String {
        require(password.length >= 8)
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val cipher = cipher(Cipher.ENCRYPT_MODE, password, salt, iv)
        return JSONObject().put("format", FORMAT).put("version", 1)
            .put("salt", encode(salt)).put("iv", encode(iv))
            .put("data", encode(cipher.doFinal(payload.toByteArray(Charsets.UTF_8))))
            .toString().also { require(it.length <= MAX_FILE_BYTES) }
    }

    internal fun unseal(text: String, password: String): String {
        val envelope = parseArchiveJson(text)
        require(envelope.getString("format") == FORMAT && envelope.getInt("version") == 1)
        val salt = Base64.decode(envelope.getString("salt"), Base64.NO_WRAP)
        val iv = Base64.decode(envelope.getString("iv"), Base64.NO_WRAP)
        require(salt.size == 16 && iv.size == 12)
        val cipher = cipher(Cipher.DECRYPT_MODE, password, salt, iv)
        return cipher.doFinal(Base64.decode(envelope.getString("data"), Base64.NO_WRAP)).toString(Charsets.UTF_8)
    }

    fun open(text: String, password: String): Snapshot {
        val payload = parseArchiveJson(unseal(text, password))
        val school = payload.getString("school")
        val settings = payload.getJSONObject("settings")
        PreferencesStore.validateBackupSettings(settings)
        val chats = payload.getJSONArray("chats")
        LessonChatStore.decode(chats)
        val sessions = payload.getJSONArray("studySessions")
        require(sessions.length() <= 8)
        val studySessions = List(sessions.length()) { i ->
            val session = sessions.getJSONObject(i)
            val row = LessonAiSessionEntity(session.getString("id"), session.getLong("subject"),
                session.getLong("updatedAt"), session.getString("payload"))
            LessonRepository.checkJsonDepth(row.payload)
            val decoded = LessonStudySessionCodec.decodeAll(row.payload).singleOrNull()
            require(decoded != null && decoded.key == row.sessionKey && decoded.subjectId == row.subjectId)
            row
        }
        require(studySessions.distinctBy { it.sessionKey }.size == studySessions.size)
        val profiles = payload.getJSONArray("providers")
        val providers = List(profiles.length()) { i ->
            val item = profiles.getJSONObject(i)
            val slot = item.getString("slot")
            val name = item.getString("name")
            require(slot in setOf("main", "diary", "named") && (slot != "named" || name.isNotBlank()))
            Provider(slot, name, RemoteAiConfigStore.validate(item.getString("endpoint"), item.getString("model"), item.getString("key")))
        }
        val cloudVision = if (payload.isNull("cloudVision")) null else payload.getString("cloudVision")
        require(cloudVision == null || cloudVision.trim().length in 20..512)
        val schoolData = if (payload.has("alarmLess") || payload.has("lessUpdate")) LessonRepository.parseBackup(school) else null
        val alarms = payload.takeIf { it.has("alarmLess") }?.getJSONObject("alarmLess")
            ?.let { AlarmLessBackup.decode(it, requireNotNull(schoolData)) }
        val reminders = payload.takeIf { it.has("lessUpdate") }?.getJSONArray("lessUpdate")?.let { list ->
            require(list.length() <= 128)
            val decks = requireNotNull(schoolData).lessCardsDecks.mapTo(hashSetOf()) { it.id }
            List(list.length()) { index ->
                StudyReminder.read(list.getJSONObject(index)).also { require(it.deckId == null || it.deckId in decks) }
            }.also { items -> require(items.distinctBy { it.id }.size == items.size) }
        }
        return Snapshot(school, settings, chats, studySessions, providers, cloudVision, payload.getBoolean("remoteEnabled"),
            alarmLess = alarms, lessUpdate = reminders)
    }

    private fun parseArchiveJson(text: String): JSONObject {
        require(text.length <= MAX_FILE_BYTES)
        LessonRepository.checkJsonDepth(text)
        return JSONObject(text)
    }

    suspend fun restore(context: Context, snapshot: Snapshot) {
        PreferencesStore(context).restoreSettings(snapshot.settings)
        LessonChatStore(context).restore(snapshot.chats)
        StudySessionImports.merge(LessonDatabase.get(context), snapshot.studySessions)
        snapshot.providers.forEach { (slot, name, config) ->
            if (slot == "named") RemoteAiConfigStore.saveNamed(context, name, config.endpoint, config.model, config.apiKey)
            else RemoteAiConfigStore.save(context, config.endpoint, config.model, config.apiKey, diary = slot == "diary")
        }
        if (snapshot.providers.any { it.slot == "main" || it.slot == "named" }) {
            RemoteAiConfigStore.setEnabled(context, snapshot.remoteEnabled)
        }
        snapshot.cloudVision?.let { CloudVisionOcr.saveKey(context, it) }
        snapshot.alarmLess?.let { AlarmLessBackup.restore(context, it) }
        snapshot.lessUpdate?.let { LessUpdateStore.get(context).restore(it) }
    }

    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun cipher(mode: Int, password: String, salt: ByteArray, iv: ByteArray): Cipher {
        val passwordChars = password.toCharArray()
        val spec = PBEKeySpec(passwordChars, salt, 600_000, 256)
        passwordChars.fill('\u0000')
        val bytes = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(bytes, "AES"), GCMParameterSpec(128, iv))
                updateAAD(FORMAT.toByteArray(Charsets.UTF_8))
            }
        } finally {
            bytes.fill(0)
        }
    }
}

/** Serialize a confirmed portable merge with the final write of a pending lesson draft. */
internal object StudySessionImports {
    // StateFlow can conflate several quick imports. Stamp only the keys each merge actually wrote.
    class Revision(private val stamps: Map<String, Any> = emptyMap()) {
        fun merged(rows: List<LessonAiSessionEntity>): Revision {
            val stamp = Any()
            return Revision(stamps + rows.associate { it.sessionKey to stamp })
        }

        fun replaced(key: String, since: Revision?): Boolean =
            since != null && since.stamps[key] !== stamps[key]
    }

    private val lock = Mutex()
    private val current = MutableStateFlow(Revision())
    val changes = current.asStateFlow()

    suspend fun merge(database: LessonDatabase, rows: List<LessonAiSessionEntity>) {
        if (rows.isEmpty()) return // An empty portable list is not a delete.
        lock.withLock {
            val next = current.value.merged(rows)
            // Do not let cancellation between a Room commit and publication re-enable stale writes.
            withContext(NonCancellable) {
                database.withTransaction { rows.forEach { database.dao().upsertAiSession(it) } }
                current.value = next
            }
        }
    }

    suspend fun save(key: String, since: Revision?, write: suspend () -> Unit) {
        lock.withLock {
            if (!current.value.replaced(key, since)) write()
        }
    }
}
