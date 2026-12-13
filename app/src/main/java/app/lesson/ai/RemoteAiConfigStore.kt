package app.lesson.ai

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.lesson.system.WearChatPhone
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

data class RemoteAiConfig(val endpoint: String, val model: String, val apiKey: String)
data class RemoteAiPublicConfig(val endpoint: String, val model: String)
data class RemoteAiNamedProvider(val name: String, val endpoint: String, val model: String)

internal data class RemoteAiProviderCatalog(
    val active: RemoteAiPublicConfig?,
    val diary: RemoteAiPublicConfig?,
    val named: List<RemoteAiNamedProvider>,
)

/** BYOK settings. The API secret is encrypted with a non-exportable Android Keystore key. */
object RemoteAiConfigStore {
    private const val PREFS = "remote_ai_provider"
    private const val ALIAS = "lesson.remote_ai.aes"

    fun isConfigured(context: Context): Boolean = runCatching { load(context) != null }.getOrDefault(false)
    fun isEnabled(context: Context) = preferences(context).getBoolean("enabled", false)
    internal fun hasSavedChatProvider(context: Context) =
        loadPublic(context) != null || namedProviders(context).isNotEmpty()

    fun load(context: Context, diary: Boolean = false): RemoteAiConfig? {
        val stored = preferences(context, diary).all
        val identity = stored.providerIdentity() ?: return null
        val encoded = stored["secret"] as? String ?: return null
        return RemoteAiConfig(identity.endpoint, identity.model, decrypt(encoded))
    }

    /** Public metadata stays available even if the secret needs to be entered again. */
    internal fun storedIdentity(context: Context, diary: Boolean = false) =
        preferences(context, diary).all.providerIdentity()

    fun loadPublic(context: Context, diary: Boolean = false): RemoteAiPublicConfig? {
        val stored = preferences(context, diary).all
        if ((stored["secret"] as? String).isNullOrBlank()) return null
        return stored.providerIdentity()
    }

    internal fun catalog(context: Context) = RemoteAiProviderCatalog(
        storedIdentity(context), storedIdentity(context, diary = true), namedProviders(context),
    )

    internal fun observeCatalog(context: Context) = callbackFlow {
        val active = preferences(context)
        val diary = preferences(context, diary = true)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(catalog(context)) }
        active.registerOnSharedPreferenceChangeListener(listener)
        diary.registerOnSharedPreferenceChangeListener(listener)
        trySend(catalog(context))
        awaitClose {
            active.unregisterOnSharedPreferenceChangeListener(listener)
            diary.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }.distinctUntilChanged()

    @Synchronized
    fun save(
        context: Context, endpointInput: String, modelInput: String, apiKeyInput: String,
        diary: Boolean = false, preserveReplacedKey: Boolean = false,
    ) {
        val (endpoint, model, key) = validate(endpointInput, modelInput, apiKeyInput)
        val prefs = preferences(context, diary)
        val stored = prefs.all
        val previous = stored.providerIdentity()
        val previousSecret = stored["secret"] as? String
        val previousKey = if (diary) null else previousSecret?.let { runCatching { decrypt(it) }.getOrNull() }
        val edit = prefs.edit()
        // A valid active credential remains available when another provider or model replaces it.
        if (previous != null && previousSecret != null && previousKey != null &&
            (previous.endpoint != endpoint || previous.model != model || preserveReplacedKey && previousKey != key)) {
            val entries = namedEntries(prefs)
            val matching = entries.objects().any { entry ->
                entry.optString("endpoint") == previous.endpoint &&
                    entry.optString("model") == previous.model &&
                    (entry.optString("secret") == previousSecret || runCatching {
                        decrypt(entry.getString("secret")) == previousKey
                    }.getOrDefault(false))
            }
            if (!matching) {
                val host = runCatching { java.net.URI(previous.endpoint).host }.getOrNull() ?: previous.endpoint
                val label = "$host · ${previous.model}".take(40)
                val name = generateSequence(1) { it + 1 }.map {
                    if (it == 1) label else "${label.take(30)} ($it)"
                }.first { candidate -> entries.objects().none { it.optString("name").equals(candidate, ignoreCase = true) } }
                entries.put(namedEntry(name, previous.endpoint, previous.model, previousSecret))
                edit.putString("named-providers", entries.toString())
            }
        }
        check(edit.putString("endpoint", endpoint).putString("model", model)
            .putString("secret", encrypt(key)).commit()) { "Не удалось сохранить настройки API." }
    }

    /** A broken row must not hide the other saved providers. */
    fun namedProviders(context: Context): List<RemoteAiNamedProvider> = runCatching {
        namedEntries(preferences(context)).objects().mapNotNull { entry ->
            val name = entry.optString("name")
            val endpoint = entry.optString("endpoint")
            val model = entry.optString("model")
            if (name.isBlank() || endpoint.isBlank() || model.isBlank()) null
            else RemoteAiNamedProvider(name, endpoint, model)
        }.sortedBy { it.name.lowercase() }.toList()
    }.getOrDefault(emptyList())

    @Synchronized
    fun saveNamed(
        context: Context, nameInput: String, endpoint: String, model: String, apiKey: String,
        replaceExisting: Boolean = true,
    ) {
        val name = nameInput.trim().take(40)
        require(name.isNotBlank()) { "Укажите название провайдера." }
        val config = validate(endpoint, model, apiKey)
        val prefs = preferences(context)
        val entries = namedEntries(prefs)
        require(replaceExisting || entries.objects().none { it.optString("name").equals(name, ignoreCase = true) })
        val next = withoutNamed(entries, name)
        next.put(namedEntry(name, config.endpoint, config.model, encrypt(config.apiKey)))
        check(prefs.edit().putString("named-providers", next.toString()).commit()) { "Не удалось сохранить провайдера." }
    }

    fun loadNamed(context: Context, name: String): RemoteAiConfig? = runCatching {
        namedEntries(preferences(context)).objects()
            .firstOrNull { it.optString("name").equals(name, ignoreCase = true) }
            ?.let { RemoteAiConfig(it.getString("endpoint"), it.getString("model"), decrypt(it.getString("secret"))) }
    }.getOrNull()

    internal fun savedKeyForEndpoint(context: Context, endpoint: String, name: String? = null, diary: Boolean = false): String? {
        val target = endpoint.trim().trimEnd('/')
        val identity = if (name == null) storedIdentity(context, diary)
            else namedProviders(context).firstOrNull { it.name.equals(name, ignoreCase = true) }?.let {
                RemoteAiPublicConfig(it.endpoint, it.model)
            }
        if (identity?.endpoint != target) return null
        return runCatching {
            val saved = if (name == null) load(context, diary) else loadNamed(context, name)
            saved?.takeIf { it.endpoint == target }?.apiKey
        }.getOrNull()
    }

    @Synchronized
    fun deleteNamed(context: Context, name: String) {
        val prefs = preferences(context)
        val next = withoutNamed(namedEntries(prefs), name)
        prefs.edit().putString("named-providers", next.toString()).apply()
    }

    private fun Map<String, *>.providerIdentity(): RemoteAiPublicConfig? {
        val endpoint = (get("endpoint") as? String)?.takeIf(String::isNotBlank) ?: return null
        val model = (get("model") as? String)?.takeIf(String::isNotBlank) ?: return null
        return RemoteAiPublicConfig(endpoint, model)
    }

    private fun namedEntries(prefs: SharedPreferences) = JSONArray(prefs.getString("named-providers", "[]"))
    private fun JSONArray.objects() = (0 until length()).asSequence().mapNotNull(::optJSONObject)

    private fun withoutNamed(entries: JSONArray, name: String) = JSONArray().apply {
        for (i in 0 until entries.length()) {
            if (entries.optJSONObject(i)?.optString("name")?.equals(name, ignoreCase = true) != true) {
                put(entries.opt(i))
            }
        }
    }

    private fun namedEntry(name: String, endpoint: String, model: String, secret: String) =
        JSONObject().put("name", name).put("endpoint", endpoint).put("model", model).put("secret", secret)

    internal fun validate(endpointInput: String, modelInput: String, apiKeyInput: String): RemoteAiConfig {
        val endpoint = endpointInput.trim().trimEnd('/')
        val model = modelInput.trim()
        val key = apiKeyInput.trim()
        val uri = java.net.URI(endpoint)
        require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() &&
            uri.userInfo == null && uri.rawQuery == null && uri.rawFragment == null) {
            "Укажите HTTPS-адрес провайдера без параметров и учётных данных."
        }
        require(endpoint.length <= 500 && model.length in 1..200 && (key == "free" || key.length in 8..512)) {
            "Проверьте адрес, модель и API-ключ."
        }
        return RemoteAiConfig(endpoint, model, key)
    }

    fun clearDiary(context: Context) {
        preferences(context, diary = true).edit().clear().apply()
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        check(!enabled || isConfigured(context) ||
            namedProviders(context).any { loadNamed(context, it.name) != null }) {
            "Сначала укажите адрес, модель и API-ключ."
        }
        if (isEnabled(context) == enabled) return
        preferences(context).edit().putBoolean("enabled", enabled).apply()
        WearChatPhone.globalCloudChanged(context)
    }

    @Synchronized
    fun clear(context: Context) {
        val wasEnabled = isEnabled(context)
        preferences(context).edit().remove("endpoint").remove("model").remove("secret").putBoolean("enabled", false).apply()
        if (wasEnabled) WearChatPhone.globalCloudChanged(context)
    }

    fun hasSearchKey(context: Context): Boolean = searchPreferences(context).contains("tavily")

    fun loadSearchKey(context: Context): String? =
        searchPreferences(context).getString("tavily", null)?.let(::decrypt)

    fun saveSearchKey(context: Context, input: String) {
        val key = input.trim()
        require(key.startsWith("tvly-") && key.length in 16..256 && key.none(Char::isWhitespace))
        check(searchPreferences(context).edit().putString("tavily", encrypt(key)).commit())
    }

    fun clearSearchKey(context: Context) {
        check(searchPreferences(context).edit().remove("tavily").commit())
    }

    private fun searchPreferences(context: Context) =
        context.getSharedPreferences("lesson-web-search", Context.MODE_PRIVATE)

    private fun decrypt(value: String): String {
        val data = Base64.decode(value, Base64.NO_WRAP)
        require(data.size > 12) { "Сохранённый API-ключ повреждён." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(createIfMissing = false), GCMParameterSpec(128, data.copyOfRange(0, 12)))
        return cipher.doFinal(data.copyOfRange(12, data.size)).toString(Charsets.UTF_8)
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey(createIfMissing = true))
        return Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    @Synchronized
    private fun secretKey(createIfMissing: Boolean): SecretKey {
        val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        check(createIfMissing) { "Сохранённый API-ключ недоступен." }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build())
        }.generateKey()
    }

    private fun preferences(context: Context, diary: Boolean = false) =
        context.applicationContext.getSharedPreferences(if (diary) "${PREFS}_diary" else PREFS, Context.MODE_PRIVATE)
}
