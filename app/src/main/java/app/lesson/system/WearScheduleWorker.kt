package app.lesson.system

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.xiaomi.xms.wearable.Wearable
import com.xiaomi.xms.wearable.auth.Permission
import com.xiaomi.xms.wearable.exception.AppNotInstalledException
import com.xiaomi.xms.wearable.exception.PermissionDeniedException
import com.xiaomi.xms.wearable.message.OnMessageReceivedListener
import com.xiaomi.xms.wearable.tasks.Task
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class WearScheduleWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext
        if (!WearConnection.enabled(app)) return@withContext Result.success()
        lock.withLock {
            val prefs = preferences(app)
            val openStudy = inputData.getBoolean("open-study", false) && runAttemptCount == 0
            val timetable = readTransfer(app) { WearScheduleSync.snapshot(app) }
            val shelf = readTransfer(app) { WearStudyStore(app).outgoingBody() }
            val timetableDigest = timetable.body?.let(WearScheduleWire::checksum)
            val shelfDigest = shelf.body?.let(WearScheduleWire::checksum)
            val now = System.currentTimeMillis()
            val sendTimetable = timetableDigest != null && (
                inputData.getBoolean("force", false) || prefs.getString("confirmed-digest", null) != timetableDigest ||
                    now - prefs.getLong("confirmed-at", 0) !in 0 until 6 * 60 * 60 * 1000L
                )
            val sendStudy = shelfDigest != null && (openStudy || prefs.getString("study-confirmed-digest", null) != shelfDigest)
            if (!sendStudy && !sendTimetable) {
                return@withLock if (timetable.failed || shelf.failed) retry() else Result.success()
            }
            var stage = "discovery"
            fun reportConnection(state: String) {
                if (sendTimetable) report(state)
                if (sendStudy) report(state, study = true)
            }
            try {
                reportConnection("connecting")
                val node = withTimeout(10_000) { installedNode(app) }
                if (node == null) {
                    reportConnection("watch-unavailable")
                    return@withLock retry()
                }
                stage = "permission"
                val auth = Wearable.getAuthApi(app)
                if (!withTimeout(7_000) { auth.checkPermission(node, Permission.DEVICE_MANAGER).awaitTask() }) {
                    reportConnection("permission")
                    return@withLock retry()
                }
                if (!WearConnectivityProbe.releasePendingListener()) {
                    reportConnection("listener-busy")
                    return@withLock retry()
                }
                var pending = timetable.failed || shelf.failed
                if (sendStudy) {
                    val sent = deliver(node, checkNotNull(shelf.body), checkNotNull(shelfDigest),
                        WearScheduleWire.Transfer.STUDY, openStudy)
                    pending = pending || !sent
                }
                if (sendTimetable) {
                    val sent = deliver(node, checkNotNull(timetable.body), checkNotNull(timetableDigest),
                        WearScheduleWire.Transfer.SCHEDULE)
                    pending = pending || !sent
                }
                if (WearConnection.enabled(app)) {
                    pending = pending || readTransfer(app) { WearScheduleSync.snapshot(app) } != timetable ||
                        readTransfer(app) { WearStudyStore(app).outgoingBody() } != shelf
                }
                if (pending) retry() else Result.success()
            } catch (_: TimeoutCancellationException) {
                reportConnection("$stage-timeout")
                retry()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                reportConnection("error")
                retry()
            }
        }
    }

    private data class TransferSource(val body: String?, val failed: Boolean = false)

    private suspend fun readTransfer(context: Context, read: suspend () -> String?): TransferSource = try {
        TransferSource(if (WearConnection.enabled(context)) read() else null)
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        TransferSource(null, failed = true)
    }

    private suspend fun deliver(
        node: String, body: String, checksum: String, transfer: WearScheduleWire.Transfer, openStudy: Boolean = false,
    ): Boolean {
        val app = applicationContext
        val study = transfer == WearScheduleWire.Transfer.STUDY
        val prefs = preferences(app)
        val revisionKey = if (study) "study-revision" else "revision"
        val outgoingKey = if (study) "study-outgoing-digest" else "outgoing-body"
        val outgoing = if (study) checksum else body
        val confirmedDigest = if (study) "study-confirmed-digest" else "confirmed-digest"
        val confirmedAt = if (study) "study-confirmed-at" else "confirmed-at"
        val stateKey = if (study) "study-state" else "state"
        val previous = prefs.getLong(revisionKey, 0L)
        val revision = if (prefs.getString(outgoingKey, null) == outgoing && previous > 0) previous
            else maxOf(System.currentTimeMillis(), previous + 1)
        val messageId = UUID.randomUUID().toString()
        val delivered = CompletableDeferred<Unit>()
        val ready = CompletableDeferred<Unit>()
        val ackDiagnostics = AckDiagnostics()
        val receive: (String, ByteArray) -> Unit = { from, data ->
            if (openStudy && from == node && WearScheduleWire.studyReady(data)) {
                ready.complete(Unit)
            } else {
                val result = if (from == node) WearScheduleWire.ackResult(data, messageId, revision, checksum, transfer) else null
                ackDiagnostics.record(result)
                if (result == WearScheduleWire.AckResult.MATCHED) delivered.complete(Unit)
            }
        }
        var stage = "listener"
        val chat = chatLink
        try {
            check(prefs.edit().putString(outgoingKey, outgoing).putLong(revisionKey, revision).commit())
            if ((chat == null && !releaseScheduleListener()) || (chat != null && chat.node != node)) {
                report("listener-busy", study)
                return false
            }
            return withTimeout(65_000) {
                try {
                    if (chat == null) {
                        val listener = listen(app, node, receive)
                        scheduleListener = listener
                        withTimeout(7_000) { listener.registration.await() }
                    } else scheduleReceiver = receive
                    if (openStudy && WearConnection.enabled(app)) {
                        openStudyPage(node, ready)
                    }
                    stage = "send"
                    report("sending", study)
                    WearScheduleWire.frames(revision, body, messageId, transfer).forEach { frame ->
                        val sent = transmit(app, node, frame) {
                            WearConnection.enabled(app)
                        }
                        if (!sent) return@withTimeout false
                        delay(25)
                    }
                    stage = "ack"
                    report("waiting-ack", study)
                    withTimeout(10_000) { delivered.await() }
                } finally {
                    scheduleReceiver = null
                    if (!study) ackDiagnostics.writeTo(prefs.edit()).apply()
                    if (chat == null) withContext(NonCancellable) { releaseScheduleListener() }
                }
                check(prefs.edit().putLong(confirmedAt, System.currentTimeMillis())
                    .putString(confirmedDigest, checksum).putString(stateKey, "confirmed").commit())
                true
            }
        } catch (_: TimeoutCancellationException) {
            report(if (stage == "ack") "no-ack" else "$stage-timeout", study)
            return false
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            report("error", study)
            return false
        }
    }

    private suspend fun openStudyPage(node: String, ready: CompletableDeferred<Unit>) {
        val app = applicationContext
        try {
            val launched = withTimeoutOrNull(5_000) {
                Wearable.getNodeApi(app).launchWearApp(node, "hap://app/${app.packageName}/pages/study").awaitTask()
                true
            } == true
            if (launched) withTimeoutOrNull(3_000) { ready.await() }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // A foreground listener may already be available when the firmware declines the launch.
        }
    }

    private fun retry(): Result = if (runAttemptCount < 4) Result.retry() else Result.success()

    private fun report(state: String, study: Boolean = false) {
        val key = if (study) "study-state" else "state"
        preferences(applicationContext).edit().putString(key, state).apply()
    }

    private class AckDiagnostics {
        private val sameNodeCounts = IntArray(WearScheduleWire.AckResult.entries.size)
        private var wrongNode = 0

        @Synchronized
        fun record(result: WearScheduleWire.AckResult?) {
            if (result == null) wrongNode++ else sameNodeCounts[result.ordinal]++
        }

        @Synchronized
        fun writeTo(editor: SharedPreferences.Editor): SharedPreferences.Editor {
            editor.putInt(ACK_WRONG_NODE, wrongNode)
            editor.putInt(ACK_SAME_NODE, sameNodeCounts.sum())
            WearScheduleWire.AckResult.entries.forEach { result ->
                editor.putInt(result.countKey, sameNodeCounts[result.ordinal])
            }
            return editor
        }
    }

    companion object {
        private const val ACK_SAME_NODE = "ack-same-node"
        private const val ACK_WRONG_NODE = "ack-wrong-node"
        private val lock = Mutex()
        private val diagnosticLock = Mutex()
        private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private class ScheduleListener(val registration: Deferred<Unit>, val remove: suspend () -> Unit) {
            var cleanup: Deferred<Boolean>? = null
        }
        private var scheduleListener: ScheduleListener? = null
        private val packetSend = Mutex()
        @Volatile private var scheduleReceiver: ((String, ByteArray) -> Unit)? = null
        @Volatile private var chatLink: ChatLink? = null

        internal class ChatLink internal constructor(val node: String)

        private fun listen(context: Context, node: String, receive: (String, ByteArray) -> Unit): ScheduleListener {
            val api = Wearable.getMessageApi(context)
            val registration = api.addListener(node, OnMessageReceivedListener { from, data ->
                receive(from, data)
            }).registrationResult()
            return ScheduleListener(registration) { api.removeListener(node).awaitTask() }
        }

        private suspend fun transmit(context: Context, node: String, data: ByteArray, valid: () -> Boolean = { true }): Boolean =
            packetSend.withLock {
                if (!valid()) return@withLock false
                withTimeout(5_000) { Wearable.getMessageApi(context).sendMessage(node, data).awaitTask() }
                true
            }

        internal suspend fun openChat(
            context: Context, receive: (ChatLink, ByteArray) -> Unit,
        ): ChatLink? = lock.withLock {
            if (chatLink != null || !releaseScheduleListener() || !WearConnectivityProbe.releasePendingListener()) {
                return@withLock null
            }
            val node = withTimeoutOrNull(10_000) { installedNode(context) } ?: return@withLock null
            val allowed = withTimeoutOrNull(7_000) {
                Wearable.getAuthApi(context).checkPermission(node, Permission.DEVICE_MANAGER).awaitTask()
            } ?: false
            if (!allowed) return@withLock null
            val link = ChatLink(node)
            var registered = false
            try {
                val listener = listen(context, node) { from, data ->
                    scheduleReceiver?.invoke(from, data)
                    if (chatLink === link && from == node) receive(link, data)
                }
                scheduleListener = listener
                registered = withTimeoutOrNull(7_000) { listener.registration.await(); true } ?: false
                if (!registered) return@withLock null
                chatLink = link
                link
            } finally {
                if (!registered) withContext(NonCancellable) { releaseScheduleListener() }
            }
        }

        internal suspend fun sendChat(context: Context, link: ChatLink, data: ByteArray, valid: () -> Boolean): Boolean =
            transmit(context, link.node, data) { chatLink === link && valid() }

        internal suspend fun isChatReachable(context: Context, link: ChatLink): Boolean =
            withTimeoutOrNull(10_000) { chatLink === link && installedNode(context) == link.node } == true

        internal suspend fun closeChat(link: ChatLink) = lock.withLock {
            if (chatLink !== link) return@withLock
            chatLink = null
            releaseScheduleListener()
            Unit
        }

        private suspend fun releaseScheduleListener(): Boolean {
            val lease = scheduleListener ?: return true
            val cleanup = lease.cleanup ?: cleanupScope.async {
                try {
                    lease.registration.await()
                } catch (_: Exception) {
                    return@async true
                }
                try {
                    lease.remove()
                    true
                } catch (_: Exception) {
                    false
                }
            }.also { lease.cleanup = it }
            return when (withTimeoutOrNull(3_000) { cleanup.await() }) {
                true -> { scheduleListener = null; true }
                false -> { lease.cleanup = null; false }
                null -> false
            }
        }

        internal suspend fun diagnose(context: Context, onEvent: (WearProbeEvent) -> Unit): WearProbeReport {
            if (!diagnosticLock.tryLock()) return busyProbe()
            try {
                val previous = WearChatRelay.pauseForDiagnostic()
                if (withTimeoutOrNull(8_000) { previous?.join(); true } != true || !lock.tryLock()) return busyProbe()
                return try {
                    if (chatLink != null || !releaseScheduleListener()) busyProbe()
                    else WearConnectivityProbe.run(context, requestPermission = true, onEvent = onEvent)
                } finally {
                    lock.unlock()
                }
            } finally {
                WearChatRelay.resumeAfterDiagnostic(context)
                diagnosticLock.unlock()
            }
        }

        private fun busyProbe() = WearProbeReport(
            WearProbeOutcome.BUSY, listOf(WearProbeEvent(WearProbeStage.SESSION, WearProbeCode.BUSY))
        )

        private fun preferences(context: Context) =
            context.getSharedPreferences("lesson-wear-schedule-relay", Context.MODE_PRIVATE)

        internal fun status(context: Context) = Bundle().apply {
            val prefs = preferences(context)
            putString("state", prefs.getString("state", null))
            putLong("confirmed-at", prefs.getLong("confirmed-at", 0L))
            putLong("authorized-at", prefs.getLong("authorized-at", 0L))
            putString("study-state", prefs.getString("study-state", null))
            putString("study-confirmed-digest", prefs.getString("study-confirmed-digest", null))
            putLong("study-confirmed-at", prefs.getLong("study-confirmed-at", 0L))
            if (prefs.contains(ACK_SAME_NODE)) {
                putInt(ACK_SAME_NODE, prefs.getInt(ACK_SAME_NODE, 0))
                putInt(ACK_WRONG_NODE, prefs.getInt(ACK_WRONG_NODE, 0))
                WearScheduleWire.AckResult.entries.forEach { result ->
                    putInt(result.countKey, prefs.getInt(result.countKey, 0))
                }
            }
        }

        internal fun refresh(context: Context, force: Boolean = false) {
            val manager = WorkManager.getInstance(context)
            if (force) preferences(context).edit().putString("state", "queued").apply()
            manager.enqueueUniqueWork("lesson-wear-refresh", if (force) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<WearScheduleWorker>().setInputData(workDataOf("force" to force))
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 20, TimeUnit.SECONDS).build())
            manager.enqueueUniquePeriodicWork("lesson-wear-retry", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<WearScheduleWorker>(15, TimeUnit.MINUTES)
                    .setInitialDelay(15, TimeUnit.MINUTES).build())
        }

        internal fun refreshStudy(context: Context) {
            val manager = WorkManager.getInstance(context)
            preferences(context).edit().putString("study-state", "queued").apply()
            manager.enqueueUniqueWork("lesson-wear-study-refresh", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<WearScheduleWorker>().setInputData(workDataOf("open-study" to true))
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 20, TimeUnit.SECONDS).build())
            manager.enqueueUniquePeriodicWork("lesson-wear-retry", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<WearScheduleWorker>(15, TimeUnit.MINUTES)
                    .setInitialDelay(15, TimeUnit.MINUTES).build())
        }

        internal fun pause(context: Context) {
            val manager = WorkManager.getInstance(context)
            manager.cancelUniqueWork("lesson-wear-refresh")
            manager.cancelUniqueWork("lesson-wear-study-refresh")
            manager.cancelUniqueWork("lesson-wear-retry")
            preferences(context).edit().putString("state", "disabled").apply()
        }

        internal suspend fun authorize(context: Context): Boolean = withContext(Dispatchers.IO) {
            val allowed = withTimeoutOrNull(30_000) {
                val transport = XmsWearProbeTransport(context.applicationContext)
                val nodes = transport.connectedNodeIds().filter(String::isNotBlank).distinct()
                suspend fun grant(node: String): Boolean {
                    val alreadyGranted = try {
                        transport.checkPermission(node)
                    } catch (_: PermissionDeniedException) {
                        false
                    }
                    return alreadyGranted || transport.requestPermission(node)
                }
                var permissionVerified = false
                val installed = withWearRpkPermissionRecovery(nodes, requestPermission = true, authorize = { node ->
                    grant(node).also { permissionVerified = it }
                }) {
                    nodes.filter { node ->
                        try {
                            transport.isWearAppInstalled(node)
                        } catch (_: AppNotInstalledException) {
                            false
                        }
                    }
                } ?: return@withTimeoutOrNull false
                val node = installed.singleOrNull() ?: return@withTimeoutOrNull false
                permissionVerified || grant(node)
            } ?: false
            if (allowed) {
                preferences(context).edit().putLong("authorized-at", System.currentTimeMillis()).apply()
            }
            allowed
        }

        private suspend fun installedNode(context: Context): String? {
            val nodes = Wearable.getNodeApi(context)
            val installed = mutableListOf<String>()
            for (node in nodes.connectedNodes.awaitTask()) {
                if (nodes.isWearAppInstalled(node.id).awaitTask()) installed += node.id
                if (installed.size > 1) return null
            }
            return installed.singleOrNull()
        }
    }
}

private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { if (continuation.isActive) continuation.resume(it) }
    addOnFailureListener { if (continuation.isActive) continuation.resumeWithException(it) }
}

// The native SDK may complete registration after the calling coroutine times out.
private fun Task<*>.registrationResult(): Deferred<Unit> = CompletableDeferred<Unit>().also { deferred ->
    addOnSuccessListener { deferred.complete(Unit) }
    addOnFailureListener { deferred.completeExceptionally(it) }
}
