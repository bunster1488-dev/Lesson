package app.lesson.ai

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import app.lesson.data.BookEntity
import app.lesson.data.LessonDatabase
import app.lesson.ui.LessonDialog
import app.lesson.ui.LessonButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LessonTextField
import app.lesson.ui.LocalWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

private data class MathImageSource(val uri: Uri, val isPdf: Boolean)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MathImageInput(startWithCamera: Boolean = false, onRecognized: (String) -> Unit) {
    val words = LocalWords.current
    val context = LocalContext.current.applicationContext
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val ai: AiViewModel = viewModel(key = "lesscalc-vision")
    var open by rememberSaveable { mutableStateOf(startWithCamera) }
    var cameraOpen by rememberSaveable { mutableStateOf(startWithCamera) }
    var permissionPending by rememberSaveable { mutableStateOf(false) }
    var cameraPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var libraryOpen by remember { mutableStateOf(false) }
    var consent by remember { mutableStateOf<RemoteAiPublicConfig?>(null) }
    var source by remember { mutableStateOf<MathImageSource?>(null) }
    var preview by remember { mutableStateOf<MathImagePreview?>(null) }
    var pageIndex by remember { mutableStateOf(0) }
    var pageText by remember { mutableStateOf("1") }
    var crop by remember { mutableStateOf(FullMathCrop) }
    var busy by remember { mutableStateOf(false) }
    var recognitionJob by remember { mutableStateOf<Job?>(null) }
    var reviewed by remember { mutableStateOf<MathImageTranscript?>(null) }
    var expression by rememberSaveable { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }

    fun resetTranscript() {
        reviewed = null
        expression = ""
    }

    fun load(next: MathImageSource, page: Int) {
        if (busy) return
        busy = true
        problem = null
        resetTranscript()
        preview = null
        crop = FullMathCrop
        source = next
        pageIndex = page
        pageText = (page + 1).toString()
        scope.launch {
            try {
                preview = MathImageMedia.load(context, next.uri, page.takeIf { next.isPdf })
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                problem = words.t("Could not open this image or PDF page.", "Не удалось открыть изображение или страницу PDF.", "Imaginea sau pagina PDF nu a putut fi deschisă.")
            } finally {
                busy = false
            }
        }
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) load(MathImageSource(uri, false), 0)
    }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
            load(MathImageSource(uri, mime.equals("application/pdf", true) || uri.lastPathSegment.orEmpty().endsWith(".pdf", true)), 0)
        }
    }
    val requestCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraPermission = granted
        permissionPending = false
    }

    fun askCameraPermission() {
        if (permissionPending) return
        permissionPending = true
        requestCamera.launch(Manifest.permission.CAMERA)
    }

    LaunchedEffect(cameraOpen) {
        if (cameraOpen) {
            cameraPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            if (!cameraPermission) askCameraPermission()
        }
    }

    suspend fun recognize(bitmap: Bitmap, selected: Rect, provider: RemoteAiPublicConfig?) {
        val result = if (provider == null) MathImageMedia.local(context, bitmap, selected)
        else recognizeMathRemotely(context, ai, bitmap, selected, provider, words.language)
        reviewed = result
        expression = result.expression
        if (expression.isBlank()) problem = words.t(
            "No text recognized. Try a tighter crop or enter the expression below.",
            "Текст не распознан. Уточните область обрезки или введите выражение ниже.",
            "Nu s-a recunoscut text. Restrânge decupajul sau introdu expresia mai jos.",
        )
    }

    fun runRecognition(provider: RemoteAiPublicConfig?, work: suspend () -> Unit) {
        if (busy) return
        busy = true
        problem = null
        recognitionJob = scope.launch {
            try {
                work()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                problem = if (provider == null)
                    words.t("Local recognition failed. Enter the expression below.", "Локальное распознавание не удалось. Введите выражение ниже.", "Recunoașterea locală a eșuat. Introdu expresia mai jos.")
                else words.t("Cloud recognition failed. Check your vision model, or use local OCR.",
                    "Облачное распознавание не удалось. Проверьте модель с поддержкой изображений или используйте локальный OCR.",
                    "Recunoașterea cloud a eșuat. Verifică modelul cu suport pentru imagini sau folosește OCR local.")
            } catch (_: LinkageError) {
                problem = words.t("Local OCR is unavailable on this device.", "Локальный OCR недоступен на этом устройстве.", "OCR local nu este disponibil pe acest dispozitiv.")
            } finally {
                busy = false
                recognitionJob = null
            }
        }
    }

    fun scanPreview(provider: RemoteAiPublicConfig?) {
        val bitmap = preview?.bitmap ?: return
        val selected = crop
        runRecognition(provider) { recognize(bitmap, selected, provider) }
    }

    fun close() {
        if (busy) return
        preview = null
        source = null
        consent = null
        problem = null
        open = false
        cameraOpen = false
        resetTranscript()
    }

    LessonTextButton(onClick = { focus.clearFocus(); open = true; cameraOpen = true }, modifier = Modifier.testTag("lesscalc_scan")) {
        Text(words.t("Scan math problem", "Сканировать задачу", "Scanează problema"))
    }
    if (!open) return
    if (cameraOpen) {
        MathCameraCapture(
            permitted = cameraPermission,
            permissionPending = permissionPending,
            onRequestPermission = ::askCameraPermission,
            onClose = { cameraOpen = false },
            onGallery = {
                cameraOpen = false
                gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onPhoto = { bytes, region ->
                cameraOpen = false
                source = null
                preview = null
                crop = region
                resetTranscript()
                runRecognition(null) {
                    val bitmap = MathImageMedia.capture(bytes)
                    preview = MathImagePreview(bitmap)
                    recognize(bitmap, region, null)
                }
            },
        )
        return
    }

    LessonDialog(
        scrollBody = false,
        onDismissRequest = { close() },
        title = { Text(words.t("Scan math problem", "Распознать задачу", "Scanează problema")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    LessonTextButton(enabled = !busy, onClick = { cameraOpen = true }) {
                        Text(words.t("Camera", "Камера", "Cameră"))
                    }
                    LessonTextButton(enabled = !busy, onClick = {
                        gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) { Text(words.t("Gallery", "Галерея", "Galerie")) }
                    LessonTextButton(enabled = !busy, onClick = {
                        files.launch(arrayOf("image/*", "application/pdf"))
                    }) { Text(words.t("File", "Файл", "Fișier")) }
                    LessonTextButton(enabled = !busy, onClick = { libraryOpen = true }) {
                        Text(words.t("PDF from library", "PDF из библиотеки", "PDF din bibliotecă"))
                    }
                }
                val displayed = preview
                if (displayed != null) {
                    if (displayed.pageCount > 0) {
                        val page = pageText.toIntOrNull()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LessonTextField(pageText, { pageText = it.filter(Char::isDigit).take(9) },
                                Modifier.weight(1f), singleLine = true, enabled = !busy,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                label = { Text(words.t("PDF page of ${displayed.pageCount}", "Страница PDF из ${displayed.pageCount}", "Pagina PDF din ${displayed.pageCount}")) })
                            LessonTextButton(enabled = !busy && page != null && page in 1..displayed.pageCount && page != pageIndex + 1,
                                onClick = { source?.let { load(it, pageText.toInt() - 1) } }) {
                                Text(words.t("Go to page", "Перейти", "Mergi la pagină"))
                            }
                        }
                    }
                    Text(words.t("Drag around the expression to select it.", "Обведите выражение пальцем, чтобы выбрать область.", "Trasează un dreptunghi în jurul expresiei ca să o selectezi."),
                        style = MaterialTheme.typography.bodySmall)
                    MathCropPreview(displayed.bitmap, crop, !busy) { if (it != crop) { crop = it; resetTranscript() } }
                    LessonTextButton(enabled = !busy && crop != FullMathCrop, onClick = { crop = FullMathCrop; resetTranscript() }) {
                        Text(words.t("Reset crop", "Сбросить обрезку", "Resetează decupajul"))
                    }
                    LessonTextButton(enabled = !busy, onClick = { scanPreview(null) }) {
                        Text(words.t("Recognize on device", "Распознать на устройстве", "Recunoaște pe dispozitiv"))
                    }
                    LessonTextButton(enabled = !busy, onClick = {
                        consent = RemoteAiConfigStore.loadPublic(context).takeIf { RemoteAiConfigStore.isEnabled(context) }
                        if (consent == null) problem = words.t("Enable a vision-capable provider in AI settings.", "Включите провайдер с поддержкой изображений в настройках ИИ.", "Activează un furnizor cu suport pentru imagini în setările AI.")
                    }) { Text(words.t("Recognize with cloud AI", "Распознать облачным ИИ", "Recunoaște cu AI în cloud")) }
                }
                if (busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    recognitionJob?.takeIf { it.isActive }?.let { operation ->
                        LessonTextButton(onClick = { operation.cancel() }) { Text(words.cancel) }
                    }
                }
                problem?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error) }
                if (displayed != null || expression.isNotBlank()) {
                    if ("[?]" in expression) {
                        Text(words.t("Check the image and replace each [?] before continuing.",
                            "Сверьтесь с изображением и замените все [?], чтобы продолжить.",
                            "Compară cu imaginea și înlocuiește fiecare [?] înainte de a continua."),
                            color = MaterialTheme.colorScheme.tertiary)
                    } else if (reviewed?.uncertain == true) {
                        Text(words.t("Some symbols are uncertain. Compare with the image.", "Некоторые символы неясны. Сверьте их с изображением.", "Unele simboluri sunt incerte. Compară cu imaginea."),
                            color = MaterialTheme.colorScheme.tertiary)
                    }
                    LessonTextField(expression, { expression = it.take(MaxMathTranscript) }, Modifier.fillMaxWidth(),
                        enabled = !busy, maxLines = 6, label = { Text(words.t("Review and correct the transcription", "Проверьте и исправьте распознанный текст", "Verifică și corectează transcrierea")) })
                    reviewed?.latex?.takeIf { it.isNotBlank() }?.let {
                        Text("LaTeX · $it", style = MaterialTheme.typography.bodySmall)
                    }
                    reviewed?.alternatives?.takeIf { it.isNotEmpty() }?.let { alternatives ->
                        Text(words.t("Possible readings", "Варианты распознавания", "Variante posibile"), style = MaterialTheme.typography.labelMedium)
                        alternatives.forEach { variant ->
                            LessonTextButton(enabled = !busy, onClick = { expression = variant.take(MaxMathTranscript) }) {
                                Text(variant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            LessonButton(enabled = !busy && expression.isNotBlank() && "[?]" !in expression,
                onClick = { val confirmed = expression.trim(); close(); onRecognized(confirmed) }) {
                Text(words.t("Solve", "Решить", "Rezolvă"))
            }
        },
        dismissButton = {
            LessonTextButton(enabled = !busy, onClick = { close() }) {
                Text(words.t("Close", "Закрыть", "Închide"))
            }
        },
    )

    if (libraryOpen) MathLibraryPicker(context, onDismiss = { libraryOpen = false }) { book ->
        libraryOpen = false
        load(MathImageSource(Uri.parse(book.uri), true), 0)
    }
    consent?.let { provider ->
        val host = Uri.parse(provider.endpoint).host.orEmpty()
        LessonDialog(
            onDismissRequest = { consent = null },
            title = { Text(words.t("Send selected image region?", "Отправить выбранную область?", "Trimiți zona selectată?")) },
            text = {
                Text(words.t(
                    "This sends the selected image region to $host using ${provider.model}.",
                    "Выбранная область будет отправлена на $host для обработки моделью ${provider.model}.",
                    "Zona selectată va fi trimisă la $host pentru modelul ${provider.model}.",
                ))
            },
            confirmButton = {
                LessonButton(onClick = { consent = null; scanPreview(provider) }) {
                    Text(words.t("Send image region", "Отправить область", "Trimite zona"))
                }
            },
            dismissButton = {
                LessonTextButton(onClick = { consent = null }) {
                    Text(words.t("Cancel", "Отмена", "Anulează"))
                }
            },
        )
    }
}

@Composable
private fun MathLibraryPicker(context: Context, onDismiss: () -> Unit, onChoose: (BookEntity) -> Unit) {
    val words = LocalWords.current
    val books by remember(context) { LessonDatabase.get(context).dao().observeBooks() }.collectAsState(initial = null)
    val pdfs = books?.filter { it.mimeType.equals("application/pdf", true) || it.title.endsWith(".pdf", true) }
    LessonDialog(
        scrollBody = false,
        onDismissRequest = onDismiss,
        title = { Text(words.t("Choose a library PDF", "Выберите PDF из библиотеки", "Alege un PDF din bibliotecă")) },
        text = {
            when {
                pdfs == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                pdfs.isEmpty() -> Text(words.t("No PDFs in the library.", "В библиотеке нет PDF.", "Biblioteca nu conține fișiere PDF."))
                else -> LazyColumn(Modifier.heightIn(max = 330.dp)) {
                    items(pdfs, key = BookEntity::id) { book ->
                        LessonTextButton(onClick = { onChoose(book) }) {
                            Text(book.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = { LessonTextButton(onClick = onDismiss) { Text(words.t("Close", "Закрыть", "Închide")) } },
    )
}

@Composable
private fun MathCropPreview(bitmap: Bitmap, selection: Rect, enabled: Boolean, onSelect: (Rect) -> Unit) {
    val words = LocalWords.current
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val imageRatio = bitmap.width.toFloat() / bitmap.height
        val imageWidth = minOf(maxWidth, 290.dp * imageRatio)
        val drag = if (enabled) Modifier.pointerInput(bitmap) {
            var start = Offset.Zero
            detectDragGestures(
                onDragStart = { start = it },
                onDrag = { change, _ ->
                    change.consume()
                    val end = change.position
                    if (abs(end.x - start.x) >= 10.dp.toPx() && abs(end.y - start.y) >= 10.dp.toPx()) {
                        val left = (minOf(start.x, end.x) / size.width).coerceIn(0f, 1f)
                        val top = (minOf(start.y, end.y) / size.height).coerceIn(0f, 1f)
                        val right = (maxOf(start.x, end.x) / size.width).coerceIn(0f, 1f)
                        val bottom = (maxOf(start.y, end.y) / size.height).coerceIn(0f, 1f)
                        if (right > left && bottom > top) onSelect(Rect(left, top, right, bottom))
                    }
                },
            )
        } else Modifier
        Image(
            bitmap = remember(bitmap) { bitmap.asImageBitmap() },
            contentDescription = words.t("Math problem image", "Изображение задачи", "Imaginea problemei"),
            modifier = Modifier.width(imageWidth).height(imageWidth / imageRatio).then(drag),
            contentScale = ContentScale.FillBounds,
        )
        if (selection != FullMathCrop) {
            val stroke = MaterialTheme.colorScheme.primary
            Canvas(Modifier.width(imageWidth).height(imageWidth / imageRatio)) {
                val left = selection.left * size.width
                val top = selection.top * size.height
                val right = selection.right * size.width
                val bottom = selection.bottom * size.height
                val shade = Color.Black.copy(alpha = 0.55f)
                drawRect(shade, Offset.Zero, Size(size.width, top))
                drawRect(shade, Offset(0f, bottom), Size(size.width, size.height - bottom))
                drawRect(shade, Offset(0f, top), Size(left, bottom - top))
                drawRect(shade, Offset(right, top), Size(size.width - right, bottom - top))
                drawRect(stroke, Offset(left, top), Size(right - left, bottom - top), style = Stroke(2.dp.toPx()))
            }
        }
    }
}

private suspend fun recognizeMathRemotely(
    context: Context,
    ai: AiViewModel,
    bitmap: Bitmap,
    crop: Rect,
    provider: RemoteAiPublicConfig,
    language: String,
): MathImageTranscript {
    val response = AtomicReference<AiBlockContent.Recognition?>()
    var file: File? = null
    var started = false
    try {
        val attachment = withContext(Dispatchers.IO) {
            val output = File.createTempFile("math-vision-", ".jpg", MathImageMedia.captureDirectory(context))
            file = output
            MathImageMedia.writeCrop(bitmap, crop, output)
            AiChatAttachment(MathImageMedia.fileUri(context, output).toString(), "math-crop.jpg", "image/jpeg")
        }
        check(RemoteAiConfigStore.loadPublic(context) == provider)
        ai.refreshChatProvider()
        check(ai.state.value.remoteConfigured && ai.state.value.remoteEnabled && !ai.state.value.busy)
        ai.generate(
            prompt = "Transcribe the selected math problem.",
            gpu = false,
            allowRemote = true,
            requireRemote = true,
            attachments = listOf(attachment),
            context = AiStudyContext(language = language),
            mode = AiMode.MATH_RECOGNITION,
            saveStructured = { result ->
                response.set(result.blocks.mapNotNull { it.content as? AiBlockContent.Recognition }.singleOrNull())
            },
        )
        started = true
        val finished = ai.state.first { !it.busy }
        check(finished.phase == AiSessionPhase.COMPLETED)
        val recognition = checkNotNull(response.get())
        return MathImageTranscript(recognition.expression, recognition.latex, recognition.alternatives, recognition.uncertain)
    } catch (cancel: CancellationException) {
        if (started) ai.cancel()
        throw cancel
    } finally {
        withContext(NonCancellable) {
            if (started) ai.state.first { !it.busy }
            withContext(Dispatchers.IO) { file?.delete() }
        }
    }
}
