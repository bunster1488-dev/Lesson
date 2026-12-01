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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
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

    fun sync(context: Context) {
        val app = context.applicationContext
        scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { buildSchedulePayload(app).toByteArray(Charsets.UTF_8) }
                if (bytes.size > MAX_MESSAGE_BYTES) return@launch
                val nodeApi = Wearable.getNodeApi(app)
                val messageApi = Wearable.getMessageApi(app)
                val nodes = nodeApi.connectedNodes.await()
                nodes.forEach { node ->
                    installListener(app, node)
                    if (!nodeApi.isWearAppInstalled(node.id).await()) return@forEach
                    val auth = Wearable.getAuthApi(app)
                    val allowed = runCatching { auth.checkPermission(node.id, Permission.DEVICE_MANAGER).await() }.getOrDefault(false)
                    val granted = allowed || runCatching {
                        auth.requestPermission(node.id, Permission.DEVICE_MANAGER).await()
                            .any { it.name == Permission.DEVICE_MANAGER.name }
                    }.getOrDefault(false)
                    if (granted) messageApi.sendMessage(node.id, bytes).await()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The Vela link is opportunistic; the watch keeps its last good schedule offline.
            }
        }
    }

    private fun installListener(context: Context, node: Node) {
        if (listeners.containsKey(node.id)) return
        val listener = OnMessageReceivedListener { nodeId, bytes ->
            val request = runCatching { JSONObject(String(bytes, Charsets.UTF_8)).optString("type") }.getOrNull()
            if (request == "lesson.request") syncNode(context, nodeId)
        }
        if (listeners.putIfAbsent(node.id, listener) == null) {
            Wearable.getMessageApi(context).addListener(node.id, listener)
        }
    }

    private fun syncNode(context: Context, nodeId: String) {
        scope.launch {
            runCatching {
                val payload = buildSchedulePayload(context).toByteArray(Charsets.UTF_8)
                if (payload.size <= MAX_MESSAGE_BYTES) Wearable.getMessageApi(context).sendMessage(nodeId, payload).await()
            }
        }
    }

    private suspend fun buildSchedulePayload(context: Context): String {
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
