package app.lesson.system

import android.content.Context
import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Reconnects the XMS callback while Lesson is visible or Android keeps its companion receiver bound. */
internal object WearChatRelay {
    enum class State { OFF, CONNECTING, LISTENING, NOT_ENABLED, UNAVAILABLE }
    enum class SharedDelivery { NONE, SENDING, CONFIRMED, NO_ACK }
    private const val PROBE_INTERVAL_MS = 20_000L
    private const val IDLE_REBIND_MS = 120_000L
    private const val INITIAL_RETRY_MS = 2_000L
    private const val MAX_RETRY_MS = 30_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableState = MutableStateFlow(State.OFF)
    private val mutableShared = MutableStateFlow(SharedDelivery.NONE)
    val state = mutableState.asStateFlow()
    val sharedDelivery = mutableShared.asStateFlow()
    private val outgoing = ConcurrentHashMap<Correlation, Delivery>()
    @Volatile private var link: WearScheduleWorker.Companion.ChatLink? = null
    @Volatile private var lastBandActivity = -1L
    private var session: Job? = null
    private var diagnosticRunning = false
    private val visibleOwners = mutableSetOf<Any>()
    private var present = false

    @Synchronized
    fun setVisible(context: Context, owner: Any, visible: Boolean) {
        if (context.packageName != WearBridgeProvider.MAIN) return
        if (visible) visibleOwners.add(owner) else visibleOwners.remove(owner)
        reconcile(context)
    }

    @Synchronized
    fun setPresent(context: Context, available: Boolean) {
        present = available
        reconcile(context)
    }

    @Synchronized
    fun canListen(context: Context): Boolean = when (context.packageName) {
        WearBridgeProvider.MAIN -> !WearBridgeProvider.usesLegacy(context) && (present || visibleOwners.isNotEmpty())
        WearBridgeProvider.COMPANION -> WearChatReceiverService.running
        else -> false
    }

    @Synchronized
    private fun reconcile(context: Context) {
        if (canListen(context) && WearBridgeProvider.receiverNeeded(context)) start(context)
        else stop()
    }

    private data class Correlation(
        val id: String, val selection: Long, val threadId: String?, val link: WearScheduleWorker.Companion.ChatLink,
    )
    private class Delivery(val acknowledged: CompletableDeferred<Unit> = CompletableDeferred())

    @Synchronized
    fun start(context: Context) {
        if (!canListen(context) || diagnosticRunning || session?.isActive == true ||
            !WearBridgeProvider.receiverNeeded(context) || !WearChatReceiverService.hasPermission(context)) return
        val app = context.applicationContext
        val previous = session
        mutableShared.value = SharedDelivery.NONE
        mutableState.value = State.CONNECTING
        session = scope.launch {
            previous?.join()
            var retry = INITIAL_RETRY_MS
            while (canListen(app)) {
                if (!WearBridgeProvider.receiverNeeded(app)) {
                    mutableState.value = State.NOT_ENABLED
                    return@launch
                }
                mutableState.value = State.CONNECTING
                val opened = if (WearChatReceiverService.bluetoothAvailable(app)) tryOpen(app) else null
                if (opened != null) {
                    retry = INITIAL_RETRY_MS
                    link = opened
                    mutableState.value = State.LISTENING
                    WearBridgeProvider.mainChatSelection(app)?.let { send(app, WearChatWire.contextChanged(it)) }
                    try {
                        monitorLink(app, opened)
                    } finally {
                        link = null
                        lastBandActivity = -1L
                        withContext(NonCancellable) { WearScheduleWorker.closeChat(opened) }
                    }
                }
                mutableState.value = State.UNAVAILABLE
                delay(retry)
                retry = (retry * 2).coerceAtMost(MAX_RETRY_MS)
            }
        }
    }

    private suspend fun tryOpen(app: Context): WearScheduleWorker.Companion.ChatLink? =
        try {
            withTimeoutOrNull(38_000) { WearScheduleWorker.openChat(app) { active, bytes -> receive(app, active, bytes) } }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }

    private suspend fun monitorLink(app: Context, opened: WearScheduleWorker.Companion.ChatLink) {
        var misses = 0
        val openedAt = SystemClock.elapsedRealtime()
        while (misses < 2) {
            delay(PROBE_INTERVAL_MS)
            // XMS 1.4 does not report that Mi Fitness lost a dynamic listener on reconnect.
            val lastCallback = maxOf(openedAt, lastBandActivity)
            if (SystemClock.elapsedRealtime() - lastCallback >= IDLE_REBIND_MS) return
            val reachable = try {
                WearScheduleWorker.isChatReachable(app, opened)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                false
            }
            misses = if (reachable) 0 else misses + 1
        }
    }

    @Synchronized
    fun stop() {
        link = null
        session?.cancel()
        mutableState.value = State.OFF
    }

    @Synchronized
    fun pauseForDiagnostic(): Job? {
        diagnosticRunning = true
        stop()
        return session
    }

    @Synchronized
    fun resumeAfterDiagnostic(context: Context) {
        diagnosticRunning = false
        reconcile(context)
    }

    fun disable(context: Context, selection: Long) {
        scope.launch {
            val stillDisabled = { WearBridgeProvider.mainChatSelectionMatches(context, selection, false) }
            val active = link
            if (active != null) {
                val bytes = WearChatWire.contextChanged(selection, enabled = false).toByteArray(Charsets.UTF_8)
                withTimeoutOrNull(8_000) {
                    repeat(2) { attempt ->
                        if (attempt > 0) delay(350)
                        try {
                            if (!WearScheduleWorker.sendChat(context, active, bytes) { link === active && stillDisabled() }) {
                                return@withTimeoutOrNull
                            }
                        } catch (_: TimeoutCancellationException) {
                            // The band also expires displayed text if invalidation cannot be delivered.
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            // The BLE peer may be temporarily unavailable.
                        }
                    }
                }
            }
            if (stillDisabled() && !WearBridgeProvider.receiverNeeded(context)) {
                if (context.packageName == WearBridgeProvider.COMPANION) WearChatReceiverService.stop(context)
                else stop()
            }
        }
    }

    private fun receive(app: Context, active: WearScheduleWorker.Companion.ChatLink, data: ByteArray) {
        if (active !== link) return
        when (val incoming = WearChatWire.decodeIncoming(data)) {
            null -> {
                // Only frames from the checked XMS node make it through openChat's listener.
                val deviceSync = WearDeviceSync.decode(data)
                if (deviceSync == null && WearScheduleEdit.decode(data) == null) return
                lastBandActivity = SystemClock.elapsedRealtime()
                scope.launch {
                    if (active !== link || !canListen(app)) return@launch
                    val response = if (deviceSync == null) WearBridgeProvider.applyScheduleEdit(app, data)
                        else WearBridgeProvider.replyToDevice(app, deviceSync, data)
                    if (response == null) return@launch
                    try {
                        WearScheduleWorker.sendChat(app, active, response.toByteArray(Charsets.UTF_8)) {
                            link === active && canListen(app)
                        }
                    } catch (_: TimeoutCancellationException) {
                        // A later band retry will obtain a fresh timetable if the peer disappeared.
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        // The ACK cannot be delivered after XMS disconnects.
                    }
                }
            }
            is WearChatIncoming.Ack -> outgoing[
                Correlation(incoming.requestId, incoming.selectionId, incoming.threadId, active)
            ]?.acknowledged?.complete(Unit)
            else -> {
                lastBandActivity = SystemClock.elapsedRealtime()
                scope.launch { if (active === link) WearBridgeProvider.receiveChatFrame(app, data) }
            }
        }
    }

    fun send(context: Context, frame: String): Boolean {
        val active = link ?: return false
        val bytes = frame.toByteArray(Charsets.UTF_8)
        if (bytes.size !in 1..WearChatWire.MAX_FRAME_BYTES) return false
        val packet = runCatching { JSONObject(frame) }.getOrNull() ?: return false
        val selection = packet.optLong("selectionId")
        if (!WearChatWire.validSelection(selection)) return false
        val id = packet.optString("requestId")
        val shared = WearChatWire.isSharedId(id)
        val type = packet.optString("messageType")
        val threadId = if (packet.has("threadId")) {
            packet.optString("threadId").takeIf(WearChatWire::validThread) ?: return false
        } else null
        if (threadId != null && (shared || type == "CHAT_CONTEXT")) return false
        if (type != "CHAT_CONTEXT" && !shared && WearChatWire.createdAt(id) == null) return false
        val status = WearChatStatus.entries.firstOrNull { it.name == packet.optString("status") }
        val requiresAck = when (type) {
            "CHAT_CONTEXT" -> false
            "CHAT_RESPONSE" -> true
            "CHAT_STATUS" -> status?.terminal ?: return false
            else -> return false
        }
        if (shared && (lastBandActivity < 0 || SystemClock.elapsedRealtime() - lastBandActivity > 180_000L)) return false
        val key = Correlation(id, selection, threadId, active)
        val delivery = Delivery()
        if (requiresAck && outgoing.putIfAbsent(key, delivery) != null) return true
        if (shared) mutableShared.value = SharedDelivery.SENDING
        scope.launch {
            try {
                val waits = if (requiresAck) listOf(1_000L, 1_800L, 2_500L) else if (type == "CHAT_CONTEXT") listOf(350L, 0L) else listOf(0L)
                for (wait in waits) {
                    if (link !== active || delivery.acknowledged.isCompleted) break
                    try {
                        val sent = WearScheduleWorker.sendChat(context, active, bytes) {
                            link === active && !delivery.acknowledged.isCompleted &&
                                WearBridgeProvider.mainChatSelectionMatches(context, selection, status != WearChatStatus.DISABLED)
                        }
                        if (!sent) break
                    } catch (_: TimeoutCancellationException) {
                        // An SDK send may time out while the BLE peer reconnects.
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        // The peer may be temporarily unavailable.
                    }
                    if (wait > 0 && withTimeoutOrNull(wait) { delivery.acknowledged.await(); true } == true) break
                }
            } finally {
                if (requiresAck) outgoing.remove(key, delivery)
                if (shared && link === active) mutableShared.value =
                    if (delivery.acknowledged.isCompleted) SharedDelivery.CONFIRMED else SharedDelivery.NO_ACK
            }
        }
        return true
    }
}
