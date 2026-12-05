package app.lesson.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
) {
    val w = LocalWords.current
    val exportPdf = rememberNotePdfExport()
    var filter by rememberSaveable { mutableStateOf<Long?>(null) }
    val selected = filter?.takeIf { id -> subjects.any { it.id == id } }
    val visibleBooks = books.filter { selected == null || it.subjectId == selected }
    var choice by rememberSaveable { mutableStateOf<String?>(null) }
    var choiceBook by rememberSaveable { mutableStateOf<Long?>(null) }
    var matches by remember { mutableStateOf(emptyList<BookTextMatch>()) }
    var searchFailed by remember { mutableStateOf(false) }
    val indexById = remember(indexes) { indexes.associateBy { it.bookId } }
    val bookById = remember(books) { books.associateBy { it.id } }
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
        AlertDialog(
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
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 96.dp)) {
        item {
            LessonTextField(query,onQuery,Modifier.fillMaxWidth(),singleLine=true,label={Text(w.search)},leadingIcon={Icon(Icons.Outlined.Search,null)},shape=RoundedCornerShape(20.dp))
            Spacer(Modifier.height(16.dp))
            ListItem(headlineContent={Text(w.t("Study assistant","Учебный помощник","Asistent de studiu"),fontWeight=FontWeight.Medium)},supportingContent={Text(w.t("Notes, textbooks and AI","Заметки, учебники и ИИ","Notițe, manuale și IA"))},leadingContent={Icon(Icons.Outlined.AutoAwesome,null,tint=MaterialTheme.colorScheme.primary)},trailingContent={Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight,null)},modifier=Modifier.background(MaterialTheme.colorScheme.surface,RoundedCornerShape(24.dp)).clickable(onClick=onAi),colors=ListItemDefaults.colors(containerColor=androidx.compose.ui.graphics.Color.Transparent))
            SectionTitle(w.t("My textbooks", "Мои учебники", "Manualele mele"), w.t("Import","Импорт","Importă")) {
                if (subjects.isEmpty() || selected != null) onImport(selected) else choice = "import"
            }
            if (subjects.isNotEmpty()) LessonTextButton(onClick = { choice = "filter" }) {
                Text(subjects.firstOrNull { it.id == selected }?.name ?: w.t("All subjects", "Все предметы", "Toate disciplinele"))
            }
            if (visibleBooks.isEmpty() && query.isBlank()) Text(
                w.t("Import a textbook to read it and search its text.", "Импортируйте учебник, чтобы читать его и искать по тексту.", "Importă un manual pentru a-l citi și a căuta în text."),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        items(visibleBooks.filter { it.title.contains(query.trim(), true) }, key = { "book-${it.id}" }) { book ->
            var actions by remember { mutableStateOf(false) }
            val index = indexById[book.id]
            ListItem(
                headlineContent = { Text(book.title) },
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
                    Text(listOfNotNull(subjects.firstOrNull { it.id == book.subjectId }?.name, status).joinToString(" · "))
                },
                leadingContent = { Icon(Icons.AutoMirrored.Outlined.MenuBook, null) },
                trailingContent = {
                    Box {
                        LessonIconButton(onClick = { actions = true }) { Icon(Icons.Outlined.MoreHoriz, w.t("Book actions", "Действия с учебником", "Acțiuni manual")) }
                        DropdownMenu(expanded = actions, onDismissRequest = { actions = false }) {
                            if (onBookStudyPack != null) DropdownMenuItem(
                                text = { Text(w.t("Study Pack", "Учебный набор", "Pachet de studiu")) },
                                onClick = { actions = false; onBookStudyPack(book) },
                            )
                            DropdownMenuItem(text = { Text(w.t("Choose subject", "Выбрать предмет", "Alege disciplina")) },
                                onClick = { actions = false; choiceBook = book.id; choice = "assign" })
                            DropdownMenuItem(text = { Text(w.t("Index text", "Индексировать текст", "Indexează textul")) },
                                enabled = book.id !in indexingIds, onClick = { actions = false; onIndex(book) })
                            DropdownMenuItem(text = { Text(w.delete) }, onClick = { actions = false; onDelete(book) })
                        }
                    }
                },
                modifier = Modifier.graphiteScrollReveal().clickable { onOpen(book, -1) },
                colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent)
            )
        }
        if (searchFailed) item { Text(w.t("Text search failed", "Ошибка поиска по тексту", "Căutarea în text a eșuat")) }
        if (matches.isNotEmpty()) item { SectionTitle(w.t("Matches in textbooks", "Совпадения в учебниках", "Rezultate în manuale")) }
        items(matches, key = { "match-${it.bookId}-${it.pageNumber}" }) { hit ->
            val book = bookById[hit.bookId]
            ListItem(
                headlineContent = { Text(if (book?.mimeType == "text/plain") hit.title
                    else "${hit.title} · ${w.t("page", "стр.", "pag.")} ${hit.pageNumber}") },
                supportingContent = { Text(hit.text, maxLines = 3) },
                modifier = Modifier.graphiteScrollReveal().clickable(enabled = book != null) { book?.let { onOpen(it, hit.pageNumber - 1) } }
            )
        }
        if (onGradeForecast != null) item {
            LessonOutlinedButton(onClick = onGradeForecast, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Calculate, null)
                Spacer(Modifier.width(8.dp))
                Text(w.t("Grade calculator", "Калькулятор оценок", "Calculator de note"))
            }
        }
        item{SectionTitle(w.t("Study notes","Конспекты","Notițe de studiu"),w.add,onAdd)
            if(notes.isEmpty()&&query.isBlank())EmptyPanel(w.t("Keep a thought","Сохранить мысль","Păstrează o idee"),w.t("A formula, a question for tomorrow, or a whole lesson. Your notes work offline.","Формула, вопрос на завтра или целый урок. Конспекты доступны без интернета.","O formulă, o întrebare sau o lecție întreagă. Notițele sunt disponibile offline."),w.t("Write a note","Написать конспект","Scrie o notiță"),onAdd)
            if(query.isNotBlank()&&notes.none{(it.title+it.text).contains(query,true)}&&visibleBooks.none{it.title.contains(query,true)}&&matches.isEmpty())Text(w.t("No matching files or notes","Ничего не найдено","Niciun rezultat"),color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(notes.filter{(it.title+it.text).contains(query,true)},key={"note-${it.id}"}){note->
            Surface(
                onClick = { onEdit(note) },
                modifier = Modifier.fillMaxWidth().graphiteScrollReveal().padding(vertical = 6.dp),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(note.title, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        NoteMenu({onEdit(note)},{onDelete(note)},{exportPdf(note)})
                    }
                    if (note.imageUri != null) NotePhotoPreview(note.imageUri, Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 200.dp))
                    if (note.text.isNotBlank()) Text(note.text, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun NoteMenu(onEdit: () -> Unit, onDelete: () -> Unit, onExport: () -> Unit) {
    val w = LocalWords.current
    var open by remember { mutableStateOf(false) }
    Box {
        LessonIconButton(onClick = { open = true }) {
            Icon(Icons.Outlined.MoreHoriz, w.t("More actions", "Действия", "Mai multe acțiuni"))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(w.edit) }, onClick = { open = false; onEdit() })
            DropdownMenuItem(
                text = { Text(w.t("Export as PDF", "Экспорт в PDF", "Exportă ca PDF")) },
                onClick = { open = false; onExport() }
            )
            DropdownMenuItem(text = { Text(w.delete) }, onClick = { open = false; onDelete() })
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
        AlertDialog(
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
        AlertDialog(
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
                    withContext(Dispatchers.IO) { NotePdfExport.render(note, temporaryPdf) }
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
