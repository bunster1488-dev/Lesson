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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lesson.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable fun LibraryScreen(notes:List<NoteEntity>,books:List<BookEntity>,query:String,onQuery:(String)->Unit,onAdd:()->Unit,onImport:()->Unit,onEdit:(NoteEntity)->Unit,onDelete:(Any)->Unit,onOpen:(BookEntity)->Unit,onAi:()->Unit) {
    val w = LocalWords.current
    val exportPdf = rememberNotePdfExport()
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(start=24.dp,end=24.dp,bottom=96.dp)) {
        item {
            OutlinedTextField(query,onQuery,Modifier.fillMaxWidth(),singleLine=true,label={Text(w.search)},leadingIcon={Icon(Icons.Outlined.Search,null)},shape=RoundedCornerShape(20.dp))
            Spacer(Modifier.height(16.dp))
            ListItem(headlineContent={Text(w.t("On-device assistant","Локальный помощник","Asistent pe dispozitiv"),fontWeight=FontWeight.Medium)},supportingContent={Text(w.t("Your model. Your device. No account.","Ваша модель. Ваше устройство. Без регистрации.","Modelul tău. Dispozitivul tău. Fără cont."))},leadingContent={Icon(Icons.Outlined.AutoAwesome,null,tint=MaterialTheme.colorScheme.primary)},trailingContent={Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight,null)},modifier=Modifier.background(MaterialTheme.colorScheme.surface,RoundedCornerShape(24.dp)).clickable(onClick=onAi),colors=ListItemDefaults.colors(containerColor=androidx.compose.ui.graphics.Color.Transparent))
            SectionTitle(w.t("Textbooks & files","Учебники и файлы","Manuale și fișiere"),w.t("Import","Импорт","Importă"),onImport)
            if(books.isEmpty()&&query.isBlank())Text(w.t("Bring your own PDF, text or image. Files stay with their original provider; no upload.","Добавьте PDF, текст или изображение. Файл остаётся у исходного провайдера и никуда не загружается.","Adaugă PDF, text sau imagini. Fișierele rămân la furnizorul original, fără încărcare."),color=MaterialTheme.colorScheme.onSurfaceVariant,lineHeight=23.sp)
        }
        items(books.filter{it.title.contains(query,true)},key={"book-${it.id}"}){book->
            ListItem(headlineContent={Text(book.title)},supportingContent={Text(book.mimeType,fontSize=12.sp)},leadingContent={Icon(Icons.AutoMirrored.Outlined.MenuBook,null)},trailingContent={IconButton(onClick={onDelete(book)}){Icon(Icons.Outlined.Delete,w.delete)}},modifier=Modifier.clickable{onOpen(book)},colors=ListItemDefaults.colors(containerColor=androidx.compose.ui.graphics.Color.Transparent))
        }
        item{SectionTitle(w.t("Study notes","Конспекты","Notițe de studiu"),w.add,onAdd)
            if(notes.isEmpty()&&query.isBlank())EmptyPanel(w.t("Keep a thought","Сохранить мысль","Păstrează o idee"),w.t("A formula, a question for tomorrow, or a whole lesson. Your notes work offline.","Формула, вопрос на завтра или целый урок. Конспекты доступны без интернета.","O formulă, o întrebare sau o lecție întreagă. Notițele sunt disponibile offline."),w.t("Write a note","Написать конспект","Scrie o notiță"),onAdd)
            if(query.isNotBlank()&&notes.none{(it.title+it.text).contains(query,true)}&&books.none{it.title.contains(query,true)})Text(w.t("No matching files or notes","Ничего не найдено","Niciun rezultat"),color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(notes.filter{(it.title+it.text).contains(query,true)},key={"note-${it.id}"}){note->
            ListItem(headlineContent={Text(note.title,fontWeight=FontWeight.Medium)},supportingContent={if(note.text.isNotBlank())Text(note.text,maxLines=3,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)},leadingContent={Icon(Icons.AutoMirrored.Outlined.Notes,null)},trailingContent={NoteMenu({onEdit(note)},{onDelete(note)},{exportPdf(note)})},modifier=Modifier.clickable{onEdit(note)},colors=ListItemDefaults.colors(containerColor=androidx.compose.ui.graphics.Color.Transparent))
            HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun NoteMenu(onEdit: () -> Unit, onDelete: () -> Unit, onExport: () -> Unit) {
    val w = LocalWords.current
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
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
                TextButton(onClick = {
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
                TextButton(onClick = { savedUri = null }) { Text(w.t("Done", "Готово", "Gata")) }
            }
        )
    }
    error?.let { message ->
        AlertDialog(
            onDismissRequest = { error = null },
            title = { Text(message) },
            confirmButton = {
                TextButton(onClick = { error = null }) { Text(w.t("Close", "Закрыть", "Închide")) }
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
