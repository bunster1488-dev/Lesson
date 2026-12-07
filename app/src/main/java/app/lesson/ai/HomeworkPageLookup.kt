package app.lesson.ai

import android.content.Context
import android.net.Uri
import app.lesson.data.BookEntity
import app.lesson.data.BookTextIndexStatus
import app.lesson.data.HomeworkEntity
import app.lesson.data.LessonDatabase
import app.lesson.data.LessonRepository
import app.lesson.library.LocalDocumentText
import app.lesson.system.WearLessonContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.Locale

internal fun BookEntity.isHomeworkPdf(): Boolean =
    mimeType.equals("application/pdf", ignoreCase = true) || title.endsWith(".pdf", ignoreCase = true)

internal data class HomeworkPage(
    val book: BookEntity,
    val source: AiSourceRef,
    val quote: String? = null,
    val pdfOrdinalFallback: Boolean = false,
)

internal data class HomeworkPageMatches(
    val hasIndexedPdf: Boolean,
    val exact: List<HomeworkPage> = emptyList(),
    val candidates: List<HomeworkPage> = emptyList(),
)

private val pageMention = Regex(
    """(?iu)(?<![\p{L}\d])(?:стр(?:аниц(?:[аыуе]|ах)?)?\.?|с\.|pages?|p\.|pag\.?|pagin(?:a|ă|ile))\s*[:№]?\s*(\d{1,5})(?!\d)"""
)

internal fun requestedPrintedPage(text: String): String? =
    pageMention.find(text)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }?.toString()

internal fun hasPrintedPage(text: String, number: String): Boolean {
    // An isolated header/footer number can establish the printed label, not the PDF ordinal.
    val lines = text.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
    return lines.size >= 2 && (lines.first() == number || lines.last() == number ||
        listOf(lines.first(), lines.last()).any { pageMention.matchEntire(it)?.groupValues?.get(1) == number })
}

internal fun selectHomeworkPage(answer: AiStructuredResult, candidates: List<HomeworkPage>): HomeworkPage? {
    val block = answer.blocks.singleOrNull()?.takeIf { it.kind == AiBlockKind.PARAGRAPH } ?: return null
    val quote = block.quote?.takeIf { it.length >= 5 && it.any(Char::isLetter) } ?: return null
    return candidates.singleOrNull { it.source.id == block.sourceId }?.copy(quote = quote)
}

private val candidateWord = Regex("""[\p{L}\p{M}\p{N}]+""")
private val exerciseMention = Regex("""(?iu)(?:№\s*|(?:упр(?:ажнение)?|exercițiul|exercise|problem)\.?\s+)(\d{1,4})(?!\d)""")
private val assignmentWords = setOf(
    "стр", "страница", "странице", "страницы", "учебник", "параграф", "упражнение", "упр", "задача", "задание",
    "прочитать", "решить", "выполнить", "изучить", "повторить", "нужно", "сделать", "номера", "номер",
    "page", "pages", "read", "solve", "exercise", "exercises", "section", "paragraph", "problem", "from", "the", "and",
    "pagina", "pagină", "pag", "exercițiul", "exerciții", "citește", "rezolvă", "paragraful", "din", "pentru",
)
internal fun homeworkPageTerms(text: String): List<String> =
    candidateWord.findAll(text.take(2000).lowercase(Locale.ROOT)).map { it.value }
        .filter { it !in assignmentWords && (it.length >= 3 || it.all(Char::isDigit)) }
        .distinct().take(7).toList()

internal class HomeworkPageLookup(context: Context, private val database: LessonDatabase) {
    private val app = context.applicationContext
    private val dao = database.dao()
    private val library = AiLibraryContext(app, database)
    private val repository = LessonRepository(database)

    suspend fun find(task: HomeworkEntity): HomeworkPageMatches = withContext(Dispatchers.IO) {
        val ready = dao.observeBookTextIndexes().first().filter { it.status == BookTextIndexStatus.READY }
            .mapTo(hashSetOf()) { it.bookId }
        val pdfs = dao.allBooks().filter { it.subjectId == task.subjectId && it.isHomeworkPdf() }
        val books = pdfs.filter { it.id in ready }
        val printed = requestedPrintedPage(task.text)
        if (printed != null) {
            val confirmed = books.flatMap { book ->
                dao.printedPageCandidates(book.id, printed).filter { hasPrintedPage(it.text, printed) }
                    .mapNotNull { page -> book.atPage(page.pageNumber, printed) }
            }
            val pages = confirmed.ifEmpty {
                val ordinal = printed.toInt()
                pdfs.mapNotNull { book ->
                    val pdfPageCount = try {
                        LocalDocumentText.openPdfRenderer(app, Uri.parse(book.uri)).use { it.pageCount }
                    } catch (_: java.io.IOException) { null }
                    catch (_: SecurityException) { null }
                    catch (_: IllegalArgumentException) { null }
                    if (pdfPageCount == null || ordinal > pdfPageCount) null
                    else book.atPage(ordinal)?.copy(pdfOrdinalFallback = true)
                }
            }
            return@withContext HomeworkPageMatches(books.isNotEmpty(), exact = pages)
        }
        if (books.isEmpty()) return@withContext HomeworkPageMatches(false)
        val sections = WearLessonContext.sections(task.text)
        val exact = books.mapNotNull { book -> library.homeworkPosition(book, task, sections)?.let { HomeworkPage(book, it.first) } }
        if (exact.isNotEmpty()) return@withContext HomeworkPageMatches(true, exact)

        val byId = books.associateBy { it.id }
        val scores = mutableMapOf<HomeworkPage, Int>()
        val terms = homeworkPageTerms(task.text).flatMap { word ->
            listOf(word) + if (word.length >= 7 && word.all(Char::isLetter)) listOf(word.dropLast(2)) else emptyList()
        }.distinct()
        val exerciseQueries = exerciseMention.findAll(task.text.take(2000)).map { it.groupValues[1] }
            .distinct().take(2).flatMap { number ->
                sequenceOf("№ $number", "№$number", "упражнение $number", "exercițiul $number", "exercise $number", "$number.")
            }.toList()
        val queries = (exerciseQueries + terms).distinct()
        for (term in queries) {
            val weight = if (term in exerciseQueries) 3 else 1
            for (match in repository.searchBookText(term, subjectId = task.subjectId, limit = 50)) {
                val candidate = byId[match.bookId]?.atPage(match.pageNumber) ?: continue
                scores[candidate] = (scores[candidate] ?: 0) + weight
            }
        }
        HomeworkPageMatches(true, candidates = scores.entries.sortedWith(
            compareByDescending<Map.Entry<HomeworkPage, Int>> { it.value }
                .thenBy { it.key.book.id }.thenBy { it.key.source.page?.pdfIndex }
        ).take(NotesRetriever.MAX_SOURCES).map { it.key })
    }

    suspend fun canOpen(task: HomeworkEntity, page: HomeworkPage): Boolean = withContext(Dispatchers.IO) {
        val current = dao.homeworkForContext(task.id) ?: return@withContext false
        val book = dao.book(page.book.id) ?: return@withContext false
        if (current.text != task.text || current.subjectId != task.subjectId || current.kind != "HOMEWORK" ||
            book.subjectId != current.subjectId || book.uri != page.book.uri || book.mimeType != page.book.mimeType || !book.isHomeworkPdf()
        ) return@withContext false
        val position = page.source.page ?: return@withContext false
        if (page.pdfOrdinalFallback) return@withContext requestedPrintedPage(current.text)?.toIntOrNull() == position.filePage
        if (dao.bookTextIndex(book.id)?.status != BookTextIndexStatus.READY) return@withContext false
        val text = dao.bookTextPage(book.id, position.filePage)?.text ?: return@withContext false
        val printed = position.printedLabel
        val section = page.source.section
        val quote = page.quote
        (printed == null || hasPrintedPage(text, printed)) &&
            (section == null || NotesRetriever.sectionHeading(section, text) != null) &&
            (quote == null || AiContextEngine.verifiesQuote(quote, StudySnippet(book.id, book.title, text)))
    }

    private fun BookEntity.atPage(number: Int, printed: String? = null): HomeworkPage? =
        number.takeIf { it in 1..100_001 }?.let {
            HomeworkPage(this, AiSourceRef(AiSourceKind.TEXTBOOK, id.toString(), title.take(160), AiPage(it - 1, printed)))
        }
}
