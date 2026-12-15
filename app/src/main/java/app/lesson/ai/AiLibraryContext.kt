package app.lesson.ai

import android.content.Context
import android.net.Uri
import androidx.sqlite.db.SimpleSQLiteQuery
import app.lesson.data.BookEntity
import app.lesson.data.BookTextIndexStatus
import app.lesson.data.BookTextPage
import app.lesson.data.LessonDatabase
import app.lesson.data.LessonRepository
import app.lesson.data.HomeworkEntity
import app.lesson.data.hasDeadline
import app.lesson.library.LocalDocumentText
import app.lesson.library.DocumentTextExtraction
import app.lesson.lesscards.LessCardsCardEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.LocalDate

private enum class BookTargetKind { PRINTED_PAGE, PDF_PAGE, SECTION }

private data class BookTarget(val kind: BookTargetKind, val number: String) {
    val pdfOrdinal get() = if (kind == BookTargetKind.SECTION) null else number.toIntOrNull()

    fun match(notes: List<StudyNote>, ocr: Boolean = false): StudySnippet? {
        if (kind == BookTargetKind.SECTION) return notes.firstNotNullOfOrNull { note ->
            val excerpt = NotesRetriever.sectionExcerpt(number, note) ?: return@firstNotNullOfOrNull null
            excerpt.copy(ocr = ocr, explicitRef = excerpt.ref()?.copy(section = number))
        }
        val printed = if (kind == BookTargetKind.PRINTED_PAGE) notes.firstOrNull { hasPrintedPage(it.text, number) } else null
        val note = printed ?: notes.firstOrNull { it.pageNumber == pdfOrdinal } ?: return null
        return StudySnippet(note.id, note.title, note.text.take(AiContextEngine.MAX_EXCERPT), note.bookId, note.pageNumber,
            printedPage = number.takeIf { printed != null }, ocr = ocr)
    }
}

private const val pageWord = """(?:стр(?:аниц(?:[ауыей]|ах|ами|ам)?)?\.?|с\.|pages?|p\.|pag\.?|pagin(?:a|ă|i|ile))"""
private const val sectionWord = """(?:§{1,2}|параграф[ауеомы]*|раздел[ауеомы]*|sections?|paragraphs?|paragraf(?:ul|ele|e)?)"""
private const val targetNumber = """[0-9]{1,6}(?:\.[0-9]{1,3}){0,3}(?![0-9]|\.[0-9])"""
private const val targetRange = """[ \t]*[-–—][ \t]*"""
private const val targetItem = """$targetNumber(?:$targetRange$targetNumber)?"""
private val bookTargetMention = Regex(
    """(?iu)(?<![\p{L}\d])(?:($sectionWord)|(pdf\s+$pageWord|$pageWord\s+pdf)|$pageWord)""" +
        """(?!\p{L})\s*[:№]?\s*($targetItem(?:(?:[ \t]*[,/&][ \t]*|[ \t]+(?:and|и|și|si)[ \t]+)$targetItem)*)""",
)
private val bookTargetItem = Regex("""($targetNumber)(?:$targetRange($targetNumber))?""")
private val bookSectionNumber = Regex("""[0-9]{1,3}(?:\.[0-9]{1,3}){0,3}""")

private fun requestedBookTargets(text: String): List<BookTarget> = sequence {
    for (mention in bookTargetMention.findAll(text.take(4000))) {
        val (section, pdfPage, items) = mention.destructured
        val kind = when {
            section.isNotEmpty() -> BookTargetKind.SECTION
            pdfPage.isNotEmpty() -> BookTargetKind.PDF_PAGE
            else -> BookTargetKind.PRINTED_PAGE
        }
        for (item in bookTargetItem.findAll(items)) {
            val (first, last) = item.destructured
            val start = first.toIntOrNull()
            val end = last.toIntOrNull()
            if (start != null && end != null && start in 1..end) {
                for (number in start..minOf(end, start + NotesRetriever.MAX_SOURCES - 1)) {
                    yield(BookTarget(kind, number.toString()))
                }
            } else {
                yield(BookTarget(kind, first))
                if (last.isNotEmpty()) yield(BookTarget(kind, last))
            }
        }
    }
}.mapNotNull { target ->
    if (target.kind == BookTargetKind.SECTION) target.takeIf { bookSectionNumber.matches(it.number) }
    else target.pdfOrdinal?.takeIf { it in 1..100_001 }?.let { target.copy(number = it.toString()) }
}.distinct().take(NotesRetriever.MAX_SOURCES).toList()

private val scanSearchWords = setOf("explain", "find", "найди", "объясни", "покажи", "caută", "explică")

internal fun hasExplicitWholeBookTargets(question: String): Boolean = requestedBookTargets(question).isNotEmpty()

/** Reader handoff, not a chat attachment. The local URI never goes into the prompt or source ID. */
internal class ReaderPdfPage private constructor(
    val source: AiSourceRef,
    private val uri: String,
) : java.io.Serializable {
    fun context(topic: String) = AiStudyContext(
        topic = topic.take(240), sources = listOf(source), searchLibrary = false,
    )

    suspend fun requireCurrent(database: LessonDatabase) {
        // An import can reuse the numeric book ID for a different local document.
        val book = database.dao().book(source.objectId.toLong())
        require(book != null && book.uri == uri && book.isHomeworkPdf()) { "CONTEXT_SOURCE_UNAVAILABLE" }
    }

    /** Proves only that this seekable PDF page opens now, not that the bytes are unchanged. */
    suspend fun requireAvailable(app: Context, database: LessonDatabase) {
        requireCurrent(database)
        val pdfIndex = requireNotNull(source.page).pdfIndex
        val available = withContext(Dispatchers.IO) {
            currentCoroutineContext().ensureActive()
            try {
                LocalDocumentText.openPdfRenderer(app, Uri.parse(uri)).use { pdf ->
                    if (pdfIndex !in 0 until pdf.pageCount) return@use false
                    pdf.openPage(pdfIndex).use { true }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
        }
        require(available) { "CONTEXT_SOURCE_UNAVAILABLE" }
    }

    fun requireEvidence(sources: List<StudySnippet>, images: Set<Pair<Long, Int>> = emptySet()) {
        val page = requireNotNull(source.page)
        val bookId = source.objectId.toLong()
        require(sources.any {
            it.sourceId == source.id && it.bookId == bookId && it.pageNumber == page.filePage &&
                (it.text.isNotBlank() || (bookId to page.pdfIndex) in images)
        }) { "CONTEXT_SOURCE_UNAVAILABLE" }
    }

    companion object {
        fun from(book: BookEntity, filePage: Int, section: String? = null): ReaderPdfPage? {
            if (book.id <= 0 || !book.isHomeworkPdf() || filePage !in 1..100_001) return null
            val source = AiSourceRef(AiSourceKind.TEXTBOOK, book.id.toString(), book.title.trim().take(160),
                AiPage(filePage - 1), section)
            return ReaderPdfPage(source, book.uri)
        }
    }
}

/** Resolves references against the current local library. Deleted sources are never sent. */
internal class AiLibraryContext(private val app: Context, private val database: LessonDatabase) {
    private val repository = LessonRepository(database)

    suspend fun upcomingExams(subjectId: Long?): List<StudySnippet> {
        val today = LocalDate.now().toEpochDay()
        return database.dao().upcomingExamsForContext(today, today + 7, subjectId).map(::assignmentSnippet)
    }

    suspend fun suggestPractice(topic: String, subjectId: Long?): List<StudySnippet> {
        val term = topic.trim().take(100)
        if (term.length < 3) return emptyList()
        return database.dao().findAssignmentsForContext(term, subjectId).map(::assignmentSnippet) +
            database.lessCardsDao().findCardsForContext(term).map(::cardSnippet)
    }

    suspend fun findSections(bookId: Long?, subjectId: Long?, sections: List<String>): List<AiSourceRef> =
        withContext(Dispatchers.IO) {
            sections.distinct().take(AiContextEngine.MAX_PACK_SOURCES).mapNotNull { number ->
                if (NotesRetriever.requestedSection("§ $number") != number) return@mapNotNull null
                repository.searchBookText(number, bookId, subjectId.takeIf { bookId == null }, 50).firstOrNull { page ->
                    NotesRetriever.sectionExcerpt(number, StudyNote(page.bookId, page.title, LocalDocumentText.repairPdfText(page.text), page.bookId, page.pageNumber)) != null
                }?.let { page ->
                    AiSourceRef(AiSourceKind.TEXTBOOK, page.bookId.toString(), page.title.ifBlank { "PDF" }.take(160),
                        AiPage(page.pageNumber - 1), number)
                }
            }
        }

    suspend fun homeworkPosition(
        book: BookEntity, homework: HomeworkEntity, sections: List<String>,
    ): Pair<AiSourceRef, String>? = withContext(Dispatchers.IO) {
        if (book.subjectId != homework.subjectId ||
            database.dao().bookTextIndex(book.id)?.status != BookTextIndexStatus.READY
        ) return@withContext null

        val refs = findSections(book.id, homework.subjectId, sections).ifEmpty {
            // A decimal reference may instead be a comma-separated pair. Confirm both headings.
            val decimal = sections.singleOrNull()
            if (decimal == null || !homework.text.contains(decimal.replace('.', ','))) emptyList()
            else {
                val parts = decimal.split('.')
                findSections(book.id, homework.subjectId, parts).takeIf { parts.size > 1 && it.size == parts.size }.orEmpty()
            }
        }
        refs.firstOrNull()?.let { ref ->
            val snippet = resolve("", AiStudyContext(sources = listOf(ref)), emptyList()).firstOrNull()
            val title = sectionTitle(snippet?.text?.lineSequence()?.firstOrNull().orEmpty())
            return@withContext ref to ("§ " + ref.section + title.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty())
        }
        if (sections.isNotEmpty()) return@withContext null
        val topic = namedHomeworkTopic(homework.text) ?: return@withContext null
        val matches = repository.searchBookText(topic, book.id, limit = 50).filter { page ->
            page.text.lineSequence().any { line ->
                val trimmed = line.trim()
                "[?]" !in trimmed && (trimmed.equals(topic, ignoreCase = true) ||
                    sectionTitle(trimmed).equals(topic, ignoreCase = true))
            }
        }
        val page = matches.singleOrNull() ?: return@withContext null
        AiSourceRef(AiSourceKind.TEXTBOOK, book.id.toString(), book.title.take(160), AiPage(page.pageNumber - 1)) to topic
    }

    suspend fun existingTargets(targets: Set<AiProposalTarget>): Set<AiProposalTarget> = targets
        .asSequence().filter { it.targetId > 0 }.take(12).toList().filter { target ->
            when (target.action) {
                AiProposalAction.RESCHEDULE_LESSON -> database.dao().hasLesson(target.targetId)
                AiProposalAction.CHANGE_ASSIGNMENT_DEADLINE -> database.dao().homeworkForContext(target.targetId) != null
                AiProposalAction.RENAME_DECK -> database.lessCardsDao().hasDeck(target.targetId)
            }
        }.toSet()

    suspend fun suggest(question: String, context: AiStudyContext, subjectId: Long?, notes: Boolean, books: Boolean): List<StudySnippet> =
        withContext(Dispatchers.IO) {
            val query = listOf(context.topic, question).filter(String::isNotBlank).joinToString(" ")
            val section = section(context, question)
            if (books && section != null) {
                return@withContext repository.searchBookText(section, subjectId = subjectId, limit = 50).mapNotNull { page ->
                    currentCoroutineContext().ensureActive()
                    NotesRetriever.sectionExcerpt(section, StudyNote(page.bookId, page.title, LocalDocumentText.repairPdfText(page.text), page.bookId, page.pageNumber))
                }.take(NotesRetriever.MAX_SOURCES)
            }
            if (query.isBlank()) return@withContext emptyList()
            val candidates = if (notes) readNotes() else mutableListOf()
            if (books) database.dao().indexedBookTextPages(NotesRetriever.MAX_NOTES, NotesRetriever.MAX_NOTE_CHARS, subjectId).forEach {
                candidates += StudyNote(it.bookId, it.title, LocalDocumentText.repairPdfText(it.text), it.bookId, it.pageNumber)
            }
            NotesRetriever.select(query, candidates).distinctBy { it.sourceId }
        }

    suspend fun readChatTextbooks(
        context: AiStudyContext, question: String, topic: String, subjectId: Long?, includeImageOnlyPages: Boolean,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): List<StudySnippet> {
        val bookId = context.textbook?.id
        val selectedSource = context.sources.firstOrNull {
            it.kind == AiSourceKind.TEXTBOOK && it.objectId == bookId?.toString() && it.page != null
        }
        val targets = requestedBookTargets(question).ifEmpty { requestedBookTargets(topic) }
        if (bookId != null && includeImageOnlyPages) {
            val book = database.dao().book(bookId)
            val pages = when {
                targets.isNotEmpty() && targets.all { it.kind == BookTargetKind.PDF_PAGE } ->
                    targets.mapNotNull { it.pdfOrdinal }
                targets.isEmpty() && requestsTextbookHomework(question) -> listOfNotNull(selectedSource?.page?.filePage)
                else -> emptyList()
            }
            if (pages.isNotEmpty() && book != null && book.isHomeworkPdf() && isMathTextbook(context.subject, book.title)) {
                withContext(Dispatchers.IO) {
                    try {
                        LocalDocumentText.openPdfRenderer(app, Uri.parse(book.uri)).use { document ->
                            pages.filter { it in 1..document.pageCount }.map { page ->
                                StudySnippet(book.id, book.title, "", book.id, page)
                            }
                        }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        emptyList()
                    }
                }.takeIf { it.isNotEmpty() }?.let { return it }
            }
        }
        val matches = bookId?.let {
            searchWholeBook(it, question, topic, selectedSource?.page?.pdfIndex, includeImageOnlyPages,
                fullScan = context.textbook?.fullScan == true || requestsWholeStudyBook(question), onProgress = onProgress)
        }.orEmpty()
        val exercise = textbookExerciseNumber(question, topic)
        val evidence = when {
            bookId != null && (exercise != null || targets.isNotEmpty()) -> matches
            exercise != null -> emptyList()
            else -> matches + searchStudyLibrary(question, topic, subjectId, searchedBookId = bookId)
        }
        return evidence.distinctBy(StudySnippet::sourceId).take(NotesRetriever.MAX_SOURCES)
            .map { it.forTextbookChat(context.subject) }
    }

    suspend fun searchStudyLibrary(
        question: String, assignment: String, subjectId: Long?, searchedBookId: Long? = null,
    ): List<StudySnippet> =
        withContext(Dispatchers.IO) {
            val terms = (homeworkPageTerms(question) + homeworkPageTerms(assignment))
                .filterNot { it in setOf("учебнику", "найди", "поищи", "посмотри", "textbooks", "search", "look", "manualul") }
                .distinct().take(8)
            val query = "$question\n$assignment"
            suspend fun candidates(scope: Long?) =
                terms.flatMap { repository.searchBookText(it, subjectId = scope, limit = 40) }

            val focused = if (subjectId == null) emptyList() else candidates(subjectId)
            val pages = (focused + candidates(null)).distinctBy { it.bookId to it.pageNumber }
            val notes = pages.mapIndexed { index, page ->
                StudyNote(index.toLong(), page.title, LocalDocumentText.repairPdfText(page.text), page.bookId, page.pageNumber)
            }
            val section = NotesRetriever.requestedSection(question) ?: NotesRetriever.requestedSection(assignment)
            val headings = section?.let { value -> notes.mapNotNull { NotesRetriever.sectionExcerpt(value, it) } }.orEmpty()
            val indexed = headings.ifEmpty { NotesRetriever.select(query, notes, wholeBook = true) }
            if (indexed.isNotEmpty()) return@withContext indexed.take(NotesRetriever.MAX_SOURCES)

            // Add the relevant books without a usable index on demand, using their saved read grants.
            val dao = database.dao()
            val unindexedBooks = dao.allBooks().filter { book ->
                book.id != searchedBookId && book.isHomeworkPdf() &&
                    (subjectId == null || book.subjectId == null || book.subjectId == subjectId)
            }.sortedBy { it.subjectId != subjectId }
            val recovered = mutableListOf<StudySnippet>()
            var attempted = 0
            for (book in unindexedBooks) {
                if (attempted >= 2 || recovered.size >= NotesRetriever.MAX_SOURCES) break
                currentCoroutineContext().ensureActive()
                val index = dao.bookTextIndex(book.id)
                if (index?.status == BookTextIndexStatus.READY && !index.truncated &&
                    index.sourceUri == book.uri && index.sourceMimeType == book.mimeType) continue
                attempted++
                recovered += searchWholeBook(book.id, question, assignment)
            }
            recovered.distinctBy { it.sourceId }.take(NotesRetriever.MAX_SOURCES)
        }

    suspend fun searchWholeBook(
        bookId: Long, question: String, assignment: String, selectedPage: Int? = null,
        includeImageOnlyPages: Boolean = false, fullScan: Boolean = false,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): List<StudySnippet> = withContext(Dispatchers.IO) {
        val dao = database.dao()
        val book = dao.book(bookId) ?: return@withContext emptyList()
        val uri = Uri.parse(book.uri)
        val index = dao.bookTextIndex(book.id)
        if (index?.status != BookTextIndexStatus.READY || index.truncated ||
            index.sourceUri != book.uri || index.sourceMimeType != book.mimeType) {
            val extraction = LocalDocumentText.extract(app, uri, book.mimeType, book.title, wholeBook = true)
            if (extraction is DocumentTextExtraction.Success) {
                val pages = extraction.pages.map {
                    BookTextPage(it.pageIndex + 1, it.text.take(BookTextPage.MAX_PAGE_CHARACTERS))
                }
                val truncated = extraction.truncated || extraction.pages.any { it.text.length > BookTextPage.MAX_PAGE_CHARACTERS }
                if (pages.isNotEmpty()) repository.replaceBookTextIndex(book, BookTextIndexStatus.READY, pages, truncated)
            }
        }
        val requested = requestedBookTargets(question)
        val targets = requested.ifEmpty { requestedBookTargets(assignment) }
        val indexed = dao.allIndexedPagesForBook(book.id).map {
            StudyNote(book.id, book.title, LocalDocumentText.repairPdfText(it.text), book.id, it.pageNumber)
        }
        val exercise = textbookExerciseNumber(question, assignment).takeIf { targets.isEmpty() }
        val numberedExercise = exercise?.let {
            Regex("""(?<![\p{L}\d.,])${Regex.escape(it)}\.(?!\d)\s*\p{Lu}""")
        }
        val namedExercise = exercise?.let {
            Regex("""(?iu)(?:№\s*|(?:exercises?|problem|упр(?:ажнение)?|задача|exercițiul)\.?\s+)${Regex.escape(it)}(?!\d)""")
        }
        fun exerciseOffset(text: String): Int? =
            numberedExercise?.find(text)?.range?.first ?: namedExercise?.find(text)?.range?.first
        fun findExercise(notes: List<StudyNote>, ocr: Boolean = false): List<StudySnippet> {
            val matches = notes.mapNotNull { note -> exerciseOffset(note.text)?.let { offset -> note to offset } }
            val (page, offset) = matches.firstOrNull { it.first.pageNumber == selectedPage?.plus(1) }
                ?: matches.singleOrNull() ?: return emptyList()
            return listOf(StudySnippet(page.id, page.title, page.text.drop(offset).take(AiContextEngine.MAX_EXCERPT),
                page.bookId, page.pageNumber, ocr = ocr))
        }
        if (exercise != null) findExercise(indexed).takeIf { it.isNotEmpty() }?.let { return@withContext it }
        fun rank(notes: List<StudyNote>) = NotesRetriever.select("$question\n$assignment", notes, wholeBook = true)
        val indexedMatches = targets.associateWith { target ->
            currentCoroutineContext().ensureActive()
            target.match(indexed)
        }
        val missing = targets.filter { indexedMatches[it] == null }
        val indexedRanked = if (targets.isEmpty() && exercise == null) rank(indexed) else emptyList()
        if (indexedRanked.isNotEmpty()) return@withContext indexedRanked
        if (targets.isNotEmpty() && missing.isEmpty()) {
            return@withContext indexedMatches.values.filterNotNull().distinctBy(StudySnippet::sourceId)
        }

        val pdf = book.isHomeworkPdf()
        val anchors = missing.mapNotNull { it.pdfOrdinal?.minus(1) } + listOfNotNull(selectedPage)
        val preferred = anchors + anchors.flatMap { page -> listOf(page - 1, page + 1) }
        val terms = if (fullScan) homeworkPageTerms(question).filter { it.length >= 4 && it !in scanSearchWords } else emptyList()
        val remaining = missing.toMutableSet()
        val scanned = if (pdf) LocalDocumentText.ocrPdfPages(app, uri, preferred,
            maxPages = if (fullScan) LessonRepository.MAX_INDEXED_PAGES else 8,
            stopWhen = { page ->
                when {
                    exercise != null -> exerciseOffset(page.text) != null
                    missing.isNotEmpty() -> {
                        remaining.removeAll { target ->
                            when (target.kind) {
                                BookTargetKind.PRINTED_PAGE -> hasPrintedPage(page.text, target.number)
                                BookTargetKind.PDF_PAGE -> target.pdfOrdinal == page.pageIndex + 1
                                BookTargetKind.SECTION -> NotesRetriever.sectionHeading(target.number, page.text) != null
                            }
                        }
                        remaining.isEmpty()
                    }
                    else -> terms.size >= 2 && terms.all { page.text.contains(it, ignoreCase = true) }
                }
            }, onProgress = onProgress).map {
                StudyNote(book.id, book.title, it.text, book.id, it.pageIndex + 1)
            } else emptyList()
        if (exercise != null) return@withContext findExercise(scanned, ocr = true)
        // An image-only source needs a verified PDF position and a caller that can render the page.
        val pdfPageCount by lazy {
            try {
                LocalDocumentText.openPdfRenderer(app, uri).use { it.pageCount }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                0
            }
        }
        val exact = targets.mapNotNull { target ->
            val ocrMatch = target.match(scanned, ocr = true)
            ocrMatch?.takeIf { it.printedPage != null } ?: indexedMatches[target] ?: ocrMatch ?:
                target.pdfOrdinal?.takeIf { includeImageOnlyPages && requested.isNotEmpty() && pdf && it <= pdfPageCount }?.let {
                    StudySnippet(book.id, book.title, "", book.id, it)
                }
        }.distinctBy(StudySnippet::sourceId)
        if (requested.isNotEmpty() || exact.isNotEmpty()) exact
        else rank(indexed).ifEmpty { rank(scanned).map { it.copy(ocr = true) } }
    }

    suspend fun resolve(
        question: String, context: AiStudyContext, supplied: List<AiSourceMaterial>, limit: Int = AiContextEngine.MAX_SELECTED,
        indexedOnly: Boolean = false,
        illustratedPages: Set<Pair<Long, Int>> = emptySet(),
    ): List<StudySnippet> = withContext(Dispatchers.IO) {
        val section = if (indexedOnly) null else section(context, question)
        val selected = context.sources.distinctBy { it.id }.take(limit)
        val provided = AiContextEngine.selected(context, supplied, limit).associateBy { it.ref.id }
        selected.mapNotNull { ref ->
            currentCoroutineContext().ensureActive()
            val id = ref.objectId.toLongOrNull()
            when (ref.kind) {
                AiSourceKind.TEXTBOOK -> {
                    val book = id?.let { database.dao().book(it) } ?: return@mapNotNull null
                    val page = ref.page ?: return@mapNotNull null
                    if (indexedOnly && database.dao().bookTextIndex(book.id)?.status != BookTextIndexStatus.READY) return@mapNotNull null
                    val indexed = repository.bookTextPage(book.id, page.filePage)?.text?.let {
                        if (book.isHomeworkPdf()) LocalDocumentText.repairPdfText(it) else it
                    }
                    if (indexedOnly && indexed.isNullOrBlank()) return@mapNotNull null
                    val fromFile = if (indexed.isNullOrBlank() && (book.mimeType == "text/plain" || book.title.endsWith(".txt", true))) {
                        (LocalDocumentText.extract(app, Uri.parse(book.uri), book.mimeType, book.title) as? app.lesson.library.DocumentTextExtraction.Success)
                            ?.pages?.firstOrNull { it.pageIndex == page.pdfIndex }?.text
                    } else null
                    val hasPageImage = (book.id to page.pdfIndex) in illustratedPages
                    val pdfText = if (indexed.isNullOrBlank() && fromFile.isNullOrBlank() && book.isHomeworkPdf())
                        LocalDocumentText.readPdfPage(app, Uri.parse(book.uri), page.pdfIndex, allowOcr = !hasPageImage) else null
                    val extracted = indexed?.takeIf(String::isNotBlank) ?: fromFile?.takeIf(String::isNotBlank) ?: pdfText?.text
                    val snippet = extracted?.let {
                        val note = StudyNote(book.id, book.title, it, book.id, page.filePage)
                        excerpt(question, context, note, ref.section ?: section.takeIf { limit == AiContextEngine.MAX_SELECTED })
                    }
                    if (snippet != null) snippet.copy(printedPage = page.printedLabel, ocr = pdfText?.ocr == true, explicitRef = ref)
                    else if (hasPageImage) StudySnippet(book.id, book.title, "", book.id, page.filePage,
                        printedPage = page.printedLabel, explicitRef = ref)
                    else null
                }
                AiSourceKind.NOTE -> {
                    val note = id?.let { readNotes(it).singleOrNull() } ?: return@mapNotNull null
                    excerpt(question, context, note, null)
                }
                AiSourceKind.ASSIGNMENT, AiSourceKind.EXAM -> {
                    val task = id?.let { database.dao().homeworkForContext(it) } ?: return@mapNotNull null
                    assignmentSnippet(task).takeIf { it.sourceId == ref.id }
                }
                AiSourceKind.LESS_CARD -> {
                    val card = id?.let { database.lessCardsDao().cardForContext(it) } ?: return@mapNotNull null
                    cardSnippet(card)
                }
                else -> provided[ref.id]?.let {
                    StudySnippet(0L, it.ref.title, it.excerpt, ocr = it.ocr, explicitRef = ref)
                }
            }
        }
    }

    private fun assignmentSnippet(task: HomeworkEntity): StudySnippet {
        val kind = if (task.kind == "EXAM") AiSourceKind.EXAM else AiSourceKind.ASSIGNMENT
        val source = AiSourceRef(kind, task.id.toString(), task.text.take(120))
        val due = if (task.hasDeadline) "Due ${LocalDate.ofEpochDay(task.dueEpochDay)}\n" else ""
        return StudySnippet(0, source.title, due + task.text.take(AiContextEngine.MAX_EXCERPT - due.length),
            explicitSourceId = source.id, explicitRef = source)
    }

    private fun cardSnippet(card: LessCardsCardEntity): StudySnippet {
        val ref = AiSourceRef(AiSourceKind.LESS_CARD, card.id.toString(), card.front.take(120))
        return StudySnippet(0, ref.title, "${card.front.take(200)}\n${card.back.take(219)}", explicitRef = ref)
    }

    private fun section(context: AiStudyContext, question: String): String? =
        NotesRetriever.requestedSection(question) ?: NotesRetriever.requestedSection("§ ${context.paragraph}")

    private fun excerpt(question: String, context: AiStudyContext, note: StudyNote, section: String?): StudySnippet? {
        if (section != null) return NotesRetriever.sectionExcerpt(section, note)
        return NotesRetriever.select("$question ${context.topic}", listOf(note)).singleOrNull()
            ?: note.text.take(AiContextEngine.MAX_EXCERPT).takeIf(String::isNotBlank)?.let {
                StudySnippet(note.id, note.title.take(120), it, note.bookId, note.pageNumber)
            }
    }

    private fun readNotes(id: Long? = null): MutableList<StudyNote> {
        val filter = if (id == null) "" else "WHERE id = ? "
        val query = SimpleSQLiteQuery(
            "SELECT id, title, substr(text, 1, ${NotesRetriever.MAX_NOTE_CHARS}) FROM notes " +
                filter + "ORDER BY updatedAt DESC, id DESC LIMIT ${NotesRetriever.MAX_NOTES}",
            if (id == null) emptyArray<Any>() else arrayOf<Any>(id),
        )
        return database.query(query).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(StudyNote(cursor.getLong(0), cursor.getString(1), cursor.getString(2)))
            }.toMutableList()
        }
    }
}
