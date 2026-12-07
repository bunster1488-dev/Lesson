package app.lesson.system

import app.lesson.ai.AiStudyContext
import app.lesson.alarmless.AlarmLessStore
import app.lesson.data.BookEntity
import app.lesson.data.BookTextIndexStatus
import app.lesson.data.BookTextPage
import app.lesson.data.LessonDatabase
import app.lesson.data.LessonRepository
import app.lesson.data.SubjectEntity
import app.lesson.lessupdate.LessUpdateStore
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class WearLessonContextTest {
    @Test fun creatingTimedItemsUsesExistingSchedulersAndDoesNotDuplicateOnRetry() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val whenText = "${LocalDate.now().plusDays(2)}T09:05"
        suspend fun create(kind: String, id: String, title: String): String {
            val raw = JSONObject().put("schemaVersion", 1).put("messageType", kind).put("requestId", id)
                .put("title", title).put("when", whenText)
            val request = requireNotNull(WearDeviceSync.decode(raw.toString().toByteArray()))
            return JSONObject(WearDeviceSync.reply(app, request)).getString("status")
        }
        val alarmId = "1796576550000-0123456789abcdef"
        val reminderId = "1796576550001-0123456789abcdef"
        val alarms = AlarmLessStore.get(app)
        val reminders = LessUpdateStore.get(app)
        WearBridgeProvider.setScheduledEnabled(app, false)
        assertEquals("SHARING_OFF", create("ALARM_CREATE", alarmId, "Wear test alarm"))
        try {
            WearBridgeProvider.setScheduledEnabled(app, true)
            val alarmStatus = create("ALARM_CREATE", alarmId, "Wear test alarm")
            assertTrue(alarmStatus in setOf("OK", "ACCESS_REQUIRED"))
            assertEquals(alarmStatus, create("ALARM_CREATE", alarmId, "Wear test alarm"))
            assertEquals(545, alarms.allAlarms().single { it.title == "Wear test alarm" }.minuteOfDay)
            repeat(2) { assertEquals("OK", create("REMINDER_CREATE", reminderId, "Wear test reminder")) }
            assertEquals(5, reminders.reminders.value.single { it.title == "Wear test reminder" }.time.minute)
        } finally {
            alarms.allAlarms().filter { it.title == "Wear test alarm" }.forEach { alarms.delete(it.id, it.revision) }
            reminders.reminders.value.filter { it.title == "Wear test reminder" }.forEach { reminders.delete(it.id) }
            WearBridgeProvider.setScheduledEnabled(app, false)
        }
    }

    @Test fun commaChapterAndHomeworkResolveToTheCurrentSubjectsIndexedTextbook() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val db = LessonDatabase.get(app)
        val dao = db.dao()
        val biology = dao.upsertSubject(SubjectEntity(name = "Биология"))
        val physics = dao.upsertSubject(SubjectEntity(name = "Физика"))
        suspend fun index(subject: Long, name: String, title: String): Long {
            val book = BookEntity(title = name, uri = "content://wear-test/books/$subject", subjectId = subject)
            val id = dao.upsertBook(book)
            LessonRepository(db).replaceBookTextIndex(book.copy(id = id), BookTextIndexStatus.READY,
                listOf(BookTextPage(7, "§ 2.11 $title\nТекст параграфа.")))
            return id
        }
        index(physics, "Physics", "Сила")
        val book = index(biology, "Biology", "Членистоногие")
        val context = WearLessonContext(app)
        val lesson = WearLessonContext.Lesson(biology, "Биология", "Членистоногие", listOf("2.11"))
        for (question in listOf("Расскажи про параграф 2,11", "Расскажи про параграф из ДЗ")) {
            val result = context.sources(question, AiStudyContext(), lesson)
            assertFalse(result.missingRequestedSection)
            val source = result.context.sources.single()
            assertEquals(book.toString(), source.objectId)
            assertEquals(7, source.page?.filePage)
            assertEquals("2.11", source.section)
        }
        assertTrue(context.sources("Расскажи про § 4", AiStudyContext(), lesson).missingRequestedSection)
    }
}
