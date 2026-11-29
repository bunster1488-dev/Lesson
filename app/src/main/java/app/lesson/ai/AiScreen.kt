package app.lesson.ai

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.lesson.ui.LocalWords
import java.util.Locale

/** Library destination; model import and inference never require network access or a key. */
@Composable fun AiScreen(
    lessonContext: String? = null,
    lessonSubjectId: Long? = null,
    onOpenBook: (Long, Int) -> Unit = { _, _ -> }
) {
    val vm: AiViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val w = LocalWords.current
    val context = LocalContext.current
    var prompt by rememberSaveable { mutableStateOf("") }
    var gpu by rememberSaveable { mutableStateOf(false) }
    var useNotes by rememberSaveable { mutableStateOf(false) }
    var useTextbooks by rememberSaveable { mutableStateOf(false) }
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importModel(uri)
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Text(w.t("Local study assistant", "Локальный помощник", "Asistent local"), style = MaterialTheme.typography.headlineSmall)
            Text(w.t("Your model runs on this device. Questions and answers stay here.", "Модель работает на этом устройстве. Вопросы и ответы остаются здесь.", "Modelul rulează pe acest dispozitiv. Întrebările și răspunsurile rămân aici."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        lessonContext?.let { context ->
            item {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
                    Text(
                        w.t("Current lesson · $context", "Текущий урок · $context", "Lecția curentă · $context"),
                        Modifier.fillMaxWidth().padding(16.dp),
                        style = MaterialTheme.typography.titleSmall
                    )
                }
            }
        }
        item {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (state.modelBytes > 0) state.modelName else w.t("Add a compatible model", "Добавьте совместимую модель", "Adaugă un model compatibil"), style = MaterialTheme.typography.titleMedium)
                    Text(w.t("Import a MediaPipe .task/.bin model (32 MB–4 GB), such as a converted Gemma 3 1B. Download it separately and accept its licence. GGUF files are not compatible.", "Импортируйте модель MediaPipe .task/.bin (32 МБ–4 ГБ), например конвертированную Gemma 3 1B. Скачайте её отдельно и примите лицензию. GGUF не поддерживается.", "Importă un model MediaPipe .task/.bin (32 MB–4 GB), de exemplu Gemma 3 1B convertit. Descarcă-l separat și acceptă licența. Fișierele GGUF nu sunt compatibile."), style = MaterialTheme.typography.bodyMedium)
                    if (vm.maximumModelBytes < AiViewModel.MAX_MODEL_BYTES) Text(w.t("32-bit runtime: choose a model up to 512 MB.", "32-битная среда: выберите модель до 512 МБ.", "Mediu pe 32 de biți: alege un model de cel mult 512 MB."), style = MaterialTheme.typography.bodySmall)
                    Text(w.t("Device memory: ", "Память устройства: ", "Memoria dispozitivului: ") + gib(vm.memoryBytes) + " GB. " + w.t("Large models need a recent phone and enough free memory; compatibility is checked when generating.", "Крупным моделям нужен современный телефон и свободная память; совместимость проверяется при генерации.", "Modelele mari necesită un telefon recent și memorie liberă; compatibilitatea se verifică la generare."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (state.modelBytes > 0) Text("${gib(state.modelBytes)} GB · SHA-256\n${state.digest}", style = MaterialTheme.typography.bodySmall)
                    FilledTonalButton(enabled = !state.busy, onClick = { import.launch(arrayOf("*/*")) }) { Text(w.t("Import model", "Импорт модели", "Importă modelul")) }
                    TextButton(onClick = {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://ai.google.dev/edge/mediapipe/solutions/genai/llm_inference/android"))) }
                    }) { Text(w.t("Model requirements", "Требования к модели", "Cerințe pentru model")) }
                    if (state.modelBytes > 0) TextButton(enabled = !state.busy, onClick = { confirmRemove = true }) { Text(w.t("Remove model", "Удалить модель", "Șterge modelul")) }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(w.t("GPU acceleration", "Ускорение GPU", "Accelerare GPU"))
                    Text(w.t("Turn off if your model or device does not support GPU.", "Выключите, если модель или устройство не поддерживает GPU.", "Dezactivează dacă modelul sau dispozitivul nu acceptă GPU."), style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = gpu, onCheckedChange = { gpu = it }, enabled = !state.busy)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(w.t("Use indexed textbooks", "Использовать учебники с индексом", "Folosește manualele indexate"))
                    Text(w.t("Search only textbooks you imported and indexed. Excerpts and page citations stay on this device.", "Ищите только в импортированных и проиндексированных учебниках. Фрагменты и ссылки на страницы остаются на устройстве.", "Caută doar în manualele importate și indexate. Fragmentele și paginile citate rămân pe dispozitiv."), style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = useTextbooks, onCheckedChange = { useTextbooks = it }, enabled = !state.busy)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(w.t("Use my study notes", "Использовать мои конспекты", "Folosește notițele mele"))
                    Text(w.t("Add matching excerpts from recent notes to this question. They remain on this device.", "Добавить подходящие фрагменты недавних конспектов к вопросу. Они останутся на устройстве.", "Adaugă la întrebare fragmente relevante din notițele recente. Acestea rămân pe dispozitiv."), style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = useNotes, onCheckedChange = { useNotes = it }, enabled = !state.busy)
            }
        }
        item {
            OutlinedTextField(value = prompt, onValueChange = { if (it.length <= 4000) prompt = it }, label = { Text(w.t("What are you studying?", "Что вы изучаете?", "Ce studiezi?")) }, modifier = Modifier.fillMaxWidth(), enabled = !state.busy, minLines = 3, supportingText = { Text("${prompt.length}/4000") })
        }
        item {
            if (state.busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(if (state.stopping) w.t("Stopping safely…", "Безопасная остановка…", "Se oprește în siguranță…") else if (state.importing) w.t("Importing: ", "Импорт: ", "Se importă: ") + "${state.copiedBytes / 1048576} MB" else w.t("Generating on this device…", "Генерация на устройстве…", "Generare pe dispozitiv…"), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                TextButton(enabled = !state.stopping, onClick = vm::cancel) { Text(w.t("Stop", "Остановить", "Oprește")) }
            } else Button(onClick = { vm.generate(prompt, gpu, useNotes, useTextbooks, lessonContext, lessonSubjectId) }, enabled = state.modelBytes > 0 && prompt.isNotBlank()) { Text(w.t("Ask locally", "Спросить локально", "Întreabă local")) }
        }
        state.problem?.let { problem -> item {
            Text(when (problem) {
                AiProblem.STORAGE -> w.t("Not enough storage. Free space and retry; the previous model is intact.", "Недостаточно места. Освободите память и повторите; прежняя модель сохранена.", "Spațiu insuficient. Eliberează spațiu și reîncearcă; modelul anterior este păstrat.")
                AiProblem.FORMAT -> w.t("This file is incomplete, too large, or not a compatible model file.", "Файл неполный, слишком большой или имеет неподдерживаемый формат.", "Fișierul este incomplet, prea mare sau într-un format incompatibil.")
                AiProblem.IMPORT -> w.t("Could not read or store the file. Choose a local file and try again.", "Не удалось прочитать или сохранить файл. Выберите локальный файл и повторите.", "Fișierul nu a putut fi citit sau salvat. Alege un fișier local și reîncearcă.")
                AiProblem.PROMPT -> w.t("The question exceeds this model's context. Shorten it and retry.", "Вопрос превышает контекст модели. Сократите его и повторите.", "Întrebarea depășește contextul modelului. Scurteaz-o și reîncearcă.")
                AiProblem.MEMORY -> w.t("Not enough memory. Close other apps or import a smaller model.", "Недостаточно оперативной памяти. Закройте другие приложения или импортируйте меньшую модель.", "Memorie insuficientă. Închide alte aplicații sau importă un model mai mic.")
                AiProblem.INFERENCE -> w.t("The model could not run. Check the model format, disable GPU, or try a smaller model.", "Не удалось запустить модель. Проверьте формат, выключите GPU или попробуйте меньшую модель.", "Modelul nu a putut rula. Verifică formatul, dezactivează GPU sau încearcă un model mai mic.")
            }, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        } }
        if (state.sources.isNotEmpty()) item {
            Text(w.t("Study sources used", "Учебные источники", "Surse de studiu folosite"), style = MaterialTheme.typography.titleMedium)
            state.sources.forEachIndexed { index, source ->
                val citationTitle = buildString {
                    append("[${index + 1}] ${source.title}")
                    source.pageNumber?.let { append(" · ${w.t("page", "стр.", "pag.")} $it") }
                }
                if (source.bookId != null && source.pageNumber != null) {
                    TextButton(onClick = { onOpenBook(source.bookId, source.pageNumber) }) { Text(citationTitle) }
                } else Text(citationTitle, style = MaterialTheme.typography.titleSmall)
                Text(source.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
            }
        }
        if (state.retrievalAttempted && !state.busy && state.sources.isEmpty()) item {
            Text(w.t("No relevant study excerpts were added. Try a more specific question.", "Подходящие фрагменты не найдены. Попробуйте более конкретный вопрос.", "Nu au fost găsite fragmente relevante. Încearcă o întrebare mai precisă."), style = MaterialTheme.typography.bodySmall)
        }
        if (state.stopped && !state.busy) item {
            Text(w.t("Stopped. Any response shown may be incomplete.", "Остановлено. Показанный ответ может быть неполным.", "Oprit. Răspunsul afișat poate fi incomplet."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (state.answer.isNotBlank()) item {
            Text(w.t("Model response", "Ответ модели", "Răspunsul modelului"), style = MaterialTheme.typography.titleMedium)
            SelectionContainer { Text(state.answer) }
        }
        item { Text(w.t("Model answers may be wrong. Check calculations and sources. This session stays in memory and is not included in backups.", "Модель может ошибаться. Проверяйте вычисления и источники. Сеанс хранится в памяти и не включается в резервные копии.", "Modelul poate greși. Verifică calculele și sursele. Sesiunea se păstrează în memorie și nu este inclusă în copiile de siguranță."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { Spacer(Modifier.height(80.dp)) }
    }
    if (confirmRemove) AlertDialog(onDismissRequest = { confirmRemove = false }, title = { Text(w.t("Remove local model?", "Удалить локальную модель?", "Ștergi modelul local?")) }, text = { Text(w.t("School data is kept. You can import a model again later.", "Учебные данные сохранятся. Позже можно снова импортировать модель.", "Datele școlare sunt păstrate. Poți importa din nou un model mai târziu.")) }, confirmButton = { TextButton(onClick = { confirmRemove = false; vm.removeModel() }) { Text(w.delete) } }, dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(w.cancel) } })
}

private fun gib(bytes: Long) = String.format(Locale.getDefault(), "%.1f", bytes / 1073741824.0)
