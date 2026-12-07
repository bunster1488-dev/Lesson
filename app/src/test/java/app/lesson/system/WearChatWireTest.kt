package app.lesson.system

import app.lesson.ai.LessonChatStore
import app.lesson.ai.ChatTurn
import app.lesson.ai.AiContextEngine
import app.lesson.ai.AiStudyContext
import app.lesson.ai.wearChatId
import app.lesson.ai.wearThreadChatId
import app.lesson.ui.Words
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class WearChatWireTest {
    @get:Rule val temporaryFolder = TemporaryFolder()
    private val now = 1_796_490_481_524L
    private val id = "$now-a1b2c3d4e5f6a7b8"
    private val selection = 21L
    private val thread = "${now - 500}-1111222233334444"

    @Test fun modelMenuNamesTheBlockingSettingAndDoesNotNeedAProtocolChange() {
        val cases = listOf(
            listOf(false, false, false, false, false) to WearCloudAvailability.NO_PROFILE,
            listOf(true, false, false, false, false) to WearCloudAvailability.GLOBAL_OFF,
            listOf(true, true, false, false, false) to WearCloudAvailability.BAND_OFF,
            listOf(true, true, true, false, false) to WearCloudAvailability.NEW_CHATS_OFF,
            listOf(true, true, true, true, false) to WearCloudAvailability.PROFILE_UNAVAILABLE,
            listOf(true, true, true, true, true) to WearCloudAvailability.READY,
        )
        for ((flags, expected) in cases) {
            val availability = WearCloudAvailability.resolve(flags[0], flags[1], flags[2], flags[3], flags[4])
            assertEquals(expected, availability)
            for (language in listOf("en", "ru", "ro")) {
                val hint = availability.bandHint(Words(language)) ?: continue
                assertTrue(hint.length <= 120)
                val known = JSONObject(WearChatWire.response(id, selection, hint, WearChatKind.MODELS,
                    listOf("1. Device model"), threadId = thread))
                val empty = JSONObject(WearChatWire.response(id, selection, hint, WearChatKind.CONTEXT, threadId = thread))
                assertEquals(hint, known.getString("text"))
                assertEquals(hint, empty.getString("text"))
                assertFalse(empty.has("choices"))
            }
        }
    }

    @Test fun everyAllowlistedActionDecodesAndExtraContentIsRejected() {
        val threaded = setOf(WearChatAction.CUSTOM, WearChatAction.MODEL_LIST, WearChatAction.MODEL_SELECT, WearChatAction.NETWORK_HELP)
        for (action in WearChatAction.entries.filterNot { it in threaded }) {
            val packet = frame("CHAT_REQUEST", ""","action":"${action.name}""" + "\"")
            assertEquals(WearChatIncoming.Request(id, selection, action), WearChatWire.decodeIncoming(packet))
        }
        assertNull(WearChatWire.decodeIncoming(frame("CHAT_REQUEST", ""","action":"OPEN","prompt":"foo""" + "\"")))
        assertNull(WearChatWire.decodeIncoming(frame("CHAT_REQUEST", ""","action":"OPEN","action":"QUIZ""" + "\"")))
        assertNull(WearChatWire.decodeIncoming(frame("CHAT_REQUEST", ""","action":"ASSET""" + "\"")))
    }

    @Test fun customQuestionRequiresAThreadAndBoundedPrintableText() {
        fun question(text: String, scope: String? = thread) = frame(
            "CHAT_REQUEST", ""","action":"CUSTOM","text":${JSONObject.quote(text)}""" +
                scope?.let { ""","threadId":"$it"""" }.orEmpty(),
        )
        val text = "Что такое fotosinteză? 🌱"
        assertEquals(WearChatIncoming.Request(id, selection, WearChatAction.CUSTOM, thread, text),
            WearChatWire.decodeIncoming(question(text)))
        assertNull(WearChatWire.decodeIncoming(question(text, null)))
        assertNull(WearChatWire.decodeIncoming(question(text, "invalid")))
        for (invalid in listOf("", "  why?", "line\nbreak", "a\u2028b", "a\u007fb", "a".repeat(121))) {
            assertNull(WearChatWire.decodeIncoming(question(invalid)))
        }
        val scoped = ""","threadId":"$thread""""
        assertNull(WearChatWire.decodeIncoming(frame("CHAT_REQUEST", ",\"action\":\"CUSTOM\",\"text\":\"\\ud800\"$scoped")))
        assertNull(WearChatWire.decodeIncoming(frame("CHAT_REQUEST", ",\"action\":\"OPEN\"$scoped")))
        assertNull(WearChatWire.decodeIncoming(frame("CHAT_REQUEST", ",\"action\":\"EXPLAIN\",\"text\":\"unexpected\"")))
        assertEquals(WearChatIncoming.Request(id, selection, WearChatAction.EXPLAIN, thread),
            WearChatWire.decodeIncoming(frame("CHAT_REQUEST", ",\"action\":\"EXPLAIN\"$scoped")))
    }

    @Test fun modelAndNetworkCommandsRequireAThreadAndExactFields() {
        val scope = ",\"threadId\":\"$thread\""
        val listId = "${now - 1}-1111222233334444"
        for (action in listOf(WearChatAction.MODEL_LIST, WearChatAction.NETWORK_HELP)) {
            val command = ",\"action\":\"${action.name}\""
            assertEquals(WearChatIncoming.Request(id, selection, action, thread),
                WearChatWire.decodeIncoming(frame("CHAT_REQUEST", command + scope)))
            assertNull(WearChatWire.decodeIncoming(frame("CHAT_REQUEST", command)))
            assertNull(WearChatWire.decodeIncoming(frame("CHAT_REQUEST", "$command$scope,\"choice\":0")))
        }
        val select = ",\"action\":\"MODEL_SELECT\"$scope,\"listId\":\"$listId\""
        assertEquals(WearChatIncoming.Request(id, selection, WearChatAction.MODEL_SELECT, thread,
            listId = listId, choice = 0), WearChatWire.decodeIncoming(frame("CHAT_REQUEST", "$select,\"choice\":0")))
        for (invalid in listOf(select, "$select,\"choice\":4", "$select,\"choice\":\"0\"",
            "$select,\"choice\":0,\"model\":\"custom\"", "$select,\"choice\":0,\"choice\":1")) {
            assertNull(WearChatWire.decodeIncoming(frame("CHAT_REQUEST", invalid)))
        }
        assertNull(WearChatWire.decodeIncoming(frame("CHAT_REQUEST", "$select,\"choice\":0", selection = null)))
    }

    @Test fun modelOffersSurviveRestartAndAreScopedToSelectionAndThread() {
        val path = File(temporaryFolder.root, "offers")
        val journal = WearChatJournal(path)
        val cloud = "named:" + "a".repeat(64)
        journal.admit(id, selection, "MODEL_LIST", now, thread)
        val offered = listOf(WearChatContent.LOCAL, cloud)
        val options = listOf("On-device", "Cloud name")
        val frame = WearChatWire.response(id, selection, "Choose", WearChatKind.MODELS, options, threadId = thread)
        journal.complete(id, selection, WearChatJournal.Reply(frame, offeredModels = offered))
        val reopened = WearChatJournal(path)
        assertEquals(WearChatContent.LOCAL, reopened.offeredModel(id, selection, thread, 0, now + 1))
        assertEquals(cloud, reopened.offeredModel(id, selection, thread, 1, now + 1))
        assertNull(reopened.offeredModel(id, selection, thread, 2, now + 1))
        assertNull(reopened.offeredModel(id, selection, id, 1, now + 1))
        assertNull(reopened.offeredModel(id, selection + 1, thread, 1, now + 1))
        assertFalse(frame.contains(cloud))
        assertTrue(runCatching {
            WearChatWire.response(id, selection, "Choose", WearChatKind.MODELS, listOf("Same", "Same"), threadId = thread)
        }.isFailure)
    }

    @Test fun cloudConversationKeepsFourCompletedExchangesForTheSameProvider() {
        val provider = "named:" + "a".repeat(64)
        val other = "named:" + "b".repeat(64)
        val completed = (0..4).map {
            ChatTurn("wear-${now + it}-a1b2c3d4e5f6a7b8", "Question $it", "Answer $it", wearCloudProvider = provider)
        }
        val turns = completed + listOf(
            ChatTurn("wear-${now + 5}-a1b2c3d4e5f6a7b8", "Local question", "Local answer"),
            ChatTurn("wear-${now + 6}-a1b2c3d4e5f6a7b8", "Other cloud question", "Other answer", wearCloudProvider = other),
            ChatTurn("wear-${now + 7}-a1b2c3d4e5f6a7b8", "Unanswered", wearCloudProvider = provider),
            ChatTurn("phone", "Phone question", "Phone answer", wearCloudProvider = provider),
        )
        val recent = WearChatContent.recentHistory(turns, provider)
        assertEquals(completed.takeLast(4), recent)
        assertEquals("Other cloud question", WearChatContent.recentHistory(turns, null).last().question)
        val context = JSONObject(AiContextEngine.userMessage("Correct that", AiStudyContext(),
            recent.map { it.question to it.answer }, "", historyLimit = 4))
        assertEquals(4, context.getJSONArray("recentExchanges").length())
        assertEquals("Answer 4", context.getJSONArray("recentExchanges").getJSONObject(3).getString("answer"))
    }

    @Test fun acknowledgementStatusAndReplyPreserveThreadIdentity() {
        val suffix = ""","threadId":"$thread""""
        assertEquals(WearChatIncoming.Ack(id, selection, thread), WearChatWire.decodeIncoming(frame("CHAT_ACK", suffix)))
        assertEquals(WearChatIncoming.Cancel(id, selection, thread),
            WearChatWire.decodeIncoming(frame("CHAT_CANCEL", suffix)))
        assertNull(WearChatWire.decodeIncoming(frame("CHAT_CANCEL", suffix, selection = null)))
        assertEquals(thread, JSONObject(WearChatWire.status(id, selection, WearChatStatus.RUNNING, thread)).getString("threadId"))
        val answer = WearChatWire.response(id, selection, "🧮абв".repeat(300), threadId = thread)
        assertTrue(answer.toByteArray().size <= WearChatWire.MAX_FRAME_BYTES)
        assertEquals(thread, JSONObject(answer).getString("threadId"))
        assertFalse(JSONObject(WearChatWire.response(id, selection, "Legacy answer")).has("threadId"))
    }

    @Test fun threadIdSurvivesJournalRestartAndScopesQuizResult() {
        val path = File(temporaryFolder.root, "thread-journal")
        val journal = WearChatJournal(path)
        journal.admit(id, selection, "QUIZ", now, thread)
        val gradeId = "${now + 1}-a1b2c3d4e5f6a7b8"
        journal.admit(gradeId, selection, "QUIZ_ANSWER:$id:1", now + 10, thread)
        journal.complete(gradeId, selection, WearChatJournal.Reply(
            WearChatWire.response(gradeId, selection, "Correct.", WearChatKind.EVALUATION, threadId = thread), gradedQuiz = id,
        ))
        val reopened = WearChatJournal(path)
        assertEquals(thread, reopened.find(id, now + 100)?.threadId)
        assertNull(reopened.grade(id, selection, now + 100))
        assertNull(reopened.grade(id, selection, now + 100, id))
        assertEquals(thread, JSONObject(reopened.grade(id, selection, now + 100, thread)?.frame!!).getString("threadId"))
    }

    @Test fun pendingArchiveCanBeCompletedAfterRestartWithoutDiscardingTheWireReply() {
        val path = File(temporaryFolder.root, "pending-archive")
        val journal = WearChatJournal(path)
        journal.admit(id, selection, "QUIZ", now, thread)
        val frame = WearChatWire.response(id, selection, "2 + 2?", WearChatKind.QUIZ,
            choices = listOf("3", "4"), threadId = thread)
        val quiz = WearChatContent.Quiz(1, 2, "Sum of two and two", "en")
        val archive = WearChatJournal.Archive(wearThreadChatId(thread), ChatTurn("wear-$id", "Quiz", "2 + 2? · 3 · 4"))
        val reply = WearChatJournal.Reply(frame, quiz, archive = archive)
        journal.complete(id, selection, reply)
        val reopened = WearChatJournal(path)
        assertEquals(reply, reopened.find(id, now + 100)?.reply)
        reopened.markArchived(id)
        assertEquals(reply.copy(archive = null), WearChatJournal(path).find(id, now + 200)?.reply)
        assertFalse(path.readText().contains(archive.turn.answer))
    }

    @Test fun checksEnvelopeAndRejectsUntrustedChoiceAndEncoding() {
        assertEquals(WearChatIncoming.Cancel(id, selection), WearChatWire.decodeIncoming(frame("CHAT_CANCEL")))
        assertEquals(WearChatIncoming.Ack(id, selection), WearChatWire.decodeIncoming(frame("CHAT_ACK")))
        assertEquals(WearChatIncoming.QuizAnswer(id, selection, id, 3), WearChatWire.decodeIncoming(
            frame("QUIZ_ANSWER", ""","quizId":"$id","choice":3"""),
        ))
        for (choice in listOf("4", "-1", "1.0", "\"1\"", "1e0")) {
            assertNull(WearChatWire.decodeIncoming(frame("QUIZ_ANSWER", ""","quizId":"$id","choice":$choice""")))
        }
        assertNull(WearChatWire.decodeIncoming(frame("CHAT_CANCEL").toString(Charsets.UTF_8).replace("CHAT_CANCEL-$id", "wrong").toByteArray()))
        assertNull(WearChatWire.decodeIncoming(byteArrayOf(123, 34, 0xC0.toByte(), 34, 125)))
        assertNull(WearChatWire.decodeIncoming(ByteArray(WearChatWire.MAX_FRAME_BYTES + 1)))
    }

    @Test fun longUnicodeIsClippedByBytesAndQuizDoesNotRevealTheKey() {
        val response = WearChatWire.response(id, selection, "🧮абв\\\"".repeat(500))
        assertTrue(response.toByteArray().size <= WearChatWire.MAX_FRAME_BYTES)
        val json = JSONObject(response)
        assertTrue(json.getBoolean("moreOnPhone"))
        assertEquals("CHAT_RESPONSE-$id", json.getString("messageId"))
        val quiz = JSONObject(WearChatWire.response(id, selection, "Вопрос", WearChatKind.QUIZ, listOf("A", "B")))
        assertFalse(quiz.has("correctIndex"))
        assertEquals(2, quiz.getJSONArray("choices").length())
        val card = JSONObject(WearChatWire.response(id, selection, "Front", WearChatKind.CARD, cardBack = "Back"))
        assertEquals("Back", card.getString("cardBack"))
        assertFalse(card.has("choices"))
    }

    @Test fun onlyOpenCanBootstrapWithoutSelectionAndAckRequiresSelection() {
        assertEquals(WearChatIncoming.Request(id, null, WearChatAction.OPEN),
            WearChatWire.decodeIncoming(frame("CHAT_REQUEST", ",\"action\":\"OPEN\"", null)))
        assertNull(WearChatWire.decodeIncoming(frame("CHAT_REQUEST", ",\"action\":\"EXPLAIN\"", null)))
        assertNull(WearChatWire.decodeIncoming(frame("CHAT_ACK", selection = null)))
        assertNull(WearChatWire.decodeIncoming(frame("CHAT_ACK", selection = 0)))
        assertEquals(selection, JSONObject(WearChatWire.contextChanged(selection)).getLong("selectionId"))
        assertFalse(JSONObject(WearChatWire.contextChanged(selection, enabled = false)).getBoolean("enabled"))
    }

    @Test fun journalReplaysCompletedAnswerAndQuizAfterRestart() {
        val path = File(temporaryFolder.root, "journal")
        val journal = WearChatJournal(path)
        assertEquals(WearChatJournal.Decision.NEW, journal.admit(id, selection, "QUIZ", now))
        val frame = WearChatWire.response(id, selection, "What is 2 + 2?", WearChatKind.QUIZ, listOf("3", "4"))
        val quiz = WearChatContent.Quiz(1, 2, "Two plus two equals four.", "en")
        journal.complete(id, selection, WearChatJournal.Reply(frame, quiz))
        val reopened = WearChatJournal(path)
        assertEquals(WearChatJournal.Decision.REPLAY, reopened.admit(id, selection, "QUIZ", now + 8_000))
        val saved = reopened.find(id, now + 8_000)
        assertEquals(selection, saved?.selection)
        assertEquals(JSONObject(frame).toString(), saved?.reply?.frame)
        assertEquals(quiz, saved?.reply?.quiz)
        val gradeId = "${now + 1}-a1b2c3d4e5f6a7b8"
        assertEquals(WearChatJournal.Decision.NEW, reopened.admit(gradeId, selection, "QUIZ_ANSWER:$id:1", now + 8_000))
        val grade = WearChatWire.response(gradeId, selection, "Correct.", WearChatKind.EVALUATION)
        reopened.complete(gradeId, selection, WearChatJournal.Reply(grade, gradedQuiz = id))
        assertEquals(WearChatJournal.Reply(JSONObject(grade).toString(), gradedQuiz = id),
            WearChatJournal(path).grade(id, selection, now + 9_000))
    }

    @Test fun changingSelectionPurgesOldTextButKeepsRetryTombstones() {
        val path = File(temporaryFolder.root, "journal")
        val journal = WearChatJournal(path)
        journal.admit(id, selection, "OPEN", now)
        journal.complete(id, selection, WearChatJournal.Reply(WearChatWire.response(id, selection, "old private text")))
        journal.discardOtherReplies(selection + 1)
        val reopened = WearChatJournal(path)
        assertFalse(path.readText().contains("old private text"))
        assertNull(reopened.find(id, now)?.reply)
        assertEquals(selection, reopened.find(id, now)?.selection)
        assertEquals(WearChatJournal.Decision.REPLAY, reopened.admit(id, selection + 1, "OPEN", now))
        val later = now + WearChatWire.REQUEST_RETENTION_MS + 1
        assertEquals(WearChatJournal.Decision.REJECTED, reopened.admit(id, selection + 1, "OPEN", later))
        assertEquals(WearChatJournal.Decision.NEW, reopened.admit("$later-b1b2c3d4e5f6a7b8", selection + 1, "OPEN", later))
        assertFalse(path.readText().contains(id))
    }

    @Test fun incompleteAndLegacyJournalEntriesNeverStartAnotherRequest() {
        val path = File(temporaryFolder.root, "journal")
        path.writeText("$id\n")
        val pendingId = "${now + 1}-a1b2c3d4e5f6a7b8"
        val journal = WearChatJournal(path)
        assertEquals(WearChatJournal.Decision.REPLAY, journal.admit(id, selection, "EXPLAIN", now))
        assertEquals(WearChatJournal.Decision.NEW, journal.admit(pendingId, selection, "EXPLAIN", now))
        val reopened = WearChatJournal(path)
        assertEquals(WearChatJournal.Decision.REPLAY, reopened.admit(pendingId, selection, "EXPLAIN", now))
        assertNull(reopened.find(id, now)?.selection)
        assertNull(reopened.find(pendingId, now)?.reply)
    }

    @Test fun aClockRollbackCannotDropAnAdmittedRequest() {
        val path = File(temporaryFolder.root, "journal")
        val journal = WearChatJournal(path)
        assertEquals(WearChatJournal.Decision.NEW, journal.admit(id, selection, "EXPLAIN", now))
        val rolledBack = now - 600_000L
        assertEquals(WearChatJournal.Decision.NEW,
            journal.admit("$rolledBack-b1b2c3d4e5f6a7b8", selection, "EXPLAIN", rolledBack))
        assertEquals(WearChatJournal.Decision.REPLAY, WearChatJournal(path).admit(id, selection, "EXPLAIN", now))
    }

    @Test fun failedWriteDoesNotAdmitTheRequestInMemory() {
        val parent = File(temporaryFolder.root, "blocked-parent").apply { writeText("unavailable") }
        val path = File(parent, "journal")
        val journal = WearChatJournal(path)
        assertTrue(runCatching { journal.admit(id, selection, "EXPLAIN", now) }.isFailure)
        assertNull(journal.find(id, now))
    }

    @Test fun watchRequestsUseTheOriginalLocalDayAndKeepOrdinaryChatsSeparate() {
        val madeAt = Instant.parse("2026-12-05T22:32:00Z").toEpochMilli()
        val chatId = wearChatId(madeAt, ZoneId.of("Europe/Chisinau"))
        val snapshot = JSONArray("""[{"id":"existing-phone-chat","turns":[]},{"id":"$chatId","turns":[]}]""")
        val (phone, band) = LessonChatStore.decode(snapshot)
        assertNull(phone.wearDay)
        assertEquals(LocalDate.of(2026, 12, 6), band.wearDay)
    }

    @Test fun explicitBandThreadsRemainSeparateFromDailyAndPhoneChats() {
        val first = wearThreadChatId(thread)
        val second = wearThreadChatId(id)
        val snapshot = JSONArray(listOf("phone-chat", wearChatId(now), first, second).map {
            JSONObject().put("id", it).put("turns", JSONArray())
        })
        val chats = LessonChatStore.decode(snapshot)
        assertEquals(listOf(false, true, true, true), chats.map { it.fromWear })
        assertEquals(listOf(first, second), chats.filter { it.wearThread }.map { it.id })
        assertTrue(chats.filter { it.wearThread }.all { it.wearDay == null })
    }

    private fun frame(type: String, fields: String = "", selection: Long? = this.selection): ByteArray {
        val scope = selection?.let { ""","selectionId":$it""" }.orEmpty()
        return """{"schemaVersion":1,"messageType":"$type","messageId":"$type-$id","requestId":"$id","timestamp":$now$scope$fields}""".toByteArray()
    }
}
