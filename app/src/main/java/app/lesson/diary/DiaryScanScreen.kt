package app.lesson.diary

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.Alignment
import app.lesson.ui.LessonButton
import app.lesson.ui.LessonOutlinedButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LocalWords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

enum class DiaryScanPurpose { DIARY, SCHEDULE_CHANGES }

@Composable fun DiaryScanScreen(onBack: () -> Unit, onAnalyze: (String) -> Unit, purpose: DiaryScanPurpose = DiaryScanPurpose.DIARY) {
    val context = LocalContext.current
    val w = LocalWords.current
    val scope = rememberCoroutineScope()
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var result by remember { mutableStateOf<DiaryOcrResult?>(null) }
    var text by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var hasCloudKey by remember { mutableStateOf(CloudVisionOcr.hasKey(context)) }
    var cloudKeyInput by remember { mutableStateOf("") }
    var cloudOcrEnabled by rememberSaveable { mutableStateOf(false) }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }

    suspend fun scan(bitmap: Bitmap) {
        val ocr = if (cloudOcrEnabled) {
            check(hasCloudKey && CloudVisionOcr.hasKey(context)) { "Сохраните ключ Cloud Vision и включите облачное распознавание." }
            CloudVisionOcr.recognize(context, bitmap)
        } else DiaryOcr.recognize(context, bitmap)
        result = ocr
        text = DiaryOcr.merge(ocr.cyrillic, ocr.latin)
    }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            busy = true; problem = null; result = null
            try {
                val decoded = withContext(Dispatchers.IO) { decodeBounded(context, uri) }
                bitmap = decoded
                scan(decoded)
            } catch (e: Exception) { problem = e.message ?: w.t("Could not read this image. Try a clearer, evenly lit photo.", "Не удалось распознать снимок. Попробуйте более чёткое фото при ровном освещении.", "Imaginea nu a putut fi citită. Încearcă o fotografie mai clară și iluminată uniform.") }
            finally { busy = false }
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
        val uri = cameraUri
        if (captured && uri != null) scope.launch {
            busy = true; problem = null; result = null
            try {
                val decoded = withContext(Dispatchers.IO) { decodeBounded(context, uri) }
                bitmap = decoded
                scan(decoded)
            } catch (e: Exception) { problem = e.message ?: w.t("Could not recognize the photo. Try importing a higher-resolution image.", "Не удалось распознать снимок. Попробуйте импортировать фото в более высоком разрешении.", "Fotografia nu a putut fi recunoscută. Încearcă o imagine cu rezoluție mai mare.") }
            finally {
                withContext(Dispatchers.IO) { runCatching { context.contentResolver.delete(uri, null, null) } }
                cameraUri = null
                busy = false
            }
        } else if (uri != null) {
            runCatching { context.contentResolver.delete(uri, null, null) }
            cameraUri = null
        }
    }
    fun takeFullResolutionPhoto() {
        runCatching {
            val directory = File(context.cacheDir, "diary-captures").apply { mkdirs() }
            val file = File.createTempFile("lesson-diary-${UUID.randomUUID()}-", ".jpg", directory)
            val outputUri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            cameraUri = outputUri
            camera.launch(outputUri)
        }.onFailure { problem = w.t("No camera app is available.", "Не удалось открыть камеру.", "Nu este disponibilă nicio aplicație pentru cameră.") }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(if(purpose==DiaryScanPurpose.DIARY)w.t("Scan school diary", "Сканировать дневник", "Scanează agenda școlară") else w.t("Scan substitution notice", "Сканировать расписание замен", "Scanează avizul de înlocuiri"), style = MaterialTheme.typography.headlineSmall)
        Text(if(purpose==DiaryScanPurpose.DIARY)w.t("Choose cloud recognition for handwritten pages, or keep local OCR for offline use.", "Для рукописных страниц включите облачное распознавание; локальный OCR остаётся доступен офлайн.", "Alege recunoașterea cloud pentru scrisul de mână sau păstrează OCR local offline.") else w.t("Recognized rows become editable suggestions. Check the class, date and lesson number before saving.", "Распознанные строки станут черновиками. Проверьте класс, дату и номер урока перед сохранением.", "Rândurile recunoscute devin sugestii editabile. Verifică clasa, data și numărul lecției înainte de salvare."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(w.t("Cloud Vision handwriting OCR", "Облачный OCR почерка", "OCR cloud pentru scris de mână"), style = MaterialTheme.typography.titleMedium)
                Text(w.t("Google Cloud Vision has 1,000 free OCR units per project each month. Lesson caps this device at 900 scans. Russian handwriting is experimental, so review every result. A Google Cloud project and API key are required.", "Google Cloud Vision даёт 1 000 бесплатных OCR-запросов на проект в месяц. Lesson ограничивает этот телефон 900 сканами. Кириллический рукописный OCR экспериментальный — проверяйте результат. Нужны проект Google Cloud и API-ключ.", "Google Cloud Vision oferă 1.000 unități OCR gratuite lunar per proiect. Lesson limitează dispozitivul la 900 scanări. Scrisul chirilic este experimental; verifică rezultatele. Este necesar un proiect Google Cloud și o cheie API."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!hasCloudKey || cloudKeyInput.isNotBlank()) {
                    OutlinedTextField(value = cloudKeyInput, onValueChange = { cloudKeyInput = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text(w.t("Google Cloud API key", "Ключ API Google Cloud", "Cheie API Google Cloud")) }, visualTransformation = PasswordVisualTransformation(), supportingText = { Text(if (hasCloudKey) w.t("Enter a new key to replace the saved key.", "Введите новый ключ, чтобы заменить сохранённый.", "Introdu o cheie nouă pentru a o înlocui pe cea salvată.") else w.t("Encrypted with Android Keystore on this device.", "Ключ будет зашифрован Android Keystore на этом телефоне.", "Cheia va fi criptată local cu Android Keystore.")) })
                } else Text(w.t("API key is saved securely on this phone.", "API-ключ сохранён в защищённом хранилище телефона.", "Cheia API este salvată securizat pe acest telefon."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (cloudKeyInput.isNotBlank()) LessonButton(onClick = {
                        runCatching { CloudVisionOcr.saveKey(context, cloudKeyInput); cloudKeyInput = ""; hasCloudKey = true; problem = null }
                            .onFailure { problem = it.message ?: "Не удалось сохранить ключ." }
                    }) { Text(w.t("Save key", "Сохранить ключ", "Salvează cheia")) }
                    if (hasCloudKey) LessonTextButton(onClick = { CloudVisionOcr.clearKey(context); hasCloudKey = false; cloudOcrEnabled = false }) { Text(w.t("Remove key", "Удалить ключ", "Elimină cheia")) }
                    LessonTextButton(onClick = { runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse("https://console.cloud.google.com/apis/library/vision.googleapis.com"))) } }) { Text(w.t("Get API key", "Получить ключ", "Obține cheia")) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(w.t("Send this diary photo to Google", "Отправить фото дневника в Google", "Trimite fotografia agendei la Google"))
                        Text(w.t("Off until enabled; a photo is sent only after you choose it.", "Выключено, пока вы не включите; фото отправится только после выбора.", "Dezactivat până îl activezi; fotografia se trimite numai după alegere."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = cloudOcrEnabled, onCheckedChange = { cloudOcrEnabled = it }, enabled = hasCloudKey)
                }
                if (hasCloudKey) Text(w.t("This device: ${CloudVisionOcr.monthlyUsage(context)}/900 scans this month.", "Этот телефон: ${CloudVisionOcr.monthlyUsage(context)}/900 сканов в этом месяце.", "Acest dispozitiv: ${CloudVisionOcr.monthlyUsage(context)}/900 scanări luna aceasta."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LessonOutlinedButton(onClick = ::takeFullResolutionPhoto, enabled = !busy) { Icon(Icons.Outlined.CameraAlt, null); Spacer(Modifier.width(8.dp)); Text(w.t("Take photo", "Сфотографировать", "Fotografiază")) }
            LessonOutlinedButton(onClick = { photo.launch("image/*") }, enabled = !busy) { Icon(Icons.Outlined.Image, null); Spacer(Modifier.width(8.dp)); Text(w.t("Choose image", "Выбрать фото", "Alege imaginea")) }
        }
        if (busy) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(if (cloudOcrEnabled) w.t("Sending the selected page securely over HTTPS for handwriting recognition…", "Передаём выбранную страницу по HTTPS для распознавания почерка…", "Pagina aleasă este trimisă prin HTTPS pentru recunoașterea scrisului…") else w.t("Loading local OCR models and reading lines…", "Загрузка локальных OCR-моделей и распознавание строк…", "Se încarcă modelele OCR locale și se citesc rândurile…"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        result?.let { ocr ->
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${ocr.source} · ${ocr.elapsedMs} ms", style = MaterialTheme.typography.titleMedium)
                    Text(w.t("Low-confidence text is marked [?]. Review every line before using it.", "Строки с низкой уверенностью помечены [?]. Проверьте их перед использованием.", "Textul cu încredere scăzută este marcat [?]. Verifică fiecare rând."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (ocr.source.startsWith("Google Cloud Vision")) {
                        Text(w.t("Cloud OCR result", "Облачный результат OCR", "Rezultat OCR cloud"), style = MaterialTheme.typography.labelLarge)
                        Text(ocr.cyrillic.joinToString("\n") { "${(it.confidence * 100).toInt()}%  ${it.text}" }.ifBlank { "—" }, style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text(w.t("Cyrillic model", "Кириллическая модель", "Model chirilic") + " · ${ocr.cyrillic.size}", style = MaterialTheme.typography.labelLarge)
                        Text(ocr.cyrillic.joinToString("\n") { "${(it.confidence * 100).toInt()}%  ${it.text}" }.ifBlank { "—" }, style = MaterialTheme.typography.bodySmall)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(w.t("Latin model", "Латинская модель", "Model latin") + " · ${ocr.latin.size}", style = MaterialTheme.typography.labelLarge)
                        Text(ocr.latin.joinToString("\n") { "${(it.confidence * 100).toInt()}%  ${it.text}" }.ifBlank { "—" }, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(), minLines = 5, label = { Text(w.t("Review and correct recognized text", "Проверьте и исправьте распознанный текст", "Verifică și corectează textul recunoscut")) })
            LessonButton(onClick = { onAnalyze(text) }, enabled = text.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth()) {
                Text(if(purpose==DiaryScanPurpose.DIARY)w.t("Create diary records automatically", "Автоматически создать записи", "Creează automat înregistrări") else w.t("Review substitution suggestions", "Проверить черновики замен", "Verifică sugestiile de înlocuire"))
            }
            Text(if(purpose==DiaryScanPurpose.DIARY)w.t("AI suggestions are not saved automatically. Check the proposed dates, subjects, timetable, homework and grades before adding them.", "Предложения ИИ не сохраняются автоматически. Проверьте даты, предметы, расписание, задания и оценки перед добавлением.", "Sugestiile AI nu sunt salvate automat. Verifică datele, disciplinele, orarul, temele și notele înainte de a le adăuga.") else w.t("OCR is only a starting point. Nothing is written to your timetable until you review and save each suggestion.", "OCR — только черновик. В расписание ничего не попадёт, пока вы не проверите и не сохраните замену.", "OCR este doar un punct de pornire. Orarul nu se schimbă până nu verifici și salvezi fiecare sugestie."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LessonTextButton(onClick = onBack) { Text(w.t("Back", "Назад", "Înapoi")) }
    }
}

private fun decodeBounded(context: android.content.Context, uri: Uri): Bitmap {
    val maxSide = 2200
    if (Build.VERSION.SDK_INT >= 28) {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = minOf(1f, maxSide.toFloat() / maxOf(info.size.width, info.size.height))
            decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
        }
    }
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: error("No stream")
    var sample = 1
    while (maxOf(options.outWidth, options.outHeight) / sample > maxSide) sample *= 2
    val image = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: error("Decode failed")
    val orientation = context.contentResolver.openInputStream(uri)?.use { androidx.exifinterface.media.ExifInterface(it).getAttributeInt(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION, androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL) } ?: 1
    val matrix = android.graphics.Matrix().apply { when (orientation) { 3 -> postRotate(180f); 6 -> postRotate(90f); 8 -> postRotate(270f) } }
    return if (orientation == 1) image else Bitmap.createBitmap(image, 0, 0, image.width, image.height, matrix, true).also { image.recycle() }
}
