package app.lesson.diary

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.lesson.ui.LocalWords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable fun DiaryScanScreen(onBack: () -> Unit, onAnalyze: (String) -> Unit) {
    val context = LocalContext.current
    val w = LocalWords.current
    val scope = rememberCoroutineScope()
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var result by remember { mutableStateOf<DiaryOcrResult?>(null) }
    var text by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            busy = true; problem = null; result = null
            try {
                val decoded = withContext(Dispatchers.IO) { decodeBounded(context, uri) }
                bitmap = decoded
                val ocr = DiaryOcr.recognize(context, decoded)
                result = ocr
                text = DiaryOcr.merge(ocr.cyrillic, ocr.latin)
            } catch (_: Exception) { problem = w.t("Could not read this image. Try a clearer, evenly lit photo.", "Не удалось распознать снимок. Попробуйте более чёткое фото при ровном освещении.", "Imaginea nu a putut fi citită. Încearcă o fotografie mai clară și iluminată uniform.") }
            finally { busy = false }
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { captured ->
        if (captured != null) scope.launch {
            bitmap = captured; busy = true; problem = null; result = null
            try {
                val ocr = DiaryOcr.recognize(context, captured)
                result = ocr
                text = DiaryOcr.merge(ocr.cyrillic, ocr.latin)
            } catch (_: Exception) { problem = w.t("Could not recognize the photo. Try importing a higher-resolution image.", "Не удалось распознать снимок. Попробуйте импортировать фото в более высоком разрешении.", "Fotografia nu a putut fi recunoscută. Încearcă o imagine cu rezoluție mai mare.") }
            finally { busy = false }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(w.t("Scan school diary", "Сканировать дневник", "Scanează agenda școlară"), style = MaterialTheme.typography.headlineSmall)
        Text(w.t("Runs on this phone: text regions are read by two independent models, then combined for review.", "Распознавание выполняется на телефоне: два независимых распознавателя читают строки, затем объединяют результат для проверки.", "Rulează pe telefon: două modele independente citesc textul, apoi combină rezultatul pentru verificare."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(w.t("Automatic record creation also needs a compatible local AI model in AI Engine. If none is installed, the scan waits while you add one. For small handwriting, choose the original full-resolution photo.", "Для автоматического создания записей нужна совместимая локальная модель в AI Engine. Если её ещё нет, скан подождёт, пока вы добавите модель. Для мелкого почерка выбирайте исходное фото в полном разрешении.", "Crearea automată necesită și un model AI local compatibil. Dacă lipsește, scanarea așteaptă instalarea lui. Pentru scris mic, alege fotografia originală la rezoluție completă."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilledTonalButton(onClick = { camera.launch(null) }, enabled = !busy) { Icon(Icons.Outlined.CameraAlt, null); Spacer(Modifier.width(8.dp)); Text(w.t("Take photo", "Сфотографировать", "Fotografiază")) }
            OutlinedButton(onClick = { photo.launch("image/*") }, enabled = !busy) { Icon(Icons.Outlined.Image, null); Spacer(Modifier.width(8.dp)); Text(w.t("Choose image", "Выбрать фото", "Alege imaginea")) }
        }
        if (busy) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(w.t("Loading local OCR models and reading lines…", "Загрузка локальных OCR-моделей и распознавание строк…", "Se încarcă modelele OCR locale și se citesc rândurile…"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        result?.let { ocr ->
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("PP-OCRv6 · ${ocr.elapsedMs} ms", style = MaterialTheme.typography.titleMedium)
                    Text(w.t("Low-confidence text is marked [?]. Review every line before using it.", "Строки с низкой уверенностью помечены [?]. Проверьте их перед использованием.", "Textul cu încredere scăzută este marcat [?]. Verifică fiecare rând."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(w.t("Cyrillic model", "Кириллическая модель", "Model chirilic") + " · ${ocr.cyrillic.size}", style = MaterialTheme.typography.labelLarge)
                    Text(ocr.cyrillic.joinToString("\n") { "${(it.confidence * 100).toInt()}%  ${it.text}" }.ifBlank { "—" }, style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(w.t("Latin model", "Латинская модель", "Model latin") + " · ${ocr.latin.size}", style = MaterialTheme.typography.labelLarge)
                    Text(ocr.latin.joinToString("\n") { "${(it.confidence * 100).toInt()}%  ${it.text}" }.ifBlank { "—" }, style = MaterialTheme.typography.bodySmall)
                }
            }
            OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(), minLines = 5, label = { Text(w.t("Review and correct recognized text", "Проверьте и исправьте распознанный текст", "Verifică și corectează textul recunoscut")) })
            Button(onClick = { onAnalyze(text) }, enabled = text.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth()) {
                Text(w.t("Create diary records automatically", "Автоматически создать записи", "Creează automat înregistrări"))
            }
            Text(w.t("AI suggestions are not saved automatically. Check the proposed dates, subjects, timetable, homework and grades before adding them.", "Предложения ИИ не сохраняются автоматически. Проверьте даты, предметы, расписание, задания и оценки перед добавлением.", "Sugestiile AI nu sunt salvate automat. Verifică datele, disciplinele, orarul, temele și notele înainte de a le adăuga."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = onBack) { Text(w.t("Back", "Назад", "Înapoi")) }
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
