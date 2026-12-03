package app.lesson.diary

import app.lesson.ui.LessonTextField
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import app.lesson.ai.RemoteAiConfigStore
import app.lesson.ai.RemoteAiHttpException
import app.lesson.ui.LocalLessonReducedMotion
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
private enum class ScanMode { LOCAL, GOOGLE, PROVIDER }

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
    var mode by rememberSaveable { mutableStateOf(ScanMode.LOCAL) }
    val reduced = LocalLessonReducedMotion.current
    var savedProvider by remember { mutableStateOf(RemoteAiConfigStore.loadPublic(context)) }
    var endpoint by rememberSaveable { mutableStateOf(savedProvider?.endpoint ?: "https://openrouter.ai/api/v1") }
    var visionModel by rememberSaveable { mutableStateOf(savedProvider?.model.orEmpty()) }
    var selectedProviderName by rememberSaveable { mutableStateOf("") }
    var providerMenuOpen by remember { mutableStateOf(false) }
    var namedProviders by remember { mutableStateOf(RemoteAiConfigStore.namedProviders(context)) }
    var providerKey by remember { mutableStateOf("") }
    var connecting by remember { mutableStateOf(false) }
    var connectionError by remember { mutableStateOf(false) }
    var connectionMessage by remember { mutableStateOf<String?>(null) }
    val configured = when (mode) {
        ScanMode.LOCAL -> true
        ScanMode.GOOGLE -> hasCloudKey
        ScanMode.PROVIDER -> savedProvider?.let {
            if (selectedProviderName.isNotBlank()) namedProviders.any { profile -> profile.name == selectedProviderName } && providerKey.isBlank()
            else endpoint.trim().trimEnd('/') == it.endpoint && visionModel.trim() == it.model && providerKey.isBlank()
        } == true || selectedProviderName.isNotBlank() && namedProviders.any { it.name == selectedProviderName } && providerKey.isBlank()
    }

    suspend fun verifyProvider() {
        val saved = selectedProviderName.takeIf(String::isNotBlank)?.let { RemoteAiConfigStore.loadNamed(context, it) }
            ?: RemoteAiConfigStore.load(context)
        val key = providerKey.ifBlank {
            saved?.apiKey?.takeIf { saved.endpoint.equals(endpoint.trim().trimEnd('/'), ignoreCase = false) }.orEmpty()
        }
        val config = RemoteAiConfigStore.validate(endpoint, visionModel, key)
        RemoteDiaryOcr.checkConnection(config)
        withContext(Dispatchers.IO) {
            if (selectedProviderName.isNotBlank()) RemoteAiConfigStore.saveNamed(context, selectedProviderName, config.endpoint, config.model, config.apiKey)
            else RemoteAiConfigStore.save(context, config.endpoint, config.model, config.apiKey)
        }
        savedProvider = RemoteAiConfigStore.loadPublic(context)
        namedProviders = RemoteAiConfigStore.namedProviders(context)
        providerKey = ""
    }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }

    suspend fun scan(bitmap: Bitmap) {
        val ocr = when (mode) {
            ScanMode.LOCAL -> DiaryOcr.recognize(context, bitmap)
            ScanMode.GOOGLE -> CloudVisionOcr.recognize(context, bitmap)
            ScanMode.PROVIDER -> {
                val config = selectedProviderName.takeIf(String::isNotBlank)?.let { RemoteAiConfigStore.loadNamed(context, it) }
                    ?: RemoteAiConfigStore.load(context)
                    ?: error("Сначала проверьте и сохраните подключение.")
                try {
                    RemoteDiaryOcr.recognize(config, bitmap)
                } catch (http: RemoteAiHttpException) {
                    error(w.t("Vision API error ${http.status}. Check the key, model and quota.", "Ошибка Vision API ${http.status}. Проверьте ключ, модель и квоту.", "Eroare Vision API ${http.status}. Verifică cheia, modelul și cota."))
                }
            }
        }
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
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (e: Exception) { problem = e.message ?: w.t("Could not read this image. Try a clearer, evenly lit photo.", "Не удалось распознать снимок. Попробуйте более чёткое фото при ровном освещении.", "Imaginea nu a putut fi citită. Încearcă o fotografie mai clară și iluminată uniform.") }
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
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (e: Exception) { problem = e.message ?: w.t("Could not recognize the photo. Try importing a higher-resolution image.", "Не удалось распознать снимок. Попробуйте импортировать фото в более высоком разрешении.", "Fotografia nu a putut fi recunoscută. Încearcă o imagine cu rezoluție mai mare.") }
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
        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val sources = listOf(
                w.t("Local OCR", "Локальный OCR", "OCR local"),
                "Google Cloud API",
                w.t("Third-party API provider", "Сторонний API-провайдер", "Furnizor API extern"),
            )
            ScanMode.entries.forEach { choice ->
                val selected = choice == mode
                val textColor by animateColorAsState(
                    if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                    tween(if (reduced) 100 else 180), label = "scan-source-ink",
                )
                val fill by animateColorAsState(
                    if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    tween(if (reduced) 100 else 180), label = "scan-source-fill",
                )
                Surface(shape = MaterialTheme.shapes.medium, color = fill) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(selected, enabled = !busy && !connecting, role = Role.RadioButton) { mode = choice; problem = null }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected, onClick = null, enabled = !busy && !connecting)
                        Text(sources[choice.ordinal], Modifier.padding(start = 8.dp), color = textColor)
                    }
                }
            }
        }
        Crossfade(mode, animationSpec = tween(if (reduced) 110 else 180), label = "scan-source-fields") { source ->
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (source) {
                    ScanMode.LOCAL -> Text(w.t("Photos stay on this phone.", "Фотографии остаются на телефоне.", "Fotografiile rămân pe telefon."), style = MaterialTheme.typography.bodySmall)
                    ScanMode.GOOGLE -> {
                        Text(w.t("Use your Google Cloud Vision key.", "Укажите ключ Google Cloud Vision.", "Folosește cheia Google Cloud Vision."), style = MaterialTheme.typography.bodySmall)
                if (!hasCloudKey || cloudKeyInput.isNotBlank()) {
                    LessonTextField(value = cloudKeyInput, onValueChange = { cloudKeyInput = it }, modifier = Modifier.fillMaxWidth(), enabled = !busy, singleLine = true, label = { Text(w.t("Google Cloud API key", "Ключ API Google Cloud", "Cheie API Google Cloud")) }, visualTransformation = PasswordVisualTransformation(), supportingText = { Text(if (hasCloudKey) w.t("Enter a new key to replace the saved key.", "Введите новый ключ, чтобы заменить сохранённый.", "Introdu o cheie nouă pentru a o înlocui pe cea salvată.") else w.t("Encrypted with Android Keystore on this device.", "Ключ будет зашифрован Android Keystore на этом телефоне.", "Cheia va fi criptată local cu Android Keystore.")) })
                } else Text(w.t("API key is saved securely on this phone.", "API-ключ сохранён в защищённом хранилище телефона.", "Cheia API este salvată securizat pe acest telefon."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (cloudKeyInput.isNotBlank()) LessonButton(onClick = {
                        runCatching { CloudVisionOcr.saveKey(context, cloudKeyInput); cloudKeyInput = ""; hasCloudKey = true; problem = null }
                            .onFailure { problem = it.message ?: "Не удалось сохранить ключ." }
                    }) { Text(w.t("Save key", "Сохранить ключ", "Salvează cheia")) }
                    if (hasCloudKey) LessonTextButton(onClick = { CloudVisionOcr.clearKey(context); hasCloudKey = false }) { Text(w.t("Remove key", "Удалить ключ", "Elimină cheia")) }
                    LessonTextButton(onClick = { runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse("https://console.cloud.google.com/apis/library/vision.googleapis.com"))) } }) { Text(w.t("Get API key", "Получить ключ", "Obține cheia")) }
                }

                        if (hasCloudKey) Text(w.t(
                            "Selected photos are sent to Google. This month: ${CloudVisionOcr.monthlyUsage(context)}/900.",
                            "Выбранные фото отправляются в Google. За месяц: ${CloudVisionOcr.monthlyUsage(context)}/900.",
                            "Fotografiile selectate sunt trimise la Google. Luna aceasta: ${CloudVisionOcr.monthlyUsage(context)}/900.",
                        ), style = MaterialTheme.typography.bodySmall)
                    }
                    ScanMode.PROVIDER -> {
                        val editable = !busy && !connecting
                        Text(w.t(
                            "Use a vision model with an OpenAI-compatible API. The connection check sends a test image. Scans go to the saved provider.",
                            "Нужна модель с поддержкой изображений и API, совместимым с OpenAI. Проверка отправляет тестовую картинку. Фото при сканировании получит сохранённый провайдер.",
                            "Alege un model cu suport pentru imagini și API compatibil OpenAI. Verificarea trimite o imagine de test.",
                        ), style = MaterialTheme.typography.bodySmall)
                        Box {
                            OutlinedButton(onClick = { namedProviders = RemoteAiConfigStore.namedProviders(context); providerMenuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(if (selectedProviderName.isBlank()) w.t("Use active AI provider", "Использовать активный AI-провайдер", "Folosește furnizorul AI activ") else selectedProviderName)
                            }
                            DropdownMenu(expanded = providerMenuOpen, onDismissRequest = { providerMenuOpen = false }) {
                                DropdownMenuItem(text = { Text(w.t("Active AI provider", "Активный AI-провайдер", "Furnizor AI activ")) }, onClick = {
                                    selectedProviderName = ""
                                    savedProvider = RemoteAiConfigStore.loadPublic(context)
                                    endpoint = savedProvider?.endpoint.orEmpty()
                                    visionModel = savedProvider?.model.orEmpty()
                                    providerKey = ""
                                    providerMenuOpen = false
                                })
                                namedProviders.forEach { profile -> DropdownMenuItem(text = { Text("${profile.name} · ${profile.model}") }, onClick = {
                                    selectedProviderName = profile.name
                                    endpoint = profile.endpoint
                                    visionModel = profile.model
                                    providerKey = ""
                                    providerMenuOpen = false
                                }) }
                            }
                        }
                        LessonTextField(endpoint, { endpoint = it; connectionMessage = null }, Modifier.fillMaxWidth(), enabled = editable, singleLine = true, label = { Text("Base URL") })
                        LessonTextField(visionModel, { visionModel = it; connectionMessage = null }, Modifier.fillMaxWidth(), enabled = editable, singleLine = true, label = { Text(w.t("Vision model ID", "ID Vision-модели", "ID model Vision")) })
                        LessonTextField(providerKey, { providerKey = it; connectionMessage = null }, Modifier.fillMaxWidth(), enabled = editable, singleLine = true,
                            label = { Text("API Key") }, visualTransformation = PasswordVisualTransformation(),
                            supportingText = { if (savedProvider != null && endpoint.trim().trimEnd('/') == savedProvider?.endpoint) Text(w.t("Leave blank to keep the saved key.", "Оставьте пустым, чтобы использовать сохранённый ключ.", "Lasă gol pentru a păstra cheia salvată.")) })
                        if (connecting) LinearProgressIndicator(Modifier.fillMaxWidth())
                        LessonButton(
                            onClick = { scope.launch {
                                connecting = true
                                connectionMessage = null
                                try {
                                    verifyProvider()
                                    connectionError = false
                                    connectionMessage = w.t("Vision works. Provider saved.", "Модель прочитала картинку. Провайдер сохранён.", "Modelul a citit imaginea. Furnizor salvat.")
                                } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                                catch (http: RemoteAiHttpException) {
                                    connectionError = true
                                    connectionMessage = w.t("Vision request failed (${http.status}). Check the key, model and quota.", "Ошибка Vision API (${http.status}). Проверьте ключ, модель и квоту.", "Eroare Vision (${http.status}). Verifică cheia, modelul și cota.")
                                } catch (error: Exception) {
                                    connectionError = true
                                    connectionMessage = if (error is IllegalArgumentException || error is IllegalStateException) error.message else null
                                    if (connectionMessage.isNullOrBlank()) connectionMessage = w.t("Connection failed. Check the address and network.", "Не удалось подключиться. Проверьте адрес и сеть.", "Conexiunea a eșuat. Verifică adresa și rețeaua.")
                                } finally { connecting = false }
                            } },
                            enabled = editable && endpoint.isNotBlank() && visionModel.isNotBlank() &&
                                (providerKey.isNotBlank() || selectedProviderName.isNotBlank() || endpoint.trim().trimEnd('/') == savedProvider?.endpoint),
                        ) { Text(w.t("Check connection", "Проверить подключение", "Verifică conexiunea")) }
                        if (selectedProviderName.isNotBlank()) LessonTextButton(onClick = {
                            RemoteAiConfigStore.deleteNamed(context, selectedProviderName)
                            namedProviders = RemoteAiConfigStore.namedProviders(context)
                            selectedProviderName = ""
                            connectionMessage = null
                        }, enabled = editable) { Text(w.t("Remove selected profile", "Удалить выбранный профиль", "Elimină profilul selectat")) }
                        else savedProvider?.let { saved ->
                            Text(w.t("Active: ${saved.model} · ${saved.endpoint}", "Активный: ${saved.model} · ${saved.endpoint}", "Activ: ${saved.model} · ${saved.endpoint}"), style = MaterialTheme.typography.bodySmall)
                            LessonTextButton(onClick = { RemoteAiConfigStore.clear(context); savedProvider = null; connectionMessage = null }, enabled = editable) {
                                Text(w.t("Remove active provider", "Удалить активный провайдер", "Elimină furnizorul activ"))
                            }
                        }
                        connectionMessage?.let { Text(it, color = if (connectionError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LessonOutlinedButton(onClick = ::takeFullResolutionPhoto, enabled = !busy && !connecting && configured) { Icon(Icons.Outlined.CameraAlt, null); Spacer(Modifier.width(8.dp)); Text(w.t("Take photo", "Сфотографировать", "Fotografiază")) }
            LessonOutlinedButton(onClick = { photo.launch("image/*") }, enabled = !busy && !connecting && configured) { Icon(Icons.Outlined.Image, null); Spacer(Modifier.width(8.dp)); Text(w.t("Choose image", "Выбрать фото", "Alege imaginea")) }
        }
        if (busy) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(if (mode != ScanMode.LOCAL) w.t("Sending the selected page securely over HTTPS for handwriting recognition…", "Передаём выбранную страницу по HTTPS для распознавания почерка…", "Pagina aleasă este trimisă prin HTTPS pentru recunoașterea scrisului…") else w.t("Loading local OCR models and reading lines…", "Загрузка локальных OCR-моделей и распознавание строк…", "Se încarcă modelele OCR locale și se citesc rândurile…"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        result?.let { ocr ->
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${ocr.source} · ${ocr.elapsedMs} ms", style = MaterialTheme.typography.titleMedium)
                    Text(w.t("Low-confidence text is marked [?]. Review every line before using it.", "Строки с низкой уверенностью помечены [?]. Проверьте их перед использованием.", "Textul cu încredere scăzută este marcat [?]. Verifică fiecare rând."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (ocr.source.startsWith("Google Cloud Vision") || ocr.source.startsWith("Vision ·")) {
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
            LessonTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(), minLines = 5, label = { Text(w.t("Review and correct recognized text", "Проверьте и исправьте распознанный текст", "Verifică și corectează textul recunoscut")) })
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
