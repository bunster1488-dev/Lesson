package app.lesson.system

import app.lesson.system.WearScheduleWire.AckResult
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class WearScheduleWireTest {
    @Test fun fragmentsKeepUnicodeIntactAndFitTheFrameLimit() {
        val body = "а".repeat(95) + "🌍" + "\"".repeat(200) + "Математика"
        val frames = WearScheduleWire.frames(5L, body)
        assertTrue(frames.all { it.size <= WearScheduleWire.MAX_FRAME_BYTES })
        val parsed = frames.map { JSONObject(it.toString(Charsets.UTF_8)) }
        assertEquals(body, parsed.joinToString("") { it.getString("payload") })
        assertEquals("499d105e", WearScheduleWire.checksum("Привет 🌍"))
        assertEquals(parsed.indices.toList(), parsed.map { it.getInt("index") })
        assertTrue(parsed.all { it.getInt("count") == frames.size })
    }

    @Test fun ackMustMatchAllTransferFieldsAndProtocolVersion() {
        val id = "11111111-2222-4333-8444-555555555555"
        val revision = 1_796_464_800_137L
        val checksum = WearScheduleWire.checksum("Привет 🌍")
        val ack = JSONObject().put("schemaVersion", 1).put("messageType", "SCHEDULE_ACK")
            .put("messageId", id).put("revision", revision).put("checksum", checksum)
        fun result() = WearScheduleWire.ackResult(ack.toString().toByteArray(), id, revision, checksum)

        assertEquals(AckResult.MATCHED, result())
        ack.put("revision", revision - 1)
        assertEquals(AckResult.REVISION_MISMATCH, result())
        ack.put("revision", revision).put("checksum", "32100000")
        assertEquals(AckResult.CHECKSUM_MISMATCH, result())
        ack.put("checksum", checksum).put("messageId", "other")
        assertEquals(AckResult.MESSAGE_ID_MISMATCH, result())
        ack.put("messageId", id).put("schemaVersion", 2)
        assertEquals(AckResult.SCHEMA_MISMATCH, result())
        ack.put("schemaVersion", 1).put("messageType", "PONG")
        assertEquals(AckResult.UNRELATED_MESSAGE, result())
        ack.remove("messageType")
        assertEquals(AckResult.MALFORMED, result())
        assertEquals(AckResult.MALFORMED, WearScheduleWire.ackResult(byteArrayOf(0), id, revision, checksum))
        assertEquals(AckResult.MALFORMED, WearScheduleWire.ackResult(
            ByteArray(WearScheduleWire.MAX_FRAME_BYTES + 1), id, revision, checksum,
        ))
    }

    @Test fun shelfFramesAndAcknowledgementsAreIndependentOfTheTimetable() {
        val id = "11111111-2222-4333-8444-555555555555"
        val body = "[ ]"
        val checksum = WearScheduleWire.checksum(body)
        val transfer = WearScheduleWire.Transfer.STUDY
        val frame = WearScheduleWire.frames(7L, body, id, transfer).single()
        assertEquals("STUDY_PART", JSONObject(frame.toString(Charsets.UTF_8)).getString("messageType"))
        val ack = JSONObject().put("schemaVersion", 1).put("messageType", "STUDY_ACK")
            .put("messageId", id).put("revision", 7L).put("checksum", checksum).toString().toByteArray()
        assertEquals(AckResult.UNRELATED_MESSAGE, WearScheduleWire.ackResult(ack, id, 7L, checksum))
        assertEquals(AckResult.MATCHED, WearScheduleWire.ackResult(ack, id, 7L, checksum, transfer))
        assertTrue(WearScheduleWire.studyReady("""{"schemaVersion":1,"messageType":"STUDY_READY"}""".toByteArray()))
    }
}
