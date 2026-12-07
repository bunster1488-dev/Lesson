package app.lesson.system

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import app.lesson.ai.AiLibraryContext
import app.lesson.ai.currentTextbookHomework
import app.lesson.ai.AiSourceRef
import app.lesson.ai.AiStudyContext
import app.lesson.ai.MathImageMedia
import app.lesson.ai.NotesRetriever
import app.lesson.ai.LessonStudySessionCodec
import app.lesson.data.LessonDatabase
import app.lesson.ui.PreferencesStore
import app.lesson.ui.Words
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** Classroom topics and textbook references come from local Lesson records. */
internal class WearLessonContext(private val app: Context) {
    private val db = LessonDatabase.get(app)
    private val library = AiLibraryContext(app, db)

    data class Lesson(val subjectId: Long?, val subject: String, val topic: String, val homework: List<String>)
    data class Sources(val context: AiStudyContext, val missingRequestedSection: Boolean)

    suspend fun current(includeNext: Boolean = false): Lesson? {
        val now = LocalTime.now()
        val minute = now.hour * 60 + now.minute
        val lessons = JSONObject(WearScheduleSync.snapshot(app)).getJSONArray("days")
            .getJSONObject(0).getJSONArray("lessons")
        val rows = List(lessons.length(), lessons::getJSONObject)
        val row = rows.firstOrNull { minute in it.getInt("start") until it.getInt("end") }
            ?: rows.firstOrNull { includeNext && it.getInt("start") >= minute }
            ?: return null
        val label = row.getString("subject")
        val dao = db.dao()
        // Timetable snapshots bound labels for the watch. Only resolve a unique exact projection.
        val subject = dao.allSubjects().filter { WearScheduleWire.shortText(it.name, 40).equals(label, true) }.singleOrNull()
        val today = LocalDate.now().toEpochDay()
        val homework = subject?.let { item ->
            currentTextbookHomework(dao.allHomework(), item.id, today)?.text?.take(400).orEmpty()
        }.orEmpty()
        val numbers = sections(homework)
        val indexedTitle = subject?.let {
            findSections(it.id, numbers).firstOrNull()?.let { ref ->
                val resolved = library.resolve("", AiStudyContext(sources = listOf(ref)), emptyList())
                resolved.firstOrNull()?.text?.lineSequence()?.firstOrNull()?.replace(sectionHeading, "")?.trim()
            }
        }.orEmpty()
        val lessonStart = LocalDate.now().atStartOfDay(ZoneId.systemDefault())
            .plusMinutes(row.getInt("start").toLong()).toInstant().toEpochMilli()
        val recentTopic = subject?.let { item ->
            dao.recentAiSessions().firstOrNull {
                it.subjectId == item.id && it.updatedAt >= lessonStart
            }?.let { LessonStudySessionCodec.decodeAll(it.payload).singleOrNull()?.aiContext?.topic }
        }.orEmpty()
        val topic = recentTopic.ifBlank { indexedTitle }.ifBlank {
            homework.lineSequence().firstOrNull().orEmpty().replace(assignedPrefix, "")
                .replace(sectionHeading, "").trim().takeIf { it.any(Char::isLetter) }.orEmpty()
        }.let { WearScheduleWire.shortText(it, 64) }
        return Lesson(subject?.id, subject?.name ?: label, topic, numbers)
    }

    suspend fun prompts(frame: JSONObject): String {
        pageCapability = WearChatPhone.selection(app).id to (SystemClock.elapsedRealtime() + 120_000)
        val language = PreferencesStore(app).flow.first().language.takeUnless { it == "system" }
            ?: app.resources.configuration.locales[0].language
        val w = Words(language)
        val lesson = current(includeNext = true)
        val topic = lesson?.topic.orEmpty().ifBlank { lesson?.subject.orEmpty() }
        val suggestions = buildList {
            if (topic.isNotBlank()) {
                add(w.t("Key ideas: $topic", "Главное по теме: $topic", "Ideile principale: $topic"))
                add(w.t("What is distinctive about $topic?", "Тема «$topic». Какие ключевые особенности?", "Ce este specific temei $topic?"))
                add(w.t("Give an example about $topic", "Приведи пример по теме: $topic", "Dă un exemplu despre $topic"))
            }
            lesson?.homework?.firstOrNull()?.let {
                add(w.t("Explain homework § $it", "Разбери параграф § $it из ДЗ", "Explică paragraful § $it din temă"))
            }
        }.map { WearScheduleWire.shortText(it, 90) }.toMutableList()
        frame.put("status", "OK").put("subject", WearScheduleWire.shortText(lesson?.subject.orEmpty(), 40))
        while (true) {
            val encoded = frame.put("questions", JSONArray(suggestions)).toString()
            if (encoded.toByteArray().size <= WearScheduleWire.MAX_FRAME_BYTES) return encoded
            suggestions.removeAt(if (suggestions.lastOrNull()?.contains('§') == true && suggestions.size > 1) suggestions.lastIndex - 1
                else suggestions.lastIndex)
        }
    }

    suspend fun sources(question: String, base: AiStudyContext, lesson: Lesson?): Sources {
        val explicit = sections(question)
        val wantsHomework = homeworkRequest.containsMatchIn(question)
        val numbers = explicit.ifEmpty {
            if (wantsHomework) lesson?.homework.orEmpty() else emptyList()
        }
        val needsBook = explicit.isNotEmpty() || wantsHomework || bookRequest.containsMatchIn(question)
        val resolved = when {
            numbers.isNotEmpty() -> findSections(lesson?.subjectId, numbers,
                marked.find(question)?.groupValues?.get(1)?.contains(',') == true || wantsHomework)
            wantsHomework -> emptyList()
            needsBook || lesson?.topic?.isNotBlank() == true -> library.suggest(
                question, base, lesson?.subjectId, notes = false, books = true,
            ).mapNotNull { it.ref() }
            else -> emptyList()
        }
        val missing = (numbers.size > 1 && numbers.any { requested -> resolved.none { it.section == requested } }) ||
            (needsBook && resolved.isEmpty())
        return Sources(base.copy(paragraph = resolved.mapNotNull { it.section }.distinct().singleOrNull().orEmpty(),
            sources = resolved.take(3)), missing)
    }

    private suspend fun findSections(subjectId: Long?, numbers: List<String>, splitComma: Boolean = false): List<AiSourceRef> {
        val exact = library.findSections(null, subjectId, numbers)
        if (exact.isNotEmpty() || !splitComma || numbers.size != 1 || '.' !in numbers.single()) return exact
        // A comma can mean a decimal heading or a list. Look for the exact heading first.
        val parts = numbers.single().split('.')
        return library.findSections(null, subjectId, parts).takeIf { it.size == parts.distinct().size }.orEmpty()
    }

    companion object {
        private val number = Regex("""\d{1,3}(?:[.,]\d{1,3}){0,3}""")
        private val marked = Regex("""(?iu)(?:§+|параграф[а-яё]*\b|paragraphs?\b|sections?\b|paragraf(?:ul)?\b)\s*(\d{1,3}(?:[.,]\d{1,3}){0,3}(?:\s*[,;]\s*\d{1,3}(?:\.\d{1,3}){0,3})*)""")
        private val sectionHeading = Regex("""(?iu)^\s*(?:(?:§+|параграф\w*|paragraph|section|paragraf)\s*)?\d{1,3}(?:[.,]\d{1,3}){0,3}[. :–—-]*""")
        private val assignedPrefix = Regex("""(?iu)^\s*(?:прочитать|изучить|повторить|read|review|citește)\s+""")
        private val homeworkRequest = Regex("""(?iu)\b(?:дз|домашн\w*\s+задани\w*|homework|tem[ăa])\b""")
        private val bookRequest = Regex("""(?iu)(?:учебник|textbook|manual)""")

        internal fun sections(text: String): List<String> = marked.findAll(text).flatMap { match ->
            number.findAll(match.groupValues[1]).map { it.value.replace(',', '.') }
        }.distinct().take(3).toList()

        private data class Page(val selection: Long, val book: Long, val index: Int, val expires: Long, var encoded: String? = null)
        private val pages = LinkedHashMap<String, Page>()
        private val pageLock = Mutex()
        @Volatile private var pageCapability: Pair<Long, Long>? = null

        suspend fun offerPage(app: Context, selection: Long, sources: List<AiSourceRef>): Pair<String, Int>? {
            val capability = pageCapability ?: return null
            if (capability.first != selection || capability.second <= SystemClock.elapsedRealtime()) return null
            val dao = LessonDatabase.get(app).dao()
            val ref = sources.firstOrNull { ref ->
                ref.page != null && ref.objectId.toLongOrNull()?.let { id ->
                    dao.book(id)?.let { it.mimeType.equals("application/pdf", true) || it.title.endsWith(".pdf", true) }
                } == true
            } ?: return null
            return pageLock.withLock {
                val now = SystemClock.elapsedRealtime()
                pages.entries.removeAll { it.value.expires <= now }
                while (pages.size >= 4) pages.remove(pages.keys.first())
                val id = UUID.randomUUID().toString()
                val page = requireNotNull(ref.page)
                pages[id] = Page(selection, ref.objectId.toLong(), page.pdfIndex, now + 120_000)
                id to page.filePage
            }
        }

        suspend fun pageChunk(app: Context, payload: JSONObject, frame: JSONObject): String = pageLock.withLock {
            val selection = WearChatPhone.selection(app)
            val page = pages[payload.getString("token")]?.takeIf {
                selection.enabled && selection.id == it.selection && it.expires > SystemClock.elapsedRealtime()
            } ?: return@withLock frame.put("status", "UNAVAILABLE").toString()
            val data = page.encoded ?: run {
                val book = LessonDatabase.get(app).dao().book(page.book)
                    ?: return@withLock frame.put("status", "UNAVAILABLE").toString()
                val bitmap = MathImageMedia.load(app, Uri.parse(book.uri), page.index).bitmap
                try { WearStudyStore.encodePhoto(bitmap)?.also { page.encoded = it } }
                finally { bitmap.recycle() }
            } ?: return@withLock frame.put("status", "UNAVAILABLE").toString()
            if (!WearChatPhone.selection(app).equals(selection)) return@withLock frame.put("status", "SHARING_OFF").toString()
            val offset = payload.getInt("offset")
            if (offset >= data.length) return@withLock frame.put("status", "INVALID").toString()
            frame.put("status", "OK").put("offset", offset).put("total", data.length)
                .put("data", data.substring(offset, minOf(offset + 600, data.length))).toString()
        }
    }
}
