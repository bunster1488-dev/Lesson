package app.lesson.ui

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.lesson.system.WearScheduleEdit
import app.lesson.system.WearStudyStore
import app.lesson.system.WearConnection
import app.lesson.system.WearStudyStore.Delivery
import app.lesson.system.WearStudyStore.Result
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class LessWearPage { Band, Chat, Study }

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun LessWearScreen(onBack: () -> Unit, onOpenTimetable: (() -> Unit)? = null) {
    val w = LocalWords.current
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val store = remember(context) { WearStudyStore(context) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var shelf by remember { mutableStateOf<WearStudyStore.Shelf?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<Result?>(null) }
    var photoFailed by remember { mutableStateOf(false) }
    var pickerUnavailable by remember { mutableStateOf(false) }
    var pickingPhoto by rememberSaveable { mutableStateOf(false) }
    var preparingPhoto by remember { mutableStateOf(false) }
    var textImportFailed by remember { mutableStateOf(false) }
    var editor by rememberSaveable { mutableStateOf(false) }
    var page by rememberSaveable { mutableStateOf(LessWearPage.Band) }
    var scheduledItems by remember { mutableStateOf(WearConnection.scheduledEnabled(context)) }
    var scheduleEdits by remember { mutableStateOf(WearScheduleEdit.enabled(context)) }
    var savingScheduleEdits by remember { mutableStateOf(false) }
    var removeId by rememberSaveable { mutableStateOf<String?>(null) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var title by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var photo by rememberSaveable { mutableStateOf<String?>(null) }
    val bandScroll = rememberScrollState()
    val chatScroll = rememberScrollState()
    val studyScroll = rememberScrollState()
    val studyEditorScroll = rememberScrollState()

    suspend fun loadShelf() {
        try {
            shelf = withContext(Dispatchers.IO) { store.shelf() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            status = Result.ERROR
        }
    }

    fun edit(item: WearStudyStore.Item?) {
        editId = item?.id
        title = item?.title.orEmpty()
        body = item?.text.orEmpty()
        photo = item?.image
        status = null
        photoFailed = false
        pickerUnavailable = false
        textImportFailed = false
        editor = true
        scope.launch { studyEditorScroll.scrollTo(0) }
    }

    fun applyChange(action: () -> Result, afterSave: () -> Unit = {}) {
        if (busy) return
        focus.clearFocus()
        busy = true
        status = null
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { action() }
                status = result
                if (result == Result.SAVED) afterSave()
                loadShelf()
            } finally {
                busy = false
            }
        }
    }

    fun importPhoto(uri: Uri?) {
        if (!pickingPhoto) return
        pickingPhoto = false
        if (uri == null || !editor || busy) return
        busy = true
        preparingPhoto = true
        photoFailed = false
        scope.launch {
            try {
                val picked = withContext(Dispatchers.IO) { store.photoFromUri(uri) }
                if (picked == null) photoFailed = true else photo = picked
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                photoFailed = true
            } catch (_: OutOfMemoryError) {
                photoFailed = true
            } finally {
                preparingPhoto = false
                busy = false
            }
        }
    }

    val images = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), ::importPhoto)
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia(), ::importPhoto)
    fun openPhotos(library: Boolean) {
        if (pickingPhoto || busy) return
        focus.clearFocus()
        photoFailed = false
        pickerUnavailable = false
        pickingPhoto = true
        try {
            if (library) gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            else images.launch(arrayOf("image/*"))
        } catch (_: ActivityNotFoundException) {
            pickingPhoto = false
            pickerUnavailable = true
        } catch (_: SecurityException) {
            pickingPhoto = false
            pickerUnavailable = true
        }
    }

    val document = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        textImportFailed = false
        scope.launch {
            try {
                val imported = withContext(Dispatchers.IO) { store.textFromUri(uri) }
                if (imported == null) textImportFailed = true
                else {
                    body = imported.text
                    if (title.isBlank()) title = imported.title
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                textImportFailed = true
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(store, page, lifecycle) {
        if (page != LessWearPage.Study) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (!busy) loadShelf()
            snapshotFlow { shelf?.delivery }.collectLatest { delivery ->
                if (delivery == Delivery.QUEUED) {
                    while (true) {
                        delay(2_000)
                        if (!busy) loadShelf()
                    }
                }
            }
        }
    }

    val current = shelf
    val removing = current?.items?.firstOrNull { it.id == removeId }
    if (removing != null) {
        LessonDialog(
            onDismissRequest = { removeId = null },
            title = { Text(w.t("Remove this note?", "Удалить заметку?", "Ștergi această notiță?")) },
            text = {
                Text(w.t(
                    "Send the updated shelf to remove this note from the band too.",
                    "Отправьте обновлённую подборку, чтобы удалить заметку и с браслета.",
                    "Trimite lista actualizată pentru a șterge notița și de pe brățară.",
                ))
            },
            confirmButton = {
                LessonTextButton(onClick = {
                    removeId = null
                    applyChange({ store.remove(removing.id) })
                }) { WearShelfActionText(w.t("Remove", "Удалить", "Șterge")) }
            },
            dismissButton = {
                LessonTextButton(onClick = { removeId = null }) { WearShelfActionText(w.t("Cancel", "Отмена", "Anulează")) }
            },
        )
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LessonIconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, w.t("Back", "Назад", "Înapoi"),
                        tint = MaterialTheme.colorScheme.onSurface)
                }
                Text("LessWear", style = MaterialTheme.typography.titleLarge)
            }
            LessWearTabs(page) { selected ->
                focus.clearFocus()
                page = selected
            }
            val scrollState = when (page) {
                LessWearPage.Band -> bandScroll
                LessWearPage.Chat -> chatScroll
                LessWearPage.Study -> if (editor) studyEditorScroll else studyScroll
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(scrollState).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) content@{
                when (page) {
                    LessWearPage.Band -> {
                        WearScheduleSettings(onOpenTimetable = onOpenTimetable, showChat = false)
                        WearStudyCard {
                            WearSettingSwitch(
                                w.t("Alarms and reminders on the band", "Будильники и напоминания на браслете", "Alarme și mementouri pe brățară"),
                                scheduledItems,
                                description = w.t(
                                    "Shows alarms and reminders on the band. The band can add or reschedule a one-time alarm on the phone; offline changes wait for reconnection.",
                                    "Показывает будильники и напоминания на браслете. С него можно создать разовый будильник на телефоне или изменить его время. Без связи правка ждёт отправки.",
                                    "Afișează alarmele și mementourile pe brățară. De pe brățară poți adăuga sau reprograma o alarmă unică pe telefon; fără conexiune, modificarea așteaptă reconectarea.",
                                ),
                            ) { checked ->
                                WearConnection.setScheduledEnabled(context, checked)
                                scheduledItems = checked
                            }
                        }
                        WearStudyCard {
                            val label = w.t("Edit timetable from the band", "Изменять расписание с браслета", "Editează orarul de pe brățară")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(label, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        w.t("The band can save an edit offline. Your timetable on the phone changes only after sync.",
                                            "Браслет сохраняет правку без телефона. Расписание на телефоне меняется только после синхронизации.",
                                            "Brățara poate salva o modificare fără telefon. Orarul de pe telefon se schimbă doar după sincronizare."),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                LessonSwitch(
                                    checked = scheduleEdits,
                                    onCheckedChange = { enabled ->
                                        savingScheduleEdits = true
                                        scope.launch {
                                            try {
                                                scheduleEdits = withContext(Dispatchers.IO) {
                                                    WearScheduleEdit.setEnabled(context, enabled)
                                                    WearScheduleEdit.enabled(context)
                                                }
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (_: Exception) {
                                                scheduleEdits = WearScheduleEdit.enabled(context)
                                            } finally {
                                                savingScheduleEdits = false
                                            }
                                        }
                                    },
                                    modifier = Modifier.semantics { contentDescription = label },
                                    enabled = !savingScheduleEdits,
                                )
                            }
                        }
                        return@content
                    }
                    LessWearPage.Chat -> {
                        WearChatSettings()
                        return@content
                    }
                    LessWearPage.Study -> Unit
                }
                if (!editor) Text(
                    w.t(
                        "Keep up to ${WearStudyStore.MAX_ITEMS} notes and small photos for offline review in Study on your band.",
                        "Храните до ${WearStudyStore.MAX_ITEMS} заметок с небольшими фото для просмотра без телефона в разделе «Учёба».",
                        "Păstrează până la ${WearStudyStore.MAX_ITEMS} notițe cu fotografii mici pentru studiu offline pe brățară.",
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (editor) {
                    val editorReady = !busy && !pickingPhoto
                    WearStudyCard {
                        Text(
                            if (editId == null) w.t("New note", "Новая заметка", "Notiță nouă")
                            else w.t("Edit note", "Изменить заметку", "Editează notița"),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        LessonTextField(
                            title, { title = WearStudyStore.limitText(it, WearStudyStore.MAX_TITLE) },
                            Modifier.fillMaxWidth(), enabled = editorReady, singleLine = true,
                            label = { WearShelfActionText(w.t("Title", "Заголовок", "Titlu"), editorReady) },
                            supportingText = { Text("${title.length}/${WearStudyStore.MAX_TITLE}") },
                        )
                        LessonTextField(
                            body, { body = WearStudyStore.limitText(it, WearStudyStore.MAX_TEXT) },
                            Modifier.fillMaxWidth(), enabled = editorReady, minLines = 3, maxLines = 6,
                            label = { WearShelfActionText(w.t("Note", "Заметка", "Notiță"), editorReady) },
                            supportingText = { Text("${body.length}/${WearStudyStore.MAX_TEXT}") },
                        )
                        if (body.isBlank()) {
                            LessonOutlinedButton(
                                onClick = { document.launch(arrayOf("text/plain", "text/markdown", "text/x-markdown")) },
                                enabled = editorReady,
                                modifier = Modifier.fillMaxWidth(),
                            ) { WearShelfActionText(w.t("Import text file", "Импортировать текстовый файл", "Importă un fișier text"), editorReady) }
                        }
                        if (textImportFailed) {
                            Text(
                                w.t("Choose a UTF-8 text file with up to ${WearStudyStore.MAX_TEXT} characters.",
                                    "Выберите текстовый файл UTF-8 длиной до ${WearStudyStore.MAX_TEXT} символов.",
                                    "Alege un fișier text UTF-8 cu cel mult ${WearStudyStore.MAX_TEXT} de caractere."),
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        }
                        photo?.let { WearStudyPhoto(it) }
                        LessonOutlinedButton(
                            onClick = { openPhotos(library = false) },
                            enabled = editorReady,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            WearShelfActionText(
                                if (preparingPhoto) w.t("Preparing photo…", "Подготавливаем фото…", "Se pregătește fotografia…")
                                else if (photo == null) w.t("Choose photo", "Выбрать фото", "Alege fotografia")
                                else w.t("Replace photo", "Заменить фото", "Înlocuiește fotografia"),
                                editorReady || preparingPhoto,
                            )
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            LessonTextButton(onClick = { openPhotos(library = true) }, enabled = editorReady) {
                                WearShelfActionText(w.t("Photo library", "Галерея", "Galerie foto"), editorReady)
                            }
                            if (photo != null) {
                                LessonTextButton(onClick = {
                                    photo = null
                                    photoFailed = false
                                }, enabled = editorReady) {
                                    WearShelfActionText(w.t("Remove photo", "Убрать фото", "Elimină fotografia"), editorReady)
                                }
                            }
                        }
                        if (photoFailed || pickerUnavailable) {
                            Text(
                                if (pickerUnavailable) w.t("Could not open the photo picker. Try the other photo option.",
                                    "Не удалось открыть выбор фото. Попробуйте другой способ.",
                                    "Selectorul foto nu s-a deschis. Încearcă cealaltă opțiune.")
                                else w.t("Could not prepare this photo. Choose another image.",
                                    "Не удалось подготовить фото. Выберите другое изображение.",
                                    "Fotografia nu a putut fi pregătită. Alege altă imagine."),
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        }
                        LessonButton(
                            onClick = {
                                val values = Triple(title, body, photo)
                                val id = editId
                                applyChange({ store.save(values.first, values.second, values.third, id) }) {
                                    editor = false
                                    editId = null
                                    title = ""
                                    body = ""
                                    photo = null
                                }
                            },
                            enabled = editorReady && title.isNotBlank() && (body.isNotBlank() || photo != null),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(w.t("Save on phone", "Сохранить на телефоне", "Salvează pe telefon")) }
                        LessonTextButton(onClick = { editor = false }, enabled = editorReady) {
                            WearShelfActionText(w.t("Cancel", "Отмена", "Anulează"), editorReady)
                        }
                    }
                } else {
                    val canCreate = current != null && current.items.size < WearStudyStore.MAX_ITEMS && !busy
                    LessonOutlinedButton(
                        onClick = { edit(null) },
                        enabled = canCreate,
                        modifier = Modifier.fillMaxWidth(),
                    ) { WearShelfActionText(w.t("New note", "Новая заметка", "Notiță nouă"), canCreate) }
                }

                status?.takeUnless { it == Result.SAVED || it == Result.QUEUED }?.let {
                    Text(
                        wearStudyStatus(it),
                        color = if (it == Result.ERROR) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                if (current?.hasChanges == true && !editor) {
                    Text(
                        w.t("There are changes saved only on your phone.", "Есть изменения, сохранённые только на телефоне.",
                            "Ai modificări salvate doar pe telefon."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!editor && current != null && (current.items.isNotEmpty() || current.hasPublishedItems)) {
                    LessonButton(onClick = { applyChange(store::sendToBand) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text(w.t("Send shelf to band", "Отправить подборку на браслет", "Trimite colecția pe brățară"))
                    }
                }
                if (current != null && !editor) {
                    val deliveryMessage = when (current.delivery) {
                        Delivery.NONE -> null
                        Delivery.QUEUED -> w.t("Shelf queued. Open Study on the band.",
                            "Подборка в очереди. Откройте «Учёбу» на браслете.",
                            "Colecția este în coadă. Deschide Studiu pe brățară.")
                        Delivery.DELIVERED -> w.t("The band confirmed the last transfer.",
                            "Браслет подтвердил последнюю отправку.",
                            "Brățara a confirmat ultimul transfer.")
                    }
                    deliveryMessage?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    }
                    if (current.items.isEmpty()) {
                        Text(w.t("No notes saved.", "Заметок пока нет.", "Nu ai notițe salvate."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    current.items.forEach { item ->
                        WearStudyCard {
                            Text(item.title, style = MaterialTheme.typography.titleMedium)
                            if (item.text.isNotBlank()) {
                                Text(item.text, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                            }
                            if (item.image != null) WearStudyPhoto(item.image)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                LessonTextButton(onClick = { applyChange({ store.sendItem(item.id) }) }, enabled = !busy) {
                                    WearShelfActionText(w.t("Send to band", "На браслет", "Pe brățară"), !busy)
                                }
                                LessonTextButton(onClick = { edit(item) }, enabled = !busy) {
                                    WearShelfActionText(w.t("Edit", "Изменить", "Editează"), !busy)
                                }
                                LessonTextButton(onClick = { removeId = item.id }, enabled = !busy) {
                                    WearShelfActionText(w.t("Remove", "Удалить", "Șterge"), !busy)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WearShelfActionText(label: String, enabled: Boolean = true) {
    Text(label, color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else .48f))
}

@Composable
private fun LessWearTabs(page: LessWearPage, onSelect: (LessWearPage) -> Unit) {
    val w = LocalWords.current
    val colors = MaterialTheme.colorScheme
    val tabs = listOf(
        LessWearPage.Band to w.t("Band", "Браслет", "Brățară"),
        LessWearPage.Chat to w.t("AI Chat", "ИИ-чат", "Chat IA"),
        LessWearPage.Study to w.t("Study shelf", "Подборка", "Colecție"),
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for ((destination, label) in tabs) {
            val selected = page == destination
            Box(
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(if (selected) colors.primaryContainer else colors.surfaceContainerLow)
                    .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(destination) })
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
                    color = if (selected) colors.onPrimaryContainer else colors.onSurface)
            }
        }
    }
}

@Composable
private fun WearStudyCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
private fun WearStudyPhoto(image: String) {
    val w = LocalWords.current
    val preview = remember(image) { WearStudyStore.photoPreview(image)?.asImageBitmap() } ?: return
    Image(
        preview, w.t("Photo for the band", "Фото для браслета", "Fotografie pentru brățară"),
        modifier = Modifier.fillMaxWidth().heightIn(max = 156.dp),
        contentScale = ContentScale.Fit,
    )
}

@Composable
private fun wearStudyStatus(result: Result): String {
    val w = LocalWords.current
    return when (result) {
        Result.SAVED -> w.t("Saved on this phone. Send the shelf to update your band.",
            "Сохранено на телефоне. Отправьте подборку, чтобы обновить её на браслете.",
            "Salvat pe telefon. Trimite colecția ca să actualizezi brățara.")
        Result.QUEUED -> w.t("Transfer requested. Open Study on your band.",
            "Отправка запрошена. Откройте «Учёбу» на браслете.",
            "Transfer solicitat. Deschide Studiu pe brățară.")
        Result.INVALID -> w.t("Enter a title and add text or a photo.", "Введите заголовок и добавьте текст или фото.",
            "Introdu un titlu și adaugă text sau o fotografie.")
        Result.FULL -> w.t("The shelf is full. Remove a note to make room.", "Подборка заполнена. Удалите одну заметку.",
            "Colecția este plină. Șterge o notiță pentru a elibera loc.")
        Result.TOO_LARGE -> w.t("The shelf is too large. Remove a photo or shorten a note.",
            "Подборка слишком велика. Уберите фото или сократите заметку.",
            "Colecția este prea mare. Elimină o fotografie sau scurtează o notiță.")
        Result.SHARING_OFF -> w.t("Turn on timetable sharing in Band settings, then send the shelf again.",
            "Включите передачу расписания в настройках браслета и отправьте подборку снова.",
            "Activează partajarea orarului în setările brățării, apoi retrimite colecția.")
        Result.ERROR -> w.t("Could not update the shelf. Try again.", "Не удалось обновить подборку. Повторите попытку.",
            "Colecția nu a putut fi actualizată. Încearcă din nou.")
    }
}
