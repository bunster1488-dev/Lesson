package app.lesson.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lesson.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable internal fun LibraryScreen(
    notes: List<NoteEntity>, books: List<BookEntity>, subjects: List<SubjectEntity>,
    query: String, onQuery: (String) -> Unit,
    indexes: List<BookTextIndexEntity>, indexingIds: Set<Long>,
    onAdd: () -> Unit, onImport: (Long?) -> Unit, onEdit: (NoteEntity) -> Unit,
    onDelete: (Any) -> Unit, onOpen: (BookEntity, Int) -> Unit,
    onIndex: (BookEntity) -> Unit, onAssign: (BookEntity, Long?) -> Unit,
    search: suspend (String, Long?) -> List<BookTextMatch>, onAi: () -> Unit, onGradeForecast: (() -> Unit)? = null,
    onBookStudyPack: ((BookEntity) -> Unit)? = null,
    onNoteAssignment: ((EditRequest) -> Unit)? = null,
) {
    val w = LocalWords.current
    val exportPdf = rememberNotePdfExport()
    var filter by rememberSaveable { mutableStateOf<Long?>(null) }
    val selected = filter?.takeIf { id -> subjects.any { it.id == id } }
    val visibleBooks = books.filter { selected == null || it.subjectId == selected }
    val visibleNotes = remember(notes, query) {
        if (query.isEmpty()) notes else notes.filter { (it.title + it.text).contains(query, ignoreCase = true) }
    }
    var choice by rememberSaveable { mutableStateOf<String?>(null) }
    var choiceBook by rememberSaveable { mutableStateOf<Long?>(null) }
    var matches by remember { mutableStateOf(emptyList<BookTextMatch>()) }
    var searchFailed by remember { mutableStateOf(false) }
    val indexById = remember(indexes) { indexes.associateBy { it.bookId } }
    val bookById = remember(books) { books.associateBy { it.id } }
    val subjectById = remember(subjects) { subjects.associateBy { it.id } }
    val onImportBook = {
        if (subjects.isEmpty() || selected != null) onImport(selected) else choice = "import"
    }
    val importLabel = w.t("Import", "Импорт", "Importă")
    val textbooksTitle = w.t("My textbooks", "Мои учебники", "Manualele mele")
    LaunchedEffect(query, selected, indexes) {
        matches = emptyList()
        searchFailed = false
        if (query.trim().length < 2) return@LaunchedEffect
        kotlinx.coroutines.delay(220)
        try { matches = search(query.trim(), selected) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { searchFailed = true }
    }
    if (choice != null) {
        fun choose(id: Long?) {
            when (choice) {
                "filter" -> filter = id
                "import" -> onImport(id)
                "assign" -> choiceBook?.let(bookById::get)?.let { onAssign(it, id) }
            }
            choice = null
        }
        LessonDialog(
            scrollBody = false,
            onDismissRequest = { choice = null },
            title = { Text(w.subject) },
            text = {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp).testTag("library-subject-picker")) {
                    item { LessonTextButton(modifier = Modifier.fillMaxWidth(), onClick = { choose(null) }) {
                        Text(if (choice == "filter") w.t("All subjects", "Все предметы", "Toate disciplinele")
                            else w.t("Without subject", "Без предмета", "Fără disciplină"))
                    } }
                    items(subjects, key = { it.id }) { subject ->
                        LessonTextButton(modifier = Modifier.fillMaxWidth(), onClick = { choose(subject.id) }) { Text(subject.name) }
                    }
                }
            },
            confirmButton = { LessonTextButton(onClick = { choice = null }) { Text(w.cancel) } }
        )
    }
    val colors = MaterialTheme.colorScheme
    val dockClearance = lessonDockClearance() + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = maxOf(96.dp, dockClearance)),
    ) {
        item {
            LessonTextField(query, onQuery, Modifier.fillMaxWidth().padding(top = 4.dp), singleLine = true,
                label = { Text(w.search) }, leadingIcon = { Icon(Icons.Outlined.Search, null) }, shape = lessonTabShape(20.dp))
            Spacer(Modifier.height(12.dp))
            if (books.isEmpty() && query.isBlank()) {
                Surface(
                    shape = lessonTabShape(25.dp),
                    color = colors.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            LibraryBookMark(color = LocalLessonMarkColor.current, modifier = Modifier.size(width = 58.dp, height = 64.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(textbooksTitle, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                                Text(
                                    w.t("Import a textbook to read it and search its text.", "Импортируйте учебник, чтобы читать его и искать по тексту.", "Importă un manual pentru a-l citi și a căuta în text."),
                                    color = colors.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                        LessonButton(onClick = onImportBook, modifier = Modifier.fillMaxWidth()) { Text(importLabel) }
                    }
                }
            } else {
                SectionTitle(textbooksTitle, importLabel, onImportBook)
                if (visibleBooks.isEmpty() && query.isBlank()) {
                    Text(w.t("No textbooks for this subject.", "По этому предмету пока нет учебников.", "Nu există încă manuale pentru această disciplină."),
                        Modifier.padding(bottom = 8.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (subjects.isNotEmpty()) LessonOutlinedButton(
                onClick = { choice = "filter" },
                modifier = Modifier.padding(top = 8.dp, bottom = 6.dp),
            ) {
                Text(selected?.let(subjectById::get)?.name ?: w.t("All subjects", "Все предметы", "Toate disciplinele"),
                    Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(6.dp))
                Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
            }
        }
        items(visibleBooks.filter { it.title.contains(query.trim(), true) }, key = { "book-${it.id}" }) { book ->
            var actions by remember { mutableStateOf(false) }
            val index = indexById[book.id]
            val subject = book.subjectId?.let(subjectById::get)
            ListItem(
                headlineContent = { Text(book.title, style = MaterialTheme.typography.titleMedium) },
                supportingContent = {
                    val status = when {
                        book.id in indexingIds -> w.t("Indexing…", "Индексация…", "Indexare…")
                        index?.status == BookTextIndexStatus.READY && index.truncated -> w.t("Partially indexed", "Индекс неполный", "Index parțial")
                        index?.status == BookTextIndexStatus.READY -> w.t("Text indexed", "Текст проиндексирован", "Text indexat")
                        index?.status == BookTextIndexStatus.NO_TEXT -> w.t("No text layer", "Нет текстового слоя", "Fără strat text")
                        index?.status == BookTextIndexStatus.UNSUPPORTED -> w.t("Indexing unavailable", "Индексация недоступна", "Indexare indisponibilă")
                        index?.status == BookTextIndexStatus.FAILED -> w.t("Could not index", "Не удалось индексировать", "Indexare eșuată")
                        else -> w.t("Not indexed", "Без индекса", "Neindexat")
                    }
                    Text(listOfNotNull(subject?.name, status).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                },
                leadingContent = {
                    LibraryBookMark(color = subject?.let { Color(it.color) } ?: LocalLessonMarkColor.current,
                        modifier = Modifier.size(width = 44.dp, height = 52.dp))
                },
                trailingContent = {
                    Box {
                        LessonIconButton(onClick = { actions = true }) { Icon(Icons.Outlined.MoreHoriz, w.t("Book actions", "Действия с учебником", "Acțiuni manual")) }
                        LessonOverflowMenu(expanded = actions, onDismissRequest = { actions = false }) {
                            if (onBookStudyPack != null) LessonDropdownMenuItem(
                                text = { Text(w.t("Study Pack", "Учебный набор", "Pachet de studiu")) },
                                onClick = { actions = false; onBookStudyPack(book) },
                            )
                            LessonDropdownMenuItem(text = { Text(w.t("Choose subject", "Выбрать предмет", "Alege disciplina")) },
                                onClick = { actions = false; choiceBook = book.id; choice = "assign" })
                            LessonDropdownMenuItem(text = { Text(w.t("Index text", "Индексировать текст", "Indexează textul")) },
                                enabled = book.id !in indexingIds, onClick = { actions = false; onIndex(book) })
                            LessonDropdownMenuItem(text = { Text(w.delete) }, onClick = { actions = false; onDelete(book) })
                        }
                    }
                },
                modifier = Modifier.graphiteScrollReveal().clickable { onOpen(book, -1) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent)
            )
            HorizontalDivider(Modifier.padding(start = 58.dp), color = colors.outlineVariant.copy(alpha = .6f))
        }
        if (searchFailed) item { Text(w.t("Text search failed", "Ошибка поиска по тексту", "Căutarea în text a eșuat")) }
        if (matches.isNotEmpty()) item { SectionTitle(w.t("Matches in textbooks", "Совпадения в учебниках", "Rezultate în manuale")) }
        items(matches, key = { "match-${it.bookId}-${it.pageNumber}" }) { hit ->
            val book = bookById[hit.bookId]
            ListItem(
                headlineContent = { Text(if (book?.mimeType == "text/plain") hit.title
                    else "${hit.title} · ${w.t("page", "стр.", "pag.")} ${hit.pageNumber}") },
                supportingContent = { Text(hit.text, maxLines = 3, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.padding(vertical = 4.dp).graphiteScrollReveal().clip(lessonTabShape(18.dp))
                    .clickable(enabled = book != null) { book?.let { onOpen(it, hit.pageNumber - 1) } },
                colors = ListItemDefaults.colors(containerColor = colors.surfaceContainer),
            )
        }
        item(key = "library-tools") {
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .35f))
                LessonTextButton(onClick = onAi, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.AutoAwesome, null)
                    Spacer(Modifier.width(8.dp))
                    Text(w.t("Study assistant", "Учебный помощник", "Asistent de studiu"))
                }
                if (onGradeForecast != null) LessonTextButton(onClick = onGradeForecast, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.Calculate, null)
                    Spacer(Modifier.width(8.dp))
                    Text(w.t("Grade calculator", "Калькулятор оценок", "Calculator de note"))
                }
            }
        }
        item {
            val notesTitle = w.t("Study notes", "Конспекты", "Notițe de studiu")
            val emptyNotes = notes.isEmpty() && query.isBlank()
            SectionTitle(notesTitle, if (emptyNotes) null else w.add, onAdd)
            if (emptyNotes) LessonOutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(w.t("Write a note", "Написать конспект", "Scrie o notiță"))
            }
            if (query.isNotBlank() && visibleNotes.isEmpty() &&
                visibleBooks.none { it.title.contains(query, ignoreCase = true) } && matches.isEmpty()
            ) Text(w.t("No matching files or notes", "Ничего не найдено", "Niciun rezultat"),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(visibleNotes, key = { "note-${it.id}" }) { note ->
            Surface(
                onClick = { onEdit(note) },
                modifier = Modifier.fillMaxWidth().graphiteScrollReveal().padding(vertical = 6.dp),
                shape = lessonTabShape(22.dp),
                color = colors.surfaceContainer,
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(note.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        NoteMenu(
                            note, onEdit = { onEdit(note) }, onDelete = { onDelete(note) },
                            onExport = { exportPdf(note) }, onAssignment = onNoteAssignment,
                        )
                    }
                    if (note.imageUri != null) NotePhotoPreview(note.imageUri, Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 200.dp))
                    if (note.text.isNotBlank()) Text(note.text, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun LibraryBookMark(color: Color, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Box(modifier.drawWithCache {
        val width = size.width
        val height = size.height
        val corner = CornerRadius(6.dp.toPx())
        val spine = accentAgainst(color, scheme.surfaceContainer, 3f)
        onDrawBehind {
            drawRoundRect(scheme.surfaceContainerHighest, Offset(width * .18f, height * .10f),
                Size(width * .76f, height * .88f), corner)
            drawRoundRect(scheme.surfaceBright, Offset.Zero, Size(width * .82f, height * .90f), corner)
            drawRoundRect(spine, Offset(width * .04f, height * .08f), Size(width * .09f, height * .74f), CornerRadius(2.dp.toPx()))
            drawLine(scheme.onSurfaceVariant.copy(alpha = .75f), Offset(width * .24f, height * .29f),
                Offset(width * .61f, height * .29f), 2.dp.toPx(), StrokeCap.Round)
            drawLine(scheme.onSurfaceVariant.copy(alpha = .45f), Offset(width * .24f, height * .42f),
                Offset(width * .52f, height * .42f), 2.dp.toPx(), StrokeCap.Round)
        }
    })
}

private const val NOTE_ASSIGNMENT_LIMIT = 20_000

/** A null result means copying only an excerpt requires permission first. */
internal fun NoteEntity.assignmentDraft(allowExcerpt: Boolean = false): EditRequest? {
    val body = text.trim()
    val combined = if (body.isEmpty()) title.trim() else title.trim() + "\n" + body
    if (combined.length > NOTE_ASSIGNMENT_LIMIT && !allowExcerpt) return null
    val excerpt = combined.take(NOTE_ASSIGNMENT_LIMIT).dropLastWhile { it.isHighSurrogate() }
    return EditRequest(
        "homework", initialSubjectId = 0L, initialDueDay = NO_HOMEWORK_DEADLINE,
        initialHomeworkText = excerpt,
    )
}

@Composable
private fun NoteMenu(
    note: NoteEntity, onEdit: () -> Unit, onDelete: () -> Unit, onExport: () -> Unit,
    onAssignment: ((EditRequest) -> Unit)?,
) {
    val w = LocalWords.current
    var open by remember { mutableStateOf(false) }
    var confirmExcerpt by rememberSaveable(note.id, note.updatedAt) { mutableStateOf(false) }
    if (confirmExcerpt && onAssignment != null) LessonDialog(
        onDismissRequest = { confirmExcerpt = false },
        title = { Text(w.t("Copy the beginning?", "Скопировать начало?", "Copiezi începutul?")) },
        text = {
            Text(w.t(
                "Assignments fit up to 20,000 characters. The draft will contain the title and the start of the note. The full note stays in your library.",
                "В задание помещается до 20 000 знаков. В черновик попадут заголовок и начало текста. Полный конспект останется в библиотеке.",
                "O temă poate avea cel mult 20 000 de caractere. Ciorna va conține titlul și începutul textului. Notița completă rămâne în bibliotecă.",
            ))
        },
        confirmButton = {
            LessonTextButton(onClick = {
                if (confirmExcerpt) {
                    confirmExcerpt = false
                    note.assignmentDraft(allowExcerpt = true)?.let(onAssignment)
                }
            }) { Text(w.t("Copy beginning", "Скопировать начало", "Copiază începutul")) }
        },
        dismissButton = { LessonTextButton(onClick = { confirmExcerpt = false }) { Text(w.cancel) } },
    )
    Box {
        LessonIconButton(onClick = { open = true }) {
            Icon(Icons.Outlined.MoreHoriz, w.t("More actions", "Действия", "Mai multe acțiuni"))
        }
        LessonOverflowMenu(expanded = open, onDismissRequest = { open = false }) {
            LessonDropdownMenuItem(text = { Text(w.edit) }, onClick = { open = false; onEdit() })
            if (onAssignment != null) LessonDropdownMenuItem(
                text = { Text(w.t("Create assignment", "В задание", "Creează o temă")) },
                onClick = {
                    if (open) {
                        open = false
                        val draft = note.assignmentDraft()
                        if (draft == null) confirmExcerpt = true else onAssignment(draft)
                    }
                },
            )
            LessonDropdownMenuItem(
                text = { Text(w.t("Export as PDF", "Экспорт в PDF", "Exportă ca PDF")) },
                onClick = { open = false; onExport() }
            )
            LessonDropdownMenuItem(text = { Text(w.delete) }, onClick = { open = false; onDelete() })
        }
    }
}

@Composable
private fun rememberNotePdfExport(): (NoteEntity) -> Unit {
    val w = LocalWords.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingFile by rememberSaveable { mutableStateOf<String?>(null) }
    var destination by rememberSaveable { mutableStateOf<Uri?>(null) }
    var savedUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val exportError = w.t("Could not save the PDF.", "Не удалось сохранить PDF.", "PDF-ul nu a putut fi salvat.")
    val shareTitle = w.t("Share PDF", "Поделиться PDF", "Distribuie PDF-ul")
    val createDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri == null) {
            pendingFile?.let { File(context.cacheDir, it).delete() }
            pendingFile = null
        } else {
            destination = uri
        }
    }

    val exportDestination = destination
    LaunchedEffect(exportDestination) {
        if (exportDestination == null) return@LaunchedEffect
        val file = pendingFile?.let { File(context.cacheDir, it) }
        try {
            checkNotNull(file)
            withContext(Dispatchers.IO) { NotePdfExport.save(context, file, exportDestination) }
            savedUri = exportDestination
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = exportError
        }
        file?.delete()
        pendingFile = null
        destination = null
    }

    savedUri?.let { uri ->
        LessonDialog(
            onDismissRequest = { savedUri = null },
            title = { Text(w.t("PDF saved", "PDF сохранён", "PDF salvat")) },
            confirmButton = {
                LessonTextButton(onClick = {
                    try {
                        NotePdfExport.share(context, uri, shareTitle)
                        savedUri = null
                    } catch (_: Exception) {
                        savedUri = null
                        error = w.t("Could not share the PDF.", "Не удалось поделиться PDF.", "PDF-ul nu a putut fi distribuit.")
                    }
                }) { Text(shareTitle) }
            },
            dismissButton = {
                LessonTextButton(onClick = { savedUri = null }) { Text(w.t("Done", "Готово", "Gata")) }
            }
        )
    }
    error?.let { message ->
        LessonDialog(
            onDismissRequest = { error = null },
            title = { Text(message) },
            confirmButton = {
                LessonTextButton(onClick = { error = null }) { Text(w.t("Close", "Закрыть", "Închide")) }
            }
        )
    }

    return { note ->
        if (!busy && pendingFile == null) {
            busy = true
            scope.launch {
                var file: File? = null
                try {
                    val temporaryPdf = File.createTempFile("lesson-note-", ".pdf", context.cacheDir)
                    file = temporaryPdf
                    withContext(Dispatchers.IO) { NotePdfExport.render(context, note, temporaryPdf) }
                    pendingFile = temporaryPdf.name
                    createDocument.launch(NotePdfExport.fileName(note))
                } catch (cancelled: CancellationException) {
                    file?.delete()
                    throw cancelled
                } catch (_: Exception) {
                    file?.delete()
                    pendingFile = null
                    error = exportError
                } finally {
                    busy = false
                }
            }
        }
    }
}
