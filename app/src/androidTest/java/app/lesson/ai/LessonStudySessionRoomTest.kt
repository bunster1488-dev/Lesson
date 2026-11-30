package app.lesson.ai

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.data.LessonAiSessionEntity
import app.lesson.data.LessonDatabase
import app.lesson.data.NoteEntity
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalWords
import app.lesson.ui.Preferences
import app.lesson.ui.Words
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class LessonStudySessionRoomTest {
    @get:Rule val compose = createComposeRule()

    @Test fun savedConversationDraftAndPendingAnswerSurviveRoomReopenAndOfferContinue() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "lesson-study-session-test.db"
        context.deleteDatabase(name)
        val session = LessonStudySession(
            key = "lesson-5:2026-11-29", subjectId = 5, context = "Biology · 09:00–09:45",
            turns = listOf(LessonStudyTurn("Explain osmosis", "Water moves through a selectively permeable membrane.")),
            draft = "Compare with diffusion", pendingQuestion = "Give one example", partialAnswer = "An example is"
        )
        val database = Room.databaseBuilder(context, LessonDatabase::class.java, name).build()
        try {
            database.dao().upsertAiSession(LessonAiSessionEntity(session.key, session.subjectId, 1L, LessonStudySessionCodec.encode(listOf(session))))
        } finally { database.close() }
        val reopened = Room.databaseBuilder(context, LessonDatabase::class.java, name).build()
        val restored = LessonStudySessionCodec.decodeAll(reopened.dao().recentAiSessions().single().payload).single()
        assertEquals(session, restored)
        reopened.close()
        context.deleteDatabase(name)

        val appDb = LessonDatabase.get(context)
        appDb.dao().upsertAiSession(LessonAiSessionEntity(session.key, session.subjectId, System.currentTimeMillis(), LessonStudySessionCodec.encode(listOf(session))))
        val started = AtomicBoolean(false)
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    LessonQuickAccessScreen(session.key, session.context) { started.set(true) }
                }
            }
        }
        compose.onNodeWithText("Continue session").assertIsDisplayed().performClick()
        assertTrue(started.get())
        appDb.dao().deleteAiSession(session.key)
    }

    @Test fun notePhotoUriSurvivesRoomReopen() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "lesson-note-photo-test.db"
        context.deleteDatabase(name)
        val note = NoteEntity(12, "Cell diagram", "Mitochondria", updatedAt = 1234, imageUri = "content://app.lesson.files/note-images/test.jpg")
        val database = Room.databaseBuilder(context, LessonDatabase::class.java, name).build()
        try {
            database.dao().upsertNote(note)
        } finally { database.close() }
        val reopened = Room.databaseBuilder(context, LessonDatabase::class.java, name).build()
        try {
            assertEquals(note, reopened.dao().allNotes().single())
        } finally {
            reopened.close()
            context.deleteDatabase(name)
        }
    }
}
