package app.lesson.system

import android.content.Context
import app.lesson.data.LessonDatabase
import app.lesson.data.LessonTimetable
import app.lesson.data.ScheduleChangeResolver
import app.lesson.ui.PreferencesStore
import com.xiaomi.xms.wearable.Wearable
import com.xiaomi.xms.wearable.auth.Permission
import com.xiaomi.xms.wearable.message.OnMessageReceivedListener
import com.xiaomi.xms.wearable.node.Node
import com.xiaomi.xms.wearable.tasks.Task
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Small, offline-first schedule bridge for the Xiaomi Vela companion app. */
object WearScheduleSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val listeners = ConcurrentHashMap<String, OnMessageReceivedListener>()
    @Volatile private var automaticSyncJob: Job? = null
    private const val STATE_PREFS = "lesson-wear-link"
    private const val KEY_ENABLED = "sync-enabled"
    private const val KEY_PERMISSION_REQUESTED = "device-permission-requested"
    private const val WEAR_APP_ENTRY = "/pages/index"

    /** User's explicit first connection; after permission, timetable edits sync automatically. */
    fun sync(context: Context, onResult: (WatchSyncResult) -> Unit = {}) {
        val app = context.applicationContext
        app.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, true).apply()
        syncConnectedNodes(
            app,
            requestPermission = true,
            forcePermissionPrompt = true,
            launchWearApp = true,
            onResult = onResult
        )
    }

    fun syncIfEnabled(context: Context) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_ENABLED, true).apply()
        synchronized(this) {
            if (automaticSyncJob?.isActive == true) return
            automaticSyncJob = scope.launch {
                try {
                    // Mi Fitness may expose the connected band a few seconds after Lesson resumes.
                    // Retry briefly with backoff, then stop to avoid background battery drain.
                    var waitMillis = 5_000L
                    repeat(6) { attempt ->
                        val result = syncConnectedNodesOnce(app, requestPermission = true)
                        if (result == WatchSyncResult.SENT) return@launch
                        if (result == WatchSyncResult.PERMISSION_REQUIRED) {
                            // Let the next foreground entry ask again if the user dismissed
                            // the first prompt; they should not need to hunt through Settings.
                            prefs.edit().putBoolean(KEY_PERMISSION_REQUESTED, false).apply()
                            return@launch
                        }
                        if (attempt < 5) {
                            delay(waitMillis)
                            waitMillis = (waitMillis * 2).coerceAtMost(30_000L)
                        }
                    }
                } finally {
                    synchronized(this@WearScheduleSync) { automaticSyncJob = null }
                }
            }
        }
    }

    private fun syncConnectedNodes(
        app: Context,
        requestPermission: Boolean,
        forcePermissionPrompt: Boolean = false,
        launchWearApp: Boolean = false,
        onResult: ((WatchSyncResult) -> Unit)? = null
    ) {
        scope.launch {
            val result = syncConnectedNodesOnce(app, requestPermission, forcePermissionPrompt, launchWearApp)
            onResult?.let { withContext(Dispatchers.Main) { it(result) } }
        }
    }

    private suspend fun syncConnectedNodesOnce(
        app: Context,
        requestPermission: Boolean,
        forcePermissionPrompt: Boolean = false,
        launchWearApp: Boolean = false
    ): WatchSyncResult {
        var sent = 0
        var missingApp = false
        var missingPermission = false
        try {
            val bytes = buildSchedulePayload(app).toByteArray(Charsets.UTF_8)
            if (bytes.size > MAX_MESSAGE_BYTES) return WatchSyncResult.FAILED
            val nodeApi = Wearable.getNodeApi(app)
            val messageApi = Wearable.getMessageApi(app)
            val nodes = nodeApi.connectedNodes.await()
            if (nodes.isEmpty()) {
                // Mi Fitness being installed (or showing the band as paired) does not mean
                // it has exposed an XMS interconnect node to this third-party app. Keep this
                // distinct from “Mi Fitness missing” so we don't send the user in circles.
                return if (hasMiFitness(app)) WatchSyncResult.XMS_NODE_UNAVAILABLE
                else WatchSyncResult.MI_FITNESS_MISSING
            }
            nodes.forEach { node ->
                if (!nodeApi.isWearAppInstalled(node.id).await()) {
                    missingApp = true
                    return@forEach
                }
                val statePrefs = app.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)
                val shouldPrompt = requestPermission && (forcePermissionPrompt || !statePrefs.getBoolean(KEY_PERMISSION_REQUESTED, false))
                val auth = Wearable.getAuthApi(app)
                val allowed = runCatching { auth.checkPermission(node.id, Permission.DEVICE_MANAGER).await() }.getOrDefault(false)
                val granted = allowed || shouldPrompt && runCatching {
                    statePrefs.edit().putBoolean(KEY_PERMISSION_REQUESTED, true).apply()
                    auth.requestPermission(node.id, Permission.DEVICE_MANAGER).await()
                        .any { it.name == Permission.DEVICE_MANAGER.name }
                }.getOrDefault(false)
                if (granted) {
                    // Match the proven interconnect flow: on an explicit sync, open the
                    // Vela page, await listener registration, and only then send data.
                    if (launchWearApp) {
                        runCatching { nodeApi.launchWearApp(node.id, WEAR_APP_ENTRY).await() }
                    }
                    installListener(app, node)
                    messageApi.sendMessage(node.id, bytes).await()
                    sent += 1
                } else missingPermission = true
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The watch retains its last good schedule while the phone retries on resume.
            return if (hasMiFitness(app)) WatchSyncResult.FAILED else WatchSyncResult.MI_FITNESS_MISSING
        }
        return when {
            sent > 0 -> WatchSyncResult.SENT
            missingApp -> WatchSyncResult.WATCH_APP_MISSING
            missingPermission -> WatchSyncResult.PERMISSION_REQUIRED
            else -> WatchSyncResult.NO_CONNECTED_DEVICE
        }
    }

    private fun hasMiFitness(context: Context): Boolean {
        @Suppress("DEPRECATION")
        return listOf("com.xiaomi.wearable", "com.mi.health").any { packageName ->
            runCatching { context.packageManager.getPackageInfo(packageName, 0) }.isSuccess
        }
    }

    private suspend fun installListener(context: Context, node: Node) {
        if (listeners.containsKey(node.id)) return
        val listener = OnMessageReceivedListener { nodeId, bytes ->
            val request = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull()
            if (request?.optString("type") == "lesson.request" && context.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)) {
                syncNode(context, nodeId, request.optLong("sentAt", 0L))
            }
        }
        if (listeners.putIfAbsent(node.id, listener) == null) {
            try {
                Wearable.getMessageApi(context).addListener(node.id, listener).await()
            } catch (error: Exception) {
                listeners.remove(node.id, listener)
                throw error
            }
        }
    }

    private fun syncNode(context: Context, nodeId: String, requestSentAt: Long) {
        scope.launch {
            runCatching {
                if (!Wearable.getAuthApi(context).checkPermission(nodeId, Permission.DEVICE_MANAGER).await()) return@runCatching
                val payload = buildSchedulePayload(context, requestSentAt).toByteArray(Charsets.UTF_8)
                if (payload.size <= MAX_MESSAGE_BYTES) Wearable.getMessageApi(context).sendMessage(nodeId, payload).await()
            }
        }
    }

    private suspend fun buildSchedulePayload(context: Context, requestSentAt: Long = 0L): String {
        val dao = LessonDatabase.get(context).dao()
        val lessons = dao.allLessons()
        val subjects = dao.allSubjects()
        val prefs = PreferencesStore(context).flow.first()
        val closures = dao.allLessonDayClosures().mapTo(mutableSetOf()) { it.epochDay }.apply { addAll(prefs.awayDays) }
        val overrides = dao.allTemporaryBellOverrides().associateBy { it.epochDay }
        val changes = dao.allScheduleChanges()
        val today = LocalDate.now()
        val days = JSONArray()
        for (offset in 0..13) {
            val date = today.plusDays(offset.toLong())
            val epochDay = date.toEpochDay()
            val base = LessonTimetable.lessonsOn(lessons, date, epochDay in closures, overrides[epochDay])
            val effective = ScheduleChangeResolver.effective(base, subjects, date, prefs.schoolClass, changes)
            val entries = JSONArray()
            if (epochDay !in prefs.awayDays) effective.lessons.forEachIndexed { index, lesson ->
                val subject = effective.replacementSubjectsByLessonId[lesson.id]?.name
                    ?: subjects.firstOrNull { it.id == lesson.subjectId }?.name.orEmpty()
                if (subject.isNotBlank()) entries.put(
                    JSONObject()
                        .put("subject", subject.take(80))
                        .put("start", lesson.startMinute)
                        .put("end", lesson.startMinute + lesson.durationMinutes)
                        .put("number", index + 1)
                )
            }
            days.put(JSONObject().put("date", date.toString()).put("lessons", entries))
        }
        return JSONObject()
            .put("type", "lesson.schedule")
            .put("version", 1)
            .put("generatedAt", System.currentTimeMillis())
            .put("requestSentAt", requestSentAt)
            .put("timezone", ZoneId.systemDefault().id)
            .put("days", days)
            .toString()
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { continuation ->
        addOnSuccessListener { value -> if (continuation.isActive) continuation.resume(value) }
        addOnFailureListener { error -> if (continuation.isActive) continuation.resumeWithException(error) }
    }

    private const val MAX_MESSAGE_BYTES = 48 * 1024
}

enum class WatchSyncResult { SENT, MI_FITNESS_MISSING, XMS_NODE_UNAVAILABLE, NO_CONNECTED_DEVICE, WATCH_APP_MISSING, PERMISSION_REQUIRED, FAILED }
