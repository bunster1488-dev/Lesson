package app.lesson.system

import com.xiaomi.xms.wearable.Status
import com.xiaomi.xms.wearable.exception.PermissionDeniedException
import com.xiaomi.xms.wearable.exception.SignatureVerifyFailedException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class WearConnectivityProbeTest {
    @Test fun acceptsEarlyRepliesAndReportsAcceptanceBeforeReceipt() = runBlocking {
        val wire = FakeTransport().apply {
            nodes = listOf("other-node", NODE)
            installedNodes = setOf(NODE)
            onSend = { replyTo(it) }
        }
        val visibleEvents = mutableListOf<WearProbeEvent>()
        val report = runner().run(wire, onEvent = visibleEvents::add)
        assertEquals(WearProbeOutcome.CONFIRMED, report.outcome)
        assertEquals(123L, report.confirmedAtMillis)
        assertNull(report.replyTimeout)
        assertEquals(report.events, visibleEvents)
        assertEquals(
            listOf("discover", "installed", "installed", "permission", "add", "PING", "TEXT", "remove"),
            wire.actions
        )
        assertEquals(listOf(WearProbeMessageType.PING, WearProbeMessageType.TEXT), wire.sent.map { it.type })
        assertEquals(wire.sent[0].id, wire.sent[1].id)
        assertEquals(WearProbeProtocol.TEST_TEXT, wire.sent[1].text)
        assertEquals(
            listOf(
                WearProbeStage.PING_SEND to WearProbeCode.SEND_ACCEPTED,
                WearProbeStage.PONG to WearProbeCode.RECEIVED,
                WearProbeStage.TEXT_SEND to WearProbeCode.SEND_ACCEPTED,
                WearProbeStage.ACK to WearProbeCode.RECEIVED
            ),
            report.events.filter {
                it.code in setOf(WearProbeCode.SEND_ACCEPTED, WearProbeCode.RECEIVED)
            }.map { it.stage to it.code }
        )
        assertTrue(report.diagnosticsText().contains("package=com.xiaomi.wearable version=3.59.1"))
        assertEquals(wire.sent.first().id.takeLast(8), report.correlationCode)
        assertTrue(report.diagnosticsText().contains("probe=${report.correlationCode}"))
        assertFalse(report.diagnosticsText().contains(NODE))
        assertFalse(report.diagnosticsText().contains(WearProbeProtocol.TEST_TEXT))
        wire.sent.forEach { assertFalse(report.diagnosticsText().contains(it.id)) }
    }

    @Test fun ignoresWrongOriginWrongIdWrongTypeAndMalformedFrames() = runBlocking {
        val wire = FakeTransport().apply {
            onSend = { request ->
                deliver(WearProbeMessage(WearProbeMessageType.PONG, request.id), "other-node")
                deliver(WearProbeMessage(WearProbeMessageType.PONG, "unrelated"))
                deliver(WearProbeMessage(WearProbeMessageType.ACK, request.id))
                deliver(WearProbeMessage(WearProbeMessageType.READY, request.id))
                listener?.invoke(NODE, """{"schemaVersion":1,"messageType":"PONG","messageId":"${request.id}","payload":{}}""".toByteArray())
            }
        }
        val report = runner().run(wire)
        assertEquals(WearProbeOutcome.TIMED_OUT, report.outcome)
        assertNull(report.confirmedAtMillis)
        assertTrue(report.events.any { it.stage == WearProbeStage.PING_SEND && it.code == WearProbeCode.SEND_ACCEPTED })
        assertTrue(report.events.any { it.stage == WearProbeStage.PONG && it.code == WearProbeCode.TIMED_OUT })
        assertEquals(WearProbeReplyTimeout(WearProbeStage.PONG, 1, 1, 2, 1, 0), report.replyTimeout)
        assertTrue(report.diagnosticsText().contains("PONG CALLBACKS wrongOrigin=1 malformed=1 wrongType=2 wrongId=1 matched=0"))
        assertFalse(report.diagnosticsText().contains("unrelated"))
        assertEquals(listOf(WearProbeMessageType.PING), wire.sent.map { it.type })
        assertEquals("remove", wire.actions.last())
    }

    @Test fun stalePongCannotAcknowledgeText() = runBlocking {
        val wire = FakeTransport().apply {
            onSend = {
                if (it.type == WearProbeMessageType.PING) replyTo(it)
                else {
                    val ping = sent.first()
                    deliver(WearProbeMessage(WearProbeMessageType.PONG, ping.id))
                    deliver(WearProbeMessage(WearProbeMessageType.ACK, "stale-exchange"))
                }
            }
        }
        val report = runner().run(wire)
        assertEquals(WearProbeOutcome.TIMED_OUT, report.outcome)
        assertNull(report.confirmedAtMillis)
        assertTrue(report.events.any { it.stage == WearProbeStage.PONG && it.code == WearProbeCode.RECEIVED })
        assertTrue(report.events.any { it.stage == WearProbeStage.ACK && it.code == WearProbeCode.TIMED_OUT })
        assertEquals(WearProbeReplyTimeout(WearProbeStage.ACK, 0, 0, 1, 1, 0), report.replyTimeout)
        assertEquals(listOf(WearProbeMessageType.PING, WearProbeMessageType.TEXT), wire.sent.map { it.type })
    }

    @Test fun reportsMissingCompanionNodeAndWearAppAndDeclinesAmbiguousPeers() = runBlocking {
        assertEquals(
            WearProbeOutcome.MI_FITNESS_MISSING,
            runner().run(FakeTransport().apply { companions = emptyList() }).outcome
        )
        assertEquals(
            WearProbeOutcome.NO_NODE,
            runner().run(FakeTransport().apply { nodes = emptyList() }).outcome
        )
        assertEquals(
            WearProbeOutcome.RPK_MISSING,
            runner().run(FakeTransport().apply { installedNodes = emptySet() }).outcome
        )
        val multiple = FakeTransport().apply {
            nodes = listOf(NODE, "other-node")
            installedNodes = nodes.toSet()
        }
        assertEquals(WearProbeOutcome.MULTIPLE_NODES, runner().run(multiple).outcome)
        assertFalse(multiple.actions.contains("permission"))
    }

    @Test fun requestsPermissionOnlyOnExplicitActionAndStopsAfterDenial() = runBlocking {
        val wire = FakeTransport().apply { hasPermission = false }
        val runner = runner()
        assertEquals(WearProbeOutcome.PERMISSION_REQUIRED, runner.run(wire).outcome)
        assertFalse(wire.actions.contains("request"))
        wire.requestGranted = false
        assertEquals(WearProbeOutcome.PERMISSION_DENIED, runner.run(wire, requestPermission = true).outcome)
        assertFalse(wire.actions.contains("add"))
        wire.requestGranted = true
        wire.onSend = { wire.replyTo(it) }
        assertEquals(WearProbeOutcome.CONFIRMED, runner.run(wire, requestPermission = true).outcome)
        assertEquals(2, wire.actions.count { it == "request" })
    }

    @Test fun explicitProbeRecoversWhenMiFitnessRequiresPermissionForRpkLookup() = runBlocking {
        val wire = FakeTransport().apply {
            guardRpk = true
            hasPermission = false
            onSend = { replyTo(it) }
        }
        val probe = runner()
        val readOnly = probe.run(wire)
        assertEquals(WearProbeOutcome.PERMISSION_REQUIRED, readOnly.outcome)
        assertTrue(readOnly.diagnosticsText().contains("RPK REQUIRED xms=-7"))
        assertEquals(listOf("discover", "installed"), wire.actions)
        wire.actions.clear()

        val fixed = probe.run(wire, requestPermission = true)
        assertEquals(WearProbeOutcome.CONFIRMED, fixed.outcome)
        assertEquals(
            listOf("discover", "installed", "permission", "request", "installed", "add", "PING", "TEXT", "remove"),
            wire.actions
        )
    }

    @Test fun guardedLookupNeverPromptsWithAmbiguousNodesOrSendsAfterGrantIfRpkIsMissing() = runBlocking {
        val wire = FakeTransport().apply {
            guardRpk = true
            nodes = listOf(NODE, "other-node")
            hasPermission = false
        }
        val probe = runner()
        assertEquals(WearProbeOutcome.PERMISSION_REQUIRED, probe.run(wire, requestPermission = true).outcome)
        assertFalse(wire.actions.contains("request"))
        wire.nodes = listOf(NODE)
        wire.requestGranted = false
        assertEquals(WearProbeOutcome.PERMISSION_DENIED, probe.run(wire, requestPermission = true).outcome)
        assertTrue(wire.sent.isEmpty())
        wire.requestGranted = true
        wire.installedNodes = emptySet()
        assertEquals(WearProbeOutcome.RPK_MISSING, probe.run(wire, requestPermission = true).outcome)
        assertTrue(wire.sent.isEmpty())
    }

    @Test fun reportsKnownNativeStatusWithoutExceptionText() = runBlocking {
        val wire = FakeTransport().apply {
            onSend = { throw SignatureVerifyFailedException("private-device-record") }
        }
        val report = runner().run(wire)
        assertEquals(WearProbeOutcome.NATIVE_ERROR, report.outcome)
        assertTrue(report.events.contains(
            WearProbeEvent(WearProbeStage.PING_SEND, WearProbeCode.NATIVE_ERROR, Status.RESULT_SIGNATURE_VERIFY_FAILED.code)
        ))
        assertFalse(report.diagnosticsText().contains("private-device-record"))
        assertFalse(report.events.any { it.code == WearProbeCode.SEND_ACCEPTED })
        assertEquals("remove", wire.actions.last())
    }

    @Test fun cancellationCleansUpLateRegistrationBeforeAnotherSession() = runBlocking {
        val old = FakeTransport().apply { registration = CompletableDeferred() }
        val new = FakeTransport().apply { onSend = { replyTo(it) } }
        val runner = runner()
        val active = launch { runner.run(old) }
        withTimeout(2_000) { old.registrationStarted.await() }
        assertEquals(WearProbeOutcome.BUSY, runner.run(new).outcome)
        active.cancelAndJoin()
        assertNull(old.removedNode)
        assertEquals(WearProbeOutcome.BUSY, runner.run(new).outcome)
        assertTrue(new.actions.isEmpty())

        old.registration.complete(Unit)
        assertEquals(WearProbeOutcome.CONFIRMED, runner.run(new).outcome)
        assertEquals(NODE, old.removedNode)
        assertTrue(old.sent.isEmpty())
    }

    @Test fun enforcesTheProtocolShapeAndUtf8Limits() {
        val valid = WearProbeMessage(WearProbeMessageType.TEXT, "A_z-9", "🎒".repeat(30))
        assertEquals(valid, WearProbeProtocol.decode(WearProbeProtocol.encode(valid)))
        assertEquals(valid.copy(text = ""), WearProbeProtocol.decode(WearProbeProtocol.encode(valid.copy(text = ""))))
        assertEquals(
            WearProbeMessage(WearProbeMessageType.PONG, "id"),
            decode("""{"schemaVersion":1.0,"messageType":"PONG","messageId":"id"}""")
        )
        val invalid = listOf(
            """{"schemaVersion":"1","messageType":"PONG","messageId":"id"}""",
            """{"schemaVersion":2,"messageType":"PONG","messageId":"id"}""",
            """{"schemaVersion":1,"messageType":"pong","messageId":"id"}""",
            """{"schemaVersion":1,"messageType":"PONG","messageId":"."}""",
            """{"schemaVersion":1,"messageType":"PONG","messageId":"${"a".repeat(65)}"}""",
            """{"schemaVersion":1,"messageType":"PONG","messageId":"x","messageId":"id"}""",
            """{"schemaVersion":1,"messageType":"PING","messageId":"id","payload":null}""",
            """{"schemaVersion":1,"messageType":"ACK","messageId":"id","debug":true}""",
            """{"schemaVersion":1,"messageType":"TEXT","messageId":"id"}""",
            """{"schemaVersion":1,"messageType":"TEXT","messageId":"id","payload":{"text":42}}""",
            """{"schemaVersion":1,"messageType":"TEXT","messageId":"id","payload":{"text":"x","other":"y"}}""",
            """{"schemaVersion":1,"messageType":"TEXT","messageId":"id","payload":{"text":"\uD800"}}""",
            """{"schemaVersion":1,"messageType":"TEXT","messageId":"id","payload":{"text":"${"🎒".repeat(31)}"}}""",
            """{"schemaVersion":1,"messageType":"READY","messageId":"id"}{}"""
        )
        invalid.forEach { assertNull(it, decode(it)) }
        val minimal = """{"schemaVersion":1,"messageType":"READY","messageId":"id"}"""
        assertEquals(WearProbeMessage(WearProbeMessageType.READY, "id"), decode(minimal.padEnd(1024)))
        assertNull(decode(minimal.padEnd(1025)))
        assertNull(WearProbeProtocol.decode(byteArrayOf(0xC3.toByte(), 0x28)))
    }

    private fun decode(text: String): WearProbeMessage? =
        WearProbeProtocol.decode(text.toByteArray(Charsets.UTF_8))

    private fun runner() = WearProbeRunner(
        timeouts = WearProbeTimeouts(xms = 1_000, permission = 1_000, reply = 150, cleanup = 150),
        now = { 123L }
    )

    private class FakeTransport : WearProbeTransport {
        var companions = listOf(WearProbeCompanion("com.xiaomi.wearable", "3.59.1"))
        var nodes = listOf(NODE)
        var installedNodes = setOf(NODE)
        var guardRpk = false
        var hasPermission = true
        var requestGranted = true
        var registration = CompletableDeferred(Unit)
        val registrationStarted = CompletableDeferred<Unit>()
        var listener: ((String, ByteArray) -> Unit)? = null
        var onSend: (WearProbeMessage) -> Unit = {}
        val actions = mutableListOf<String>()
        val sent = mutableListOf<WearProbeMessage>()
        var removedNode: String? = null

        override fun companionApps(): List<WearProbeCompanion> = companions

        override suspend fun connectedNodeIds(): List<String> {
            actions += "discover"
            return nodes
        }

        override suspend fun isWearAppInstalled(nodeId: String): Boolean {
            actions += "installed"
            if (guardRpk && !hasPermission) throw PermissionDeniedException("test")
            return nodeId in installedNodes
        }

        override suspend fun checkPermission(nodeId: String): Boolean {
            actions += "permission"
            return hasPermission
        }

        override suspend fun requestPermission(nodeId: String): Boolean {
            actions += "request"
            if (requestGranted) hasPermission = true
            return requestGranted
        }

        override fun addListener(nodeId: String, onMessage: (String, ByteArray) -> Unit): Deferred<Unit> {
            actions += "add"
            listener = onMessage
            registrationStarted.complete(Unit)
            return registration
        }

        override fun removeListener(nodeId: String): Deferred<Unit> {
            actions += "remove"
            listener = null
            removedNode = nodeId
            return CompletableDeferred(Unit)
        }

        override suspend fun send(nodeId: String, frame: ByteArray) {
            val message = checkNotNull(WearProbeProtocol.decode(frame))
            actions += message.type.name
            sent += message
            onSend(message)
        }

        fun deliver(message: WearProbeMessage, node: String = NODE) {
            listener?.invoke(node, WearProbeProtocol.encode(message))
        }

        fun replyTo(message: WearProbeMessage) {
            val reply = when (message.type) {
                WearProbeMessageType.PING -> WearProbeMessageType.PONG
                WearProbeMessageType.TEXT -> WearProbeMessageType.ACK
                else -> error("Unexpected request type")
            }
            deliver(WearProbeMessage(reply, message.id))
        }
    }

    private companion object {
        const val NODE = "private-node-id"
    }
}
