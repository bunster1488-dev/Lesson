package app.lesson.system

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.xiaomi.xms.wearable.Status
import com.xiaomi.xms.wearable.Wearable
import com.xiaomi.xms.wearable.auth.Permission
import com.xiaomi.xms.wearable.exception.AppNotInstalledException
import com.xiaomi.xms.wearable.exception.DeviceDisconnectedException
import com.xiaomi.xms.wearable.exception.PermissionDeniedException
import com.xiaomi.xms.wearable.exception.SignatureVerifyFailedException
import com.xiaomi.xms.wearable.message.OnMessageReceivedListener
import com.xiaomi.xms.wearable.tasks.Task
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

enum class WearProbeOutcome {
    CONFIRMED, BUSY, MI_FITNESS_MISSING, NO_NODE, MULTIPLE_NODES, RPK_MISSING,
    PERMISSION_REQUIRED, PERMISSION_DENIED, TIMED_OUT, NATIVE_ERROR
}

enum class WearProbeStage {
    SESSION, COMPANION, FIRMWARE, DISCOVERY, RPK, PERMISSION, PERMISSION_REQUEST,
    LISTENER, PING_SEND, PONG, TEXT_SEND, ACK, CLEANUP
}

enum class WearProbeCode {
    CHECKING, PRESENT, MISSING, UNAVAILABLE, FOUND, MULTIPLE, GRANTED, REQUIRED, DENIED,
    REGISTERED, SEND_ACCEPTED, RECEIVED, REMOVED, TIMED_OUT, NATIVE_ERROR, BUSY
}

data class WearProbeEvent(
    val stage: WearProbeStage,
    val code: WearProbeCode,
    val nativeStatus: Int? = null,
    val companionVersion: String? = null,
    val companionPackage: String? = null
)

data class WearProbeReport(
    val outcome: WearProbeOutcome,
    val events: List<WearProbeEvent>,
    val confirmedAtMillis: Long? = null,
    val correlationCode: String? = null,
    val replyTimeout: WearProbeReplyTimeout? = null,
) {
    fun diagnosticsText(): String = buildString {
        append("Lesson Wear v").append(WearProbeProtocol.VERSION).append(' ').append(outcome.name)
        correlationCode?.let { append(" probe=").append(it) }
        events.forEach { event ->
            append('\n').append(event.stage.name).append(' ').append(event.code.name)
            event.companionPackage?.let { append(" package=").append(it) }
            event.companionVersion?.let { append(" version=").append(it) }
            event.nativeStatus?.let { append(" xms=").append(it) }
        }
        replyTimeout?.let {
            append('\n').append(it.stage).append(" CALLBACKS")
            append(" wrongOrigin=").append(it.wrongOrigin)
            append(" malformed=").append(it.malformed)
            append(" wrongType=").append(it.wrongType)
            append(" wrongId=").append(it.wrongId)
            append(" matched=").append(it.matched)
        }
    }
}

data class WearProbeReplyTimeout(
    val stage: WearProbeStage,
    val wrongOrigin: Int,
    val malformed: Int,
    val wrongType: Int,
    val wrongId: Int,
    val matched: Int,
)

/** Runs one user-initiated exchange with the manually opened Lesson Wear diagnostic screen. */
object WearConnectivityProbe {
    private val runner = WearProbeRunner()

    internal suspend fun releasePendingListener(): Boolean = runner.releasePendingListener()

    suspend fun run(
        context: Context,
        requestPermission: Boolean = false,
        onEvent: (WearProbeEvent) -> Unit = {}
    ): WearProbeReport = withContext(Dispatchers.Main.immediate) {
        runner.run(XmsWearProbeTransport(context.applicationContext), requestPermission, onEvent)
    }
}

internal data class WearProbeCompanion(val packageName: String, val version: String?)

internal interface WearProbeTransport {
    fun companionApps(): List<WearProbeCompanion>
    suspend fun connectedNodeIds(): List<String>
    suspend fun isWearAppInstalled(nodeId: String): Boolean
    suspend fun checkPermission(nodeId: String): Boolean
    suspend fun requestPermission(nodeId: String): Boolean
    fun addListener(nodeId: String, onMessage: (String, ByteArray) -> Unit): Deferred<Unit>
    fun removeListener(nodeId: String): Deferred<Unit>
    suspend fun send(nodeId: String, frame: ByteArray)
}

internal data class WearProbeTimeouts(
    val xms: Long = 5_000,
    val permission: Long = 30_000,
    val reply: Long = 8_000,
    val cleanup: Long = 2_000
)

internal class WearProbeRunner(
    private val timeouts: WearProbeTimeouts = WearProbeTimeouts(),
    private val now: () -> Long = System::currentTimeMillis
) {
    private val sessionLock = Mutex()
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var listenerLease: ListenerLease? = null

    suspend fun run(
        transport: WearProbeTransport,
        requestPermission: Boolean = false,
        onEvent: (WearProbeEvent) -> Unit = {}
    ): WearProbeReport {
        val journal = Journal(onEvent)
        if (!sessionLock.tryLock()) {
            journal.emit(WearProbeStage.SESSION, WearProbeCode.BUSY)
            return journal.report(WearProbeOutcome.BUSY)
        }
        try {
            if (!releaseListener(journal)) return journal.report(WearProbeOutcome.BUSY)
            val outcome = try {
                exchange(transport, requestPermission, journal)
                WearProbeOutcome.CONFIRMED
            } catch (stop: ProbeStopped) {
                stop.outcome
            }
            return journal.report(outcome)
        } finally {
            sessionLock.unlock()
        }
    }

    internal suspend fun releasePendingListener(): Boolean {
        if (!sessionLock.tryLock()) return false
        return try {
            releaseListener(Journal {})
        } finally {
            sessionLock.unlock()
        }
    }

    private suspend fun exchange(
        transport: WearProbeTransport,
        requestPermission: Boolean,
        journal: Journal
    ) {
        val companions = journal.attempt(WearProbeStage.COMPANION, timeouts.xms) {
            transport.companionApps()
        }
        if (companions.isEmpty()) {
            journal.stop(WearProbeStage.COMPANION, WearProbeCode.MISSING, WearProbeOutcome.MI_FITNESS_MISSING)
        }
        companions.forEach {
            journal.emit(WearProbeStage.COMPANION, WearProbeCode.PRESENT, companion = it)
        }
        journal.emit(WearProbeStage.FIRMWARE, WearProbeCode.UNAVAILABLE)

        val nodes = journal.attempt(WearProbeStage.DISCOVERY, timeouts.xms) {
            transport.connectedNodeIds().filter(String::isNotBlank).distinct()
        }
        if (nodes.isEmpty()) {
            journal.stop(WearProbeStage.DISCOVERY, WearProbeCode.MISSING, WearProbeOutcome.NO_NODE)
        }
        journal.emit(WearProbeStage.DISCOVERY, WearProbeCode.FOUND, Status.RESULT_SUCCESS.code)
        var missingRpkStatus = Status.RESULT_SUCCESS.code
        var permissionVerified = false
        val installed = withWearRpkPermissionRecovery(
            nodes, requestPermission,
            onPermissionDenied = { journal.emit(WearProbeStage.RPK, WearProbeCode.REQUIRED, Status.RESULT_PERMISSION_DENIED.code) },
            authorize = { node ->
                authorize(transport, node, requestPermission = true, journal = journal)
                permissionVerified = true
                true
            }
        ) {
            journal.attempt(WearProbeStage.RPK, timeouts.xms, propagateRpkDenial = !permissionVerified) {
                nodes.filter { node ->
                    try {
                        transport.isWearAppInstalled(node)
                    } catch (_: AppNotInstalledException) {
                        missingRpkStatus = Status.RESULT_PACKAGE_NOT_INSTALLED.code
                        false
                    }
                }
            }
        } ?: journal.stop(WearProbeStage.RPK, WearProbeCode.REQUIRED, WearProbeOutcome.PERMISSION_REQUIRED,
            Status.RESULT_PERMISSION_DENIED.code)
        if (installed.isEmpty()) {
            journal.stop(WearProbeStage.RPK, WearProbeCode.MISSING, WearProbeOutcome.RPK_MISSING, missingRpkStatus)
        }
        if (installed.size > 1) {
            journal.stop(WearProbeStage.RPK, WearProbeCode.MULTIPLE, WearProbeOutcome.MULTIPLE_NODES)
        }
        val node = installed.single()
        journal.emit(WearProbeStage.RPK, WearProbeCode.PRESENT, Status.RESULT_SUCCESS.code)
        if (!permissionVerified) authorize(transport, node, requestPermission, journal)

        val replies = Replies(node)
        try {
            journal.attempt(WearProbeStage.LISTENER, timeouts.xms) {
                val registration = transport.addListener(node, replies::onMessage)
                listenerLease = ListenerLease(transport, node, registration)
                registration.await()
            }
            journal.emit(WearProbeStage.LISTENER, WearProbeCode.REGISTERED, Status.RESULT_SUCCESS.code)
            val id = UUID.randomUUID().toString()
            journal.correlationCode = id.takeLast(8)
            roundTrip(
                transport, node, replies, journal, id,
                WearProbeMessageType.PING, WearProbeMessageType.PONG,
                WearProbeStage.PING_SEND, WearProbeStage.PONG
            )
            roundTrip(
                transport, node, replies, journal, id,
                WearProbeMessageType.TEXT, WearProbeMessageType.ACK,
                WearProbeStage.TEXT_SEND, WearProbeStage.ACK,
                WearProbeProtocol.TEST_TEXT
            )
            journal.confirmedAtMillis = now()
        } finally {
            replies.close()
            withContext(NonCancellable) { releaseListener(journal) }
        }
    }

    private suspend fun authorize(
        transport: WearProbeTransport,
        node: String,
        requestPermission: Boolean,
        journal: Journal
    ) {
        var checkStatus = Status.RESULT_SUCCESS.code
        val permission = journal.attempt(WearProbeStage.PERMISSION, timeouts.xms) {
            try {
                transport.checkPermission(node)
            } catch (_: PermissionDeniedException) {
                checkStatus = Status.RESULT_PERMISSION_DENIED.code
                false
            }
        }
        if (permission) {
            journal.emit(WearProbeStage.PERMISSION, WearProbeCode.GRANTED, Status.RESULT_SUCCESS.code)
            return
        }
        if (!requestPermission) {
            journal.stop(WearProbeStage.PERMISSION, WearProbeCode.REQUIRED, WearProbeOutcome.PERMISSION_REQUIRED, checkStatus)
        }
        journal.emit(WearProbeStage.PERMISSION, WearProbeCode.REQUIRED, checkStatus)
        val granted = journal.attempt(WearProbeStage.PERMISSION_REQUEST, timeouts.permission) {
            transport.requestPermission(node)
        }
        if (!granted) {
            journal.stop(WearProbeStage.PERMISSION_REQUEST, WearProbeCode.DENIED, WearProbeOutcome.PERMISSION_DENIED)
        }
        journal.emit(WearProbeStage.PERMISSION_REQUEST, WearProbeCode.GRANTED, Status.RESULT_SUCCESS.code)
    }

    private suspend fun roundTrip(
        transport: WearProbeTransport,
        node: String,
        replies: Replies,
        journal: Journal,
        id: String,
        request: WearProbeMessageType,
        response: WearProbeMessageType,
        sendStage: WearProbeStage,
        receiveStage: WearProbeStage,
        text: String? = null
    ) {
        val reply = replies.expect(response, id)
        val frame = WearProbeProtocol.encode(WearProbeMessage(request, id, text))
        journal.attempt(sendStage, timeouts.xms) { transport.send(node, frame) }
        journal.emit(sendStage, WearProbeCode.SEND_ACCEPTED, Status.RESULT_SUCCESS.code)
        try {
            journal.attempt(receiveStage, timeouts.reply) { reply.completion.await() }
        } catch (stopped: ProbeStopped) {
            if (stopped.outcome == WearProbeOutcome.TIMED_OUT) {
                journal.replyTimeout = reply.snapshot(receiveStage)
            }
            throw stopped
        }
        journal.emit(receiveStage, WearProbeCode.RECEIVED)
    }

    private suspend fun releaseListener(journal: Journal): Boolean {
        val lease = listenerLease ?: return true
        val removal = lease.removal ?: cleanupScope.async {
            // A timed-out SDK Task can still register later. Wait for its result before removing.
            try {
                lease.registration.await()
            } catch (_: Exception) {
                return@async null
            }
            try {
                lease.transport.removeListener(lease.node).await()
                WearProbeEvent(WearProbeStage.CLEANUP, WearProbeCode.REMOVED, Status.RESULT_SUCCESS.code)
            } catch (error: Exception) {
                WearProbeEvent(WearProbeStage.CLEANUP, WearProbeCode.NATIVE_ERROR, error.nativeStatus())
            }
        }.also { lease.removal = it }

        val completed = withTimeoutOrNull(timeouts.cleanup) { CleanupCompletion(removal.await()) }
        if (completed == null) {
            journal.emit(WearProbeStage.CLEANUP, WearProbeCode.TIMED_OUT)
            return false
        }
        completed.event?.let(journal::emit)
        if (completed.event?.code == WearProbeCode.NATIVE_ERROR) {
            lease.removal = null
            return false
        }
        listenerLease = null
        return true
    }

    private class ListenerLease(
        val transport: WearProbeTransport,
        val node: String,
        val registration: Deferred<Unit>,
        var removal: Deferred<WearProbeEvent?>? = null
    )

    private data class CleanupCompletion(val event: WearProbeEvent?)

    private class Replies(private val node: String) {
        class Expected(private val type: WearProbeMessageType, private val id: String) {
            val completion = CompletableDeferred<Unit>()
            private var wrongOrigin = 0
            private var malformed = 0
            private var wrongType = 0
            private var wrongId = 0
            private var matched = 0

            @Synchronized
            fun receive(sameOrigin: Boolean, bytes: ByteArray) {
                if (!sameOrigin) {
                    wrongOrigin++
                    return
                }
                val message = WearProbeProtocol.decode(bytes)
                when {
                    message == null -> malformed++
                    message.type != type -> wrongType++
                    message.id != id -> wrongId++
                    else -> {
                        matched++
                        completion.complete(Unit)
                    }
                }
            }

            @Synchronized
            fun snapshot(stage: WearProbeStage) =
                WearProbeReplyTimeout(stage, wrongOrigin, malformed, wrongType, wrongId, matched)
        }

        private val expected = AtomicReference<Expected?>()

        fun expect(type: WearProbeMessageType, id: String): Expected {
            val next = Expected(type, id)
            expected.getAndSet(next)?.completion?.cancel()
            return next
        }

        fun onMessage(origin: String, bytes: ByteArray) {
            expected.get()?.receive(origin == node, bytes)
        }

        fun close() {
            expected.getAndSet(null)?.completion?.cancel()
        }
    }

    private class Journal(private val onEvent: (WearProbeEvent) -> Unit) {
        private val events = mutableListOf<WearProbeEvent>()
        var confirmedAtMillis: Long? = null
        var correlationCode: String? = null
        var replyTimeout: WearProbeReplyTimeout? = null

        fun emit(event: WearProbeEvent) {
            events.add(event)
            onEvent(event)
        }

        fun emit(
            stage: WearProbeStage,
            code: WearProbeCode,
            nativeStatus: Int? = null,
            companion: WearProbeCompanion? = null
        ) = emit(WearProbeEvent(stage, code, nativeStatus, companion?.version, companion?.packageName))

        fun stop(
            stage: WearProbeStage,
            code: WearProbeCode,
            outcome: WearProbeOutcome,
            nativeStatus: Int? = null
        ): Nothing {
            emit(stage, code, nativeStatus)
            throw ProbeStopped(outcome)
        }

        suspend fun <T : Any> attempt(
            stage: WearProbeStage, timeout: Long, propagateRpkDenial: Boolean = false, operation: suspend () -> T
        ): T {
            currentCoroutineContext().ensureActive()
            emit(stage, WearProbeCode.CHECKING)
            val value = try {
                withTimeoutOrNull(timeout) { operation() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (propagateRpkDenial && error is PermissionDeniedException) throw error
                val nativeStatus = error.nativeStatus()
                if (stage == WearProbeStage.PERMISSION_REQUEST && error is PermissionDeniedException) {
                    stop(stage, WearProbeCode.DENIED, WearProbeOutcome.PERMISSION_DENIED, nativeStatus)
                }
                stop(stage, WearProbeCode.NATIVE_ERROR, WearProbeOutcome.NATIVE_ERROR, nativeStatus)
            }
            return value ?: stop(stage, WearProbeCode.TIMED_OUT, WearProbeOutcome.TIMED_OUT)
        }

        fun report(outcome: WearProbeOutcome) =
            WearProbeReport(outcome, events.toList(), confirmedAtMillis, correlationCode, replyTimeout)
    }

    private class ProbeStopped(val outcome: WearProbeOutcome) : Exception()
}

// Some Mi Fitness hosts guard the RPK query itself. Recover only from the
// typed access denial, for a single peer, during an explicit foreground action.
internal suspend fun <T : Any> withWearRpkPermissionRecovery(
    nodes: List<String>,
    requestPermission: Boolean,
    onPermissionDenied: () -> Unit = {},
    authorize: suspend (String) -> Boolean,
    read: suspend () -> T,
): T? = try {
    read()
} catch (_: PermissionDeniedException) {
    val node = nodes.singleOrNull()
    if (!requestPermission || node == null) null
    else {
        onPermissionDenied()
        if (authorize(node)) read() else null
    }
}

internal class XmsWearProbeTransport(private val context: Context) : WearProbeTransport {
    private val nodes by lazy { Wearable.getNodeApi(context) }
    private val auth by lazy { Wearable.getAuthApi(context) }
    private val messages by lazy { Wearable.getMessageApi(context) }

    @Suppress("DEPRECATION")
    override fun companionApps(): List<WearProbeCompanion> = KNOWN_PACKAGES.mapNotNull { packageName ->
        val info = try {
            context.packageManager.getPackageInfo(packageName, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return@mapNotNull null
        }
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
        val version = info.versionName?.takeIf(versionPattern::matches) ?: versionCode.toString()
        WearProbeCompanion(packageName, version)
    }

    override suspend fun connectedNodeIds(): List<String> =
        nodes.connectedNodes.asDeferred { it.orEmpty().mapNotNull { node -> node.id } }.await()

    override suspend fun isWearAppInstalled(nodeId: String): Boolean =
        nodes.isWearAppInstalled(nodeId).asDeferred { it == true }.await()

    override suspend fun checkPermission(nodeId: String): Boolean =
        auth.checkPermission(nodeId, Permission.DEVICE_MANAGER).asDeferred { it == true }.await()

    override suspend fun requestPermission(nodeId: String): Boolean =
        auth.requestPermission(nodeId, Permission.DEVICE_MANAGER).asDeferred {
            it.orEmpty().any { grant -> grant?.name == Permission.DEVICE_MANAGER.name }
        }.await()

    override fun addListener(nodeId: String, onMessage: (String, ByteArray) -> Unit): Deferred<Unit> =
        messages.addListener(nodeId, OnMessageReceivedListener(onMessage)).asDeferred { Unit }

    override fun removeListener(nodeId: String): Deferred<Unit> =
        messages.removeListener(nodeId).asDeferred { Unit }

    override suspend fun send(nodeId: String, frame: ByteArray) {
        messages.sendMessage(nodeId, frame).asDeferred { Unit }.await()
    }

    private fun <T, R> Task<T>.asDeferred(convert: (T?) -> R): Deferred<R> {
        val deferred = CompletableDeferred<R>()
        addOnSuccessListener { value ->
            try {
                deferred.complete(convert(value))
            } catch (error: Exception) {
                deferred.completeExceptionally(error)
            }
        }
        addOnFailureListener { error -> deferred.completeExceptionally(error) }
        return deferred
    }

    private companion object {
        val KNOWN_PACKAGES = listOf("com.xiaomi.wearable", "com.mi.health")
        val versionPattern = Regex("[0-9]{1,10}(?:\\.[0-9]{1,10}){0,5}")
    }
}

// The SDK maps some Status values to typed exceptions and discards the code on generic failures.
private fun Exception.nativeStatus(): Int? = when (this) {
    is DeviceDisconnectedException -> Status.RESULT_DISCONNECTED.code
    is AppNotInstalledException -> Status.RESULT_PACKAGE_NOT_INSTALLED.code
    is SignatureVerifyFailedException -> Status.RESULT_SIGNATURE_VERIFY_FAILED.code
    is PermissionDeniedException -> Status.RESULT_PERMISSION_DENIED.code
    else -> null
}
