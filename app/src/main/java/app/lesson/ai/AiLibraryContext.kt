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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Resolves references against the current local library. Deleted sources are never sent. */
internal class AiLibraryContext(private val app: Context, private val database: LessonDatabase) {
    private val repository = LessonRepository(database)
    private val requestedExercise = Regex("""(?iu)(?:№\s*|(?:exercises?|problem|упр(?:ажнение)?|задача|exercițiul)\.?\s+)(\d{1,4})(?!\d)""")
    private val scanSearchWords = setOf("explain", "find", "найди", "объясни", "покажи", "caută", "explică")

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
                    NotesRetriever.sectionExcerpt(number, StudyNote(page.bookId, page.title, page.text, page.bookId, page.pageNumber)) != null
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
                    NotesRetriever.sectionExcerpt(section, StudyNote(page.bookId, page.title, page.text, page.bookId, page.pageNumber))
                }.take(NotesRetriever.MAX_SOURCES)
            }
            if (query.isBlank()) return@withContext emptyList()
            val candidates = if (notes) readNotes() else mutableListOf()
            if (books) database.dao().indexedBookTextPages(NotesRetriever.MAX_NOTES, NotesRetriever.MAX_NOTE_CHARS, subjectId).forEach {
                candidates += StudyNote(it.bookId, it.title, it.text, it.bookId, it.pageNumber)
            }
            NotesRetriever.select(query, candidates).distinctBy { it.sourceId }
        }

    suspend fun searchStudyLibrary(question: String, assignment: String, subjectId: Long?): List<StudySnippet> =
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
                StudyNote(index.toLong(), page.title, page.text, page.bookId, page.pageNumber)
            }
            val section = NotesRetriever.requestedSection(question) ?: NotesRetriever.requestedSection(assignment)
            val headings = section?.let { value -> notes.mapNotNull { NotesRetriever.sectionExcerpt(value, it) } }.orEmpty()
            headings.ifEmpty { NotesRetriever.select(query, notes, wholeBook = true) }.take(NotesRetriever.MAX_SOURCES)
        }

    suspend fun searchWholeBook(
        bookId: Long, question: String, assignment: String, selectedPage: Int? = null,
        fullScan: Boolean = false,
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
        val printed = requestedPrintedPage(question) ?: requestedPrintedPage(assignment)
        val section = NotesRetriever.requestedSection(question) ?: NotesRetriever.requestedSection(assignment)
        val exercise = requestedExercise.find(question)?.groupValues?.get(1)
            ?: requestedExercise.find(assignment)?.groupValues?.get(1)
        fun hasExercise(text: String, number: String) = requestedExercise.findAll(text).any { it.groupValues[1] == number }
        val indexed = dao.allIndexedPagesForBook(book.id).map {
            StudyNote(book.id, book.title, it.text, book.id, it.pageNumber)
        }
        fun matches(notes: List<StudyNote>): List<StudySnippet> {
            val exactPages = printed?.let { number ->
                val candidates = notes.filter { hasPrintedPage(it.text, number) }
                    .ifEmpty { notes.filter { it.pageNumber == number.toIntOrNull() } }
                candidates.map { note ->
                    StudySnippet(book.id, book.title, note.text.take(AiContextEngine.MAX_EXCERPT), book.id, note.pageNumber,
                        printedPage = number.takeIf { hasPrintedPage(note.text, it) })
                }
            }.orEmpty()
            val exactSection = section?.let { number -> notes.mapNotNull { NotesRetriever.sectionExcerpt(number, it) } }.orEmpty()
            val exactExercise = exercise?.let { number -> notes.filter { hasExercise(it.text, number) } }.orEmpty()
            return exactPages.ifEmpty { exactSection }.ifEmpty {
                NotesRetriever.select("$question\n$assignment", exactExercise.ifEmpty { notes }, wholeBook = true)
            }.distinctBy { it.pageNumber }.take(NotesRetriever.MAX_SOURCES)
        }
        val available = matches(indexed)
        if (available.isNotEmpty() || !book.isHomeworkPdf()) return@withContext available
        val anchors = listOfNotNull(printed?.toIntOrNull()?.minus(1), selectedPage)
        val preferred = anchors + anchors.flatMap { page -> listOf(page - 1, page + 1) }
        val terms = homeworkPageTerms(question).filter { it.length >= 4 && it !in scanSearchWords }
        val scanned = LocalDocumentText.ocrPdfPages(app, uri, preferred,
            maxPages = if (fullScan) LessonRepository.MAX_INDEXED_PAGES else 8,
            stopWhen = { page ->
                when {
                    printed != null -> hasPrintedPage(page.text, printed)
                    section != null -> NotesRetriever.sectionHeading(section, page.text) != null
                    exercise != null -> hasExercise(page.text, exercise)
                    terms.size >= 2 -> terms.all { page.text.contains(it, ignoreCase = true) }
                    else -> false
                }
            }, onProgress = onProgress).map {
            StudyNote(book.id, book.title, it.text, book.id, it.pageIndex + 1)
        }
        matches(scanned).map { it.copy(ocr = true) }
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
                    val indexed = repository.bookTextPage(book.id, page.filePage)?.text
                    if (indexedOnly && indexed.isNullOrBlank()) return@mapNotNull null
                    val fromFile = if (indexed.isNullOrBlank() && (book.mimeType == "text/plain" || book.title.endsWith(".txt", true))) {
                        (LocalDocumentText.extract(app, Uri.parse(book.uri), book.mimeType, book.title) as? app.lesson.library.DocumentTextExtraction.Success)
                            ?.pages?.firstOrNull { it.pageIndex == page.pdfIndex }?.text
                    } else null
                    val hasPageImage = (book.id to page.pdfIndex) in illustratedPages
                    val scanned = if (!hasPageImage && indexed.isNullOrBlank() && fromFile.isNullOrBlank() &&
                        (book.mimeType.equals("application/pdf", true) || book.title.endsWith(".pdf", true)))
                        LocalDocumentText.ocrPdfPage(app, Uri.parse(book.uri), page.pdfIndex) else null
                    val extracted = indexed ?: fromFile ?: scanned
                    val snippet = extracted?.let {
                        val note = StudyNote(book.id, book.title, it, book.id, page.filePage)
                        excerpt(question, context, note, ref.section ?: section.takeIf { limit == AiContextEngine.MAX_SELECTED })
                    }
                    if (snippet != null) snippet.copy(printedPage = page.printedLabel, ocr = scanned != null, explicitRef = ref)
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
