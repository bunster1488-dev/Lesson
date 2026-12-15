package app.lesson.data

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import app.lesson.ai.AiSessionPhase
import app.lesson.ai.AiViewModel
import app.lesson.ai.LessonStudySession
import app.lesson.ai.LessonStudySessionCodec
import app.lesson.ai.LessonStudyTurn
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class StudySessionImportTest {
    private val app = RuntimeEnvironment.getApplication()
    private val db = LessonDatabase.get(app)
    private val dao = db.dao()
    private val active = LessonStudySession("today", 1L, "Biology", draft = "restored draft",
        pendingQuestion = "Continue?", partialAnswer = "One example is",
        turns = listOf(LessonStudyTurn("What is osmosis?", "Water moves across a membrane.")))
    private val extra = LessonStudySession("review", 2L, "Chemistry", draft = "review")

    @Before @After fun resetRobolectricDatabase() = runBlocking {
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER IF EXISTS stop_session_insert")
        dao.clearAiSessions()
    }

    private fun model(store: ViewModelStore) =
        ViewModelProvider(store, ViewModelProvider.AndroidViewModelFactory(app))[AiViewModel::class.java]

    private suspend fun restore(vararg sessions: LessonStudySession) {
        val rows = sessions.map {
            LessonAiSessionEntity(it.key, it.subjectId, System.currentTimeMillis(), LessonStudySessionCodec.encode(listOf(it)))
        }
        PortableLessonBackup.restore(app, PortableLessonBackup.Snapshot(
            "{}", JSONObject(), JSONArray(), rows, emptyList(), null, false,
        ))
    }

    private suspend fun persisted() = dao.recentAiSessions().map {
        LessonStudySessionCodec.decodeAll(it.payload).single()
    }.toSet()

    @Test fun pendingDraftCannotOverwriteAMergedSessionOrTrimTheOtherImportedKey() = runBlocking {
        val store = ViewModelStore()
        val reopened = ViewModelStore()
        try {
            val vm = model(store)
            vm.beginStudySession("local", 3L, "Unrelated")
            val local = requireNotNull(vm.state.value.studySession)
            vm.beginStudySession(active.key, active.subjectId, active.context)
            restore() // An empty studySessions list is a no-op; also initializes the independent stores.
            assertTrue(local in persisted())
            vm.updateStudyDraft(active.key, "unsaved before restore")
            restore(active, extra)
            val expected = setOf(local, active, extra)
            withTimeout(5_000) { vm.state.first { it.studySession == active && it.studyHistory.toSet() == expected } }
            assertEquals(AiSessionPhase.CANCELLED, vm.state.value.phase)
            assertTrue(vm.state.value.stopped)
            delay(700) // Twice the 350 ms save delay: catch a stale queued write even after the UI refresh.
            assertEquals(expected, persisted())
            store.clear() // onCleared also flushes a session.
            assertEquals(expected, persisted())
            val next = model(reopened)
            next.beginStudySession(active.key, active.subjectId, "New lesson label")
            assertEquals(active, next.state.value.studySession)
            next.updateStudyDraft(active.key, "new edit")
            next.flushStudySession(active.key)
            assertEquals(setOf(local, extra, active.copy(draft = "new edit")), persisted())
        } finally {
            store.clear()
            reopened.clear()
        }
    }

    @Test fun failedBatchDoesNotPublishAPartialRestoreAndRetryKeepsAnUnrelatedDraft() = runBlocking {
        val store = ViewModelStore()
        try {
            val vm = model(store)
            vm.beginStudySession("local", 3L, "Unrelated")
            val local = requireNotNull(vm.state.value.studySession)
            restore()
            db.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER stop_session_insert BEFORE INSERT ON lesson_ai_sessions WHEN NEW.sessionKey = 'review' " +
                    "BEGIN SELECT RAISE(ABORT, 'injected insert failure'); END"
            )
            assertTrue(runCatching { restore(active, extra) }.isFailure)
            assertEquals(setOf(local), persisted())
            assertEquals(listOf(local), vm.state.value.studyHistory)
            db.openHelper.writableDatabase.execSQL("DROP TRIGGER stop_session_insert")
            vm.updateStudyDraft(local.key, "keep this draft")
            restore(active, extra)
            val expected = setOf(local.copy(draft = "keep this draft"), active, extra)
            withTimeout(5_000) { vm.state.first { it.studyHistory.toSet() == expected } }
            delay(700)
            assertEquals(expected, persisted())
            assertEquals(local.key, vm.state.value.studySession?.key)
        } finally {
            store.clear()
        }
    }

    @Test fun twoQuickMergesDoNotDropAnUnrelatedQueuedEdit() = runBlocking {
        val store = ViewModelStore()
        try {
            val vm = model(store)
            vm.beginStudySession("local", 3L, "Unrelated")
            restore()
            vm.updateStudyDraft("local", "new local draft")
            val local = requireNotNull(vm.state.value.studySession)
            restore(active)
            restore(extra)
            delay(700)
            assertEquals(setOf(local, active, extra), persisted())
            assertEquals(local, vm.state.value.studySession)
        } finally {
            store.clear()
        }
    }

    @Test fun eightRecentIsADisplayLimitNotPermissionToDeleteOrOverwriteHiddenHistory() = runBlocking {
        val store = ViewModelStore()
        val reopened = ViewModelStore()
        try {
            val vm = model(store)
            vm.beginStudySession(active.key, active.subjectId, active.context)
            vm.updateStudyDraft(active.key, "old draft")
            val recent = (1..8).map { LessonStudySession("recent:$it", 3L, "Study", draft = "draft $it") }
            // Simulate a merge whose imported active key and a second key are older than the visible window.
            recent.forEachIndexed { index, session ->
                dao.upsertAiSession(LessonAiSessionEntity(session.key, session.subjectId, Long.MAX_VALUE - index,
                    LessonStudySessionCodec.encode(listOf(session))))
            }
            restore(active, extra)
            vm.beginStudySession(active.key, active.subjectId, "Do not create a new session")
            assertEquals(active, vm.state.value.studySession)
            assertEquals(8, vm.state.value.studyHistory.size)
            vm.flushStudySession(active.key)
            store.clear()
            assertEquals(recent.toSet(), persisted())

            val next = model(reopened)
            next.beginStudySession(extra.key, extra.subjectId, "Open exact key")
            assertEquals(extra, next.state.value.studySession)
            next.beginStudySession(active.key, active.subjectId, "Open exact key")
            assertEquals(active, next.state.value.studySession)
            next.beginStudySession("new", 3L, "New lesson")
            next.beginStudySession(extra.key, extra.subjectId, "Reopen after a new lesson")
            assertEquals(extra, next.state.value.studySession)
            assertEquals(recent.toSet(), persisted())
        } finally {
            store.clear()
            reopened.clear()
        }
    }

    @Test fun malformedSessionCannotOverwriteAnotherKeyButTheEarlyPayloadStillOpens() {
        val early = JSONObject().put("key", active.key).put("subjectId", active.subjectId).put("draft", "old")
        val row = JSONObject().put("id", active.key).put("subject", active.subjectId)
            .put("updatedAt", 1).put("payload", early.toString())
        val data = JSONObject().put("school", "{}").put("settings", JSONObject()).put("chats", JSONArray())
            .put("studySessions", JSONArray().put(row)).put("providers", JSONArray()).put("remoteEnabled", false)
        fun open() = PortableLessonBackup.open(PortableLessonBackup.seal(data.toString(), "test-pass"), "test-pass")
        assertEquals(active.key, open().studySessions.single().sessionKey)
        row.put("id", "different-key")
        assertThrows(IllegalArgumentException::class.java) { open() }
    }
}
