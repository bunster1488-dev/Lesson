package app.lesson.diary

import app.lesson.ui.LessonDropdownMenu
import app.lesson.ui.LessonDropdownMenuItem
import app.lesson.ui.LessonRadioButton
import app.lesson.ui.LessonTextField
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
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
import app.lesson.ui.LessonFeature
import app.lesson.ui.LessonFeaturePanel
import app.lesson.ui.LessonOutlinedButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LocalWords
import app.lesson.ui.cameraPermissionDenied
import app.lesson.ui.rememberLessonCameraRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

enum class DiaryScanPurpose { DIARY, SCHEDULE_CHANGES }
private enum class ScanMode { LOCAL, GOOGLE, PROVIDER }

@Composable internal fun DiaryScanScreen(
    onBack: () -> Unit,
    onAnalyze: (String) -> Unit = {},
    purpose: DiaryScanPurpose = DiaryScanPurpose.DIARY,
    onDraft: ((List<DiaryRow>) -> Unit)? = null,
    knownSubjects: List<String> = emptyList(),
) {
    val context = LocalContext.current
    val w = LocalWords.current
    val scope = rememberCoroutineScope()
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var result by remember { mutableStateOf<DiaryOcrResult?>(null) }
    var text by remember { mutableStateOf("") }
    var diaryRows by remember { mutableStateOf<List<DiaryRow>?>(null) }
    val showDraft by rememberUpdatedState(onDraft)
    var corrections by remember {
        mutableStateOf(if (purpose == DiaryScanPurpose.DIARY) runCatching { DiaryHandwriting.load(context) }.getOrDefault(emptyMap()) else emptyMap())
    }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var hasCloudKey by remember { mutableStateOf(CloudVisionOcr.hasKey(context)) }
    var cloudKeyInput by remember { mutableStateOf("") }
    var mode by rememberSaveable { mutableStateOf(ScanMode.LOCAL) }
    val reduced = LocalLessonReducedMotion.current
    var savedProvider by remember { mutableStateOf(RemoteAiConfigStore.storedIdentity(context)) }
    var diaryProvider by remember { mutableStateOf(RemoteAiConfigStore.storedIdentity(context, diary = true)) }
    var usingDiaryProvider by rememberSaveable { mutableStateOf(savedProvider == null && diaryProvider != null) }
    val initialProvider = if (usingDiaryProvider) diaryProvider else savedProvider
    var endpoint by rememberSaveable { mutableStateOf(initialProvider?.endpoint ?: "https://openrouter.ai/api/v1") }
    var visionModel by rememberSaveable { mutableStateOf(initialProvider?.model.orEmpty()) }
    var selectedProviderName by rememberSaveable { mutableStateOf("") }
    var providerMenuOpen by remember { mutableStateOf(false) }
    var namedProviders by remember { mutableStateOf(RemoteAiConfigStore.namedProviders(context)) }
    var providerKey by remember { mutableStateOf("") }
    var connecting by remember { mutableStateOf(false) }
    var connectionError by remember { mutableStateOf(false) }
    var connectionMessage by remember { mutableStateOf<String?>(null) }
    val diaryProviderLabel = w.t("Saved diary provider", "Сохранённый провайдер дневника", "Furnizorul salvat pentru jurnal")
    val selectedProfile = namedProviders.firstOrNull { it.name == selectedProviderName }
    val providerIdentity = endpoint.trim().trimEnd('/') to visionModel.trim()
    val savedIdentity = when {
        usingDiaryProvider -> diaryProvider?.let { it.endpoint to it.model }
        selectedProviderName.isNotBlank() -> selectedProfile?.let { it.endpoint to it.model }
        else -> savedProvider?.let { it.endpoint to it.model }
    }
    val matchingSavedKey = savedIdentity?.first == providerIdentity.first
    fun reloadProviders() {
        val catalog = RemoteAiConfigStore.catalog(context)
        savedProvider = catalog.active
        diaryProvider = catalog.diary
        namedProviders = catalog.named
    }
    fun fillProvider(newEndpoint: String?, newModel: String?, name: String = "", diary: Boolean = false) {
        selectedProviderName = name
        usingDiaryProvider = diary
        endpoint = newEndpoint.orEmpty()
        visionModel = newModel.orEmpty()
        providerKey = ""
        connectionMessage = null
        providerMenuOpen = false
    }
    var operation by remember { mutableStateOf<Job?>(null) }
    var waitMillis by remember { mutableStateOf<Long?>(null) }
    val cooldowns = remember { mutableStateMapOf<Pair<String, String>, Long>() }
    val cooldown = cooldowns[providerIdentity]
    var remainingSeconds by remember(cooldown) {
        mutableLongStateOf(cooldown?.let(::remainingVisionSeconds) ?: 0L)
    }
    LaunchedEffect(cooldown) {
        if (cooldown != null) {
            while (remainingSeconds > 0L) {
                delay(250L)
                remainingSeconds = remainingVisionSeconds(cooldown)
            }
        }
    }
    val configured = when (mode) {
        ScanMode.LOCAL -> true
        ScanMode.GOOGLE -> hasCloudKey
        ScanMode.PROVIDER -> savedIdentity == providerIdentity && providerKey.isBlank()
    }
    val cooldownActive = mode == ScanMode.PROVIDER && remainingSeconds > 0L

    suspend fun loadSelectedProvider() = withContext(Dispatchers.IO) {
        runCatching {
            if (selectedProviderName.isBlank()) RemoteAiConfigStore.load(context, diary = usingDiaryProvider)
            else RemoteAiConfigStore.loadNamed(context, selectedProviderName)
        }.getOrNull()
    }

    suspend fun verifyProvider() {
        val key = providerKey.ifBlank {
            loadSelectedProvider()?.takeIf { it.endpoint == providerIdentity.first }?.apiKey
                ?: throw VisionConfigurationException()
        }
        val config = RemoteAiConfigStore.validate(endpoint, visionModel, key)
        RemoteDiaryOcr.checkConnection(config) { waitMillis = it }
        withContext(Dispatchers.IO) {
            if (selectedProviderName.isNotBlank()) {
                RemoteAiConfigStore.saveNamed(context, selectedProviderName, config.endpoint, config.model, config.apiKey)
            } else {
                RemoteAiConfigStore.save(context, config.endpoint, config.model, config.apiKey, diary = usingDiaryProvider)
            }
        }
        reloadProviders()
        providerKey = ""
    }
    var cameraUri by rememberSaveable { mutableStateOf<Uri?>(null) }

    fun visionError(error: Exception): String {
        if (error is RemoteAiHttpException && error.visionLimit() != null) {
            error.visionServerWaitMillis(System.currentTimeMillis())?.takeIf { it > 0L }?.let { interval ->
                val now = SystemClock.elapsedRealtime()
                cooldowns[providerIdentity] = now + interval.coerceAtMost(Long.MAX_VALUE - now)
            }
        }
        return describeVisionError(w, error)
    }

    suspend fun scan(image: Bitmap) {
        val ocr = when (mode) {
            ScanMode.LOCAL -> DiaryOcr.recognize(context, image, purpose == DiaryScanPurpose.DIARY, w.locale.language == "ru")
            ScanMode.GOOGLE -> CloudVisionOcr.recognize(context, image, purpose == DiaryScanPurpose.DIARY)
            ScanMode.PROVIDER -> {
                val config = loadSelectedProvider()
                if (config == null || (config.endpoint to config.model) != providerIdentity || providerKey.isNotBlank()) {
                    throw VisionConfigurationException()
                }
                RemoteDiaryOcr.recognize(config, image, purpose == DiaryScanPurpose.DIARY) { waitMillis = it }
            }
        }
        if (purpose == DiaryScanPurpose.DIARY) {
            val rows = ocr.diaryRows ?: run {
                val candidates = DiaryOcr.choose(ocr.cyrillic, ocr.latin, preferCyrillic = w.locale.language == "ru")
                if (candidates.any { it.box != null }) DiaryLayout.rows(candidates)
                else DiaryLayout.delimitedRows(candidates.joinToString("\n") { it.text })
            }
            diaryRows = rows.map {
                val subject = DiaryHandwriting.applySubject(it.subject, corrections)
                it.copy(
                    subject = matchDiarySubject(subject, knownSubjects),
                    sourceSubject = it.subject.takeIf(String::isNotBlank),
                    homework = DiaryHandwriting.apply(it.homework, corrections),
                )
            }
            result = ocr
            diaryRows?.takeIf { it.isNotEmpty() }?.let { showDraft?.invoke(it) }
        } else {
            result = ocr
            text = DiaryOcr.merge(ocr.cyrillic, ocr.latin)
        }
    }

    fun startScan(uri: Uri? = null, cameraCapture: Boolean = false, rotate: Boolean = false) {
        if (busy || connecting) return
        busy = true
        problem = null
        if (purpose == DiaryScanPurpose.DIARY) {
            diaryRows = null
            result = null
            if (uri != null) bitmap = null
        }
        operation = scope.launch {
            try {
                val image = if (uri == null) {
                    bitmap ?: return@launch
                } else {
                    val maxSide = if (mode == ScanMode.PROVIDER && purpose == DiaryScanPurpose.DIARY) 3000 else 2200
                    withContext(Dispatchers.IO) { decodeBounded(context, uri, maxSide) }
                }
                val prepared = if (rotate) withContext(Dispatchers.Default) {
                    val rotation = android.graphics.Matrix().apply { postRotate(90f) }
                    Bitmap.createBitmap(image, 0, 0, image.width, image.height, rotation, true)
                } else image
                bitmap = prepared
                scan(prepared)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: VisionImageException) {
                if (purpose == DiaryScanPurpose.DIARY && error.issue == VisionImageIssue.NO_TEXT)
                    diaryRows = emptyList()
                else problem = visionError(error)
            } catch (error: Exception) {
                problem = if (mode == ScanMode.PROVIDER) visionError(error)
                    else error.message ?: w.t("Could not recognize the photo.", "Не удалось распознать снимок.", "Fotografia nu a putut fi recunoscută.")
            } finally {
                if (cameraCapture && uri != null) {
                    withContext(NonCancellable + Dispatchers.IO) { runCatching { context.contentResolver.delete(uri, null, null) } }
                    cameraUri = null
                }
                waitMillis = null
                busy = false
            }
        }
    }

    val photo = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) startScan(uri)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
        val uri = cameraUri
        if (captured && uri != null) startScan(uri, cameraCapture = true)
        else if (uri != null) {
            runCatching { context.contentResolver.delete(uri, null, null) }
            cameraUri = null
        }
    }
    fun takeFullResolutionPhoto() {
        var pending: File? = null
        runCatching {
            val directory = File(context.cacheDir, "diary-captures").apply { mkdirs() }
            val file = File.createTempFile("lesson-diary-${UUID.randomUUID()}-", ".jpg", directory)
            pending = file
            val outputUri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            cameraUri = outputUri
            camera.launch(outputUri)
        }.onFailure {
            pending?.delete()
            cameraUri = null
            problem = w.t("No camera app is available.", "Не удалось открыть камеру.", "Nu este disponibilă nicio aplicație pentru cameră.")
        }
    }
    val requestDiaryPhoto = rememberLessonCameraRequest(
        onGranted = ::takeFullResolutionPhoto,
        onDenied = { problem = w.cameraPermissionDenied() },
    )
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        LessonFeaturePanel(LessonFeature.DiaryScan) {
            val canAcquire = !busy && !connecting && configured && !cooldownActive
            LessonButton(onClick = requestDiaryPhoto, enabled = canAcquire) {
                Icon(Icons.Outlined.CameraAlt, null)
                Spacer(Modifier.width(8.dp))
                Text(w.t("Take photo", "Сфотографировать", "Fotografiază"))
            }
            LessonTextButton(onClick = { photo.launch("image/*") }, enabled = canAcquire) {
                Icon(Icons.Outlined.Image, null)
                Spacer(Modifier.width(8.dp))
                Text(w.t("Choose image", "Выбрать фото", "Alege imaginea"))
            }
            Text(
                if (purpose == DiaryScanPurpose.DIARY) w.t(
                    "Local OCR works offline. For handwriting, choose a cloud model below.",
                    "Локальное распознавание работает офлайн. Для рукописного текста можно выбрать облачную модель ниже.",
                    "Recunoașterea locală funcționează offline. Pentru scris de mână poți alege un model cloud mai jos.",
                ) else w.t(
                    "Check the class, date and lesson number in the recognized rows before saving.",
                    "Перед сохранением проверьте класс, дату и номер урока в распознанных строках.",
                    "Verifică clasa, data și numărul lecției din rândurile recunoscute înainte de salvare.",
                ),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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
                    if (reduced) snap() else tween(180), label = "scan-source-ink",
                )
                val fill by animateColorAsState(
                    if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    if (reduced) snap() else tween(180), label = "scan-source-fill",
                )
                Surface(shape = MaterialTheme.shapes.medium, color = fill) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(selected, enabled = !busy && !connecting, role = Role.RadioButton) { mode = choice; problem = null }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LessonRadioButton(selected, onClick = null, enabled = !busy && !connecting)
                        Text(sources[choice.ordinal], Modifier.padding(start = 8.dp), color = textColor)
                    }
                }
            }
        }
        Crossfade(mode, animationSpec = if (reduced) snap() else tween(180), label = "scan-source-fields") { source ->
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
                        val editable = source == mode && !busy && !connecting
                        Text(w.t(
                            "Use a vision model with an OpenAI-compatible API. The connection check sends a test image. Scans go to the saved provider.",
                            "Нужна модель с поддержкой изображений и API, совместимым с OpenAI. Проверка отправляет тестовую картинку. Фото при сканировании получит сохранённый провайдер.",
                            "Alege un model cu suport pentru imagini și API compatibil OpenAI. Verificarea trimite o imagine de test. Fotografiile scanate sunt trimise furnizorului salvat.",
                        ), style = MaterialTheme.typography.bodySmall)
                        Box {
                            LessonOutlinedButton(onClick = {
                                reloadProviders()
                                providerMenuOpen = true
                            }, modifier = Modifier.fillMaxWidth(), enabled = editable) {
                                Text(when {
                                    usingDiaryProvider -> diaryProviderLabel
                                    selectedProviderName.isNotBlank() -> selectedProviderName
                                    else -> w.t("Use active AI provider", "Использовать активный AI-провайдер", "Folosește furnizorul AI activ")
                                })
                            }
                            LessonDropdownMenu(expanded = providerMenuOpen, onDismissRequest = { providerMenuOpen = false }) {
                                LessonDropdownMenuItem(text = { Text(w.t("Active AI provider", "Активный AI-провайдер", "Furnizor AI activ")) }, onClick = {
                                    fillProvider(savedProvider?.endpoint, savedProvider?.model)
                                })
                                diaryProvider?.let { saved ->
                                    LessonDropdownMenuItem(
                                        text = { Text("$diaryProviderLabel · ${saved.model}") },
                                        onClick = { fillProvider(saved.endpoint, saved.model, diary = true) },
                                    )
                                }
                                namedProviders.forEach { profile -> LessonDropdownMenuItem(text = { Text("${profile.name} · ${profile.model}") }, onClick = {
                                    fillProvider(profile.endpoint, profile.model, name = profile.name)
                                }) }
                            }
                        }
                        LessonTextField(endpoint, { endpoint = it; connectionMessage = null }, Modifier.fillMaxWidth(), enabled = editable, singleLine = true, label = { Text("Base URL") })
                        LessonTextField(visionModel, { visionModel = it; connectionMessage = null }, Modifier.fillMaxWidth(), enabled = editable, singleLine = true, label = { Text(w.t("Vision model ID", "ID Vision-модели", "ID model Vision")) })
                        LessonTextField(providerKey, { providerKey = it; connectionMessage = null }, Modifier.fillMaxWidth(), enabled = editable, singleLine = true,
                            label = { Text("API Key") }, visualTransformation = PasswordVisualTransformation(),
                            supportingText = { if (matchingSavedKey) Text(w.t("Leave blank to keep the saved key.", "Оставьте пустым, чтобы использовать сохранённый ключ.", "Lasă gol pentru a păstra cheia salvată.")) })
                        if (connecting) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            waitMillis?.let { Text(visionWait(w, it)) }
                            LessonTextButton(onClick = { operation?.cancel() }) { Text(w.cancel) }
                        }
                        LessonButton(
                            onClick = {
                                connecting = true
                                connectionMessage = null
                                operation = scope.launch {
                                    try {
                                        verifyProvider()
                                        connectionError = false
                                        connectionMessage = w.t("Vision works. Provider saved.", "Модель прочитала картинку. Провайдер сохранён.", "Modelul a citit imaginea. Furnizor salvat.")
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } catch (error: Exception) {
                                        connectionError = true
                                        connectionMessage = visionError(error)
                                    } finally {
                                        waitMillis = null
                                        connecting = false
                                    }
                                }
                            },
                            enabled = source == mode && editable && !cooldownActive &&
                                endpoint.isNotBlank() && visionModel.isNotBlank() &&
                                (providerKey.isNotBlank() || matchingSavedKey),
                        ) { Text(w.t("Check connection", "Проверить подключение", "Verifică conexiunea")) }
                        if (cooldownActive && source == mode) {
                            Text(w.t("Available in $remainingSeconds s", "Доступно через $remainingSeconds с", "Disponibil în $remainingSeconds s"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (selectedProviderName.isNotBlank() || usingDiaryProvider) {
                            LessonTextButton(onClick = {
                                if (usingDiaryProvider) RemoteAiConfigStore.clearDiary(context)
                                else RemoteAiConfigStore.deleteNamed(context, selectedProviderName)
                                reloadProviders()
                                fillProvider(savedProvider?.endpoint, savedProvider?.model)
                            }, enabled = editable) { Text(w.t("Remove selected profile", "Удалить выбранный профиль", "Elimină profilul selectat")) }
                        } else savedProvider?.let { saved ->
                            Text(w.t("Active: ${saved.model} · ${saved.endpoint}", "Активный: ${saved.model} · ${saved.endpoint}", "Activ: ${saved.model} · ${saved.endpoint}"), style = MaterialTheme.typography.bodySmall)
                            LessonTextButton(onClick = {
                                RemoteAiConfigStore.clear(context)
                                reloadProviders()
                                fillProvider(null, null)
                            }, enabled = editable) {
                                Text(w.t("Remove active provider", "Удалить активный провайдер", "Elimină furnizorul activ"))
                            }
                        }
                        connectionMessage?.let { Text(it, color = if (connectionError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) }
                    }
                }
            }
        }
        if (busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            val wait = waitMillis
            Text(
                if (wait != null) visionWait(w, wait)
                else if (mode != ScanMode.LOCAL) w.t("Recognizing the selected photo…", "Распознаём выбранное фото…", "Recunoaștem fotografia aleasă…")
                else w.t("Loading local OCR models and reading lines…", "Загрузка локальных OCR-моделей и распознавание строк…", "Se încarcă modelele OCR locale și se citesc rândurile…"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LessonTextButton(onClick = { operation?.cancel() }) { Text(w.cancel) }
        }
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (bitmap != null && result == null && diaryRows == null && !busy && !connecting) {
            val retryLabel = when (mode) {
                ScanMode.LOCAL -> w.t("Read this photo on device", "Распознать это фото на устройстве", "Recunoaște fotografia pe dispozitiv")
                ScanMode.GOOGLE -> w.t("Send this photo to Google Cloud Vision", "Отправить это фото в Google Cloud Vision", "Trimite fotografia la Google Cloud Vision")
                ScanMode.PROVIDER -> {
                    val host = runCatching { Uri.parse(providerIdentity.first).host }.getOrNull().orEmpty()
                    w.t("Send this photo to $host again", "Отправить это фото в $host ещё раз", "Retrimite fotografia la $host")
                }
            }
            LessonOutlinedButton(onClick = { startScan() }, enabled = configured && !cooldownActive) { Text(retryLabel) }
        }
        if (purpose == DiaryScanPurpose.DIARY) {
            diaryRows?.let { rows ->
                if (rows.isEmpty()) Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                    Text(
                        w.t("No filled entries found.", "Заполненные записи не найдены.", "Nu s-au găsit înregistrări completate."),
                        Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.bodyMedium,
                    )
                } else LessonButton(
                    onClick = { onDraft?.invoke(rows) },
                    enabled = !busy && !connecting, modifier = Modifier.fillMaxWidth(),
                ) { Text(w.t("Review diary entries", "Посмотреть записи дневника", "Vezi înregistrările din agendă")) }
            }
        } else result?.let { ocr ->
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
            LessonTextField(value = text, onValueChange = { text = it }, enabled = !busy && !connecting, modifier = Modifier.fillMaxWidth(), minLines = 5, label = { Text(w.t("Review and correct recognized text", "Проверьте и исправьте распознанный текст", "Verifică și corectează textul recunoscut")) })
            LessonButton(onClick = { onAnalyze(text) }, enabled = text.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth()) {
                Text(w.t("Review substitution suggestions", "Проверить черновики замен", "Verifică sugestiile de înlocuire"))
            }
        }
        if (purpose == DiaryScanPurpose.DIARY && bitmap != null && configured && !busy && !connecting && !cooldownActive) {
            val label = if (mode == ScanMode.LOCAL) w.t("Rotate 90° and scan", "Повернуть на 90° и распознать", "Rotește cu 90° și scanează")
                else w.t("Rotate 90° and resend photo", "Повернуть на 90° и отправить фото снова", "Rotește cu 90° și retrimite fotografia")
            LessonTextButton(onClick = { startScan(rotate = true) }) { Text(label) }
        }
        if (corrections.isNotEmpty()) LessonTextButton(onClick = {
            DiaryHandwriting.clear(context)
            corrections = emptyMap()
        }) { Text(w.t("Clear remembered handwriting corrections", "Удалить запомненные исправления почерка", "Șterge corecturile memorate")) }
        LessonTextButton(onClick = onBack) { Text(w.t("Back", "Назад", "Înapoi")) }
    }
}

private fun decodeBounded(context: android.content.Context, uri: Uri, maxSide: Int): Bitmap {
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
    return if (orientation == 1) image else Bitmap.createBitmap(image, 0, 0, image.width, image.height, matrix, true).also { if (it !== image) image.recycle() }
}
