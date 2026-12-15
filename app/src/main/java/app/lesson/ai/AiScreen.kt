package app.lesson.ai

import app.lesson.ui.LessonDialog
import app.lesson.ui.LessonDropdownMenu
import app.lesson.ui.LessonDropdownMenuItem
import app.lesson.ui.LessonCheckbox
import app.lesson.ui.LessonTextField
import app.lesson.ui.LessonSwitch
import androidx.compose.animation.AnimatedVisibility
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import android.provider.OpenableColumns
import app.lesson.ui.LessonButton
import app.lesson.ui.LessonFeature
import app.lesson.ui.LessonFeaturePanel
import app.lesson.ui.LessonOutlinedButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LocalWords
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val engineContextSaver = Saver<AiStudyContext, String>(
    save = { AiContextCodec.encode(it).toString() },
    restore = { AiContextCodec.decode(JSONObject(it)) },
)

/** Library destination; model import and inference never require network access or a key. */
@Composable internal fun AiScreen(
    lessonContext: String? = null,
    lessonSubjectId: Long? = null,
    readerPage: ReaderPdfPage? = null,
    initialPrompt: String = "",
    onInitialPromptConsumed: () -> Unit = {},
    onAutoAnalysisResult: (String) -> Unit = {},
    onOpenBook: (Long, Int) -> Unit = { _, _ -> }
) {
    val vm: AiViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val w = LocalWords.current
    val context = LocalContext.current
    var prompt by rememberSaveable(readerPage) { mutableStateOf(if (readerPage == null) initialPrompt else "") }
    var gpu by rememberSaveable { mutableStateOf(false) }
    var studyContext by rememberSaveable(lessonContext, readerPage, stateSaver = engineContextSaver) {
        mutableStateOf(readerPage?.context(lessonContext.orEmpty()) ?: AiStudyContext(topic = lessonContext.orEmpty().take(240)))
    }
    val selectedPage = readerPage?.takeIf { it.source in studyContext.sources }
    var visualBookPages by rememberSaveable(studyContext.sources) { mutableStateOf(false) }
    // The shared ViewModel may still have a different page's answer or a paused request.
    var showResult by rememberSaveable(readerPage, selectedPage) { mutableStateOf(readerPage == null) }
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    var commonsImages by remember { mutableStateOf(emptyList<CommonsImage>()) }
    var imageSearchBusy by remember { mutableStateOf(false) }
    var imageSearchFailed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var autoPrompt by rememberSaveable(readerPage) { mutableStateOf("") }
    var autoAnalysisPending by rememberSaveable(readerPage) { mutableStateOf(false) }
    var autoSubmitted by rememberSaveable(readerPage) { mutableStateOf(false) }
    val providerCatalogFlow = remember(context) { RemoteAiConfigStore.observeCatalog(context) }
    val providerCatalog by providerCatalogFlow.collectAsStateWithLifecycle(
        initialValue = remember(context) { RemoteAiConfigStore.catalog(context) },
    )
    val savedRemoteConfig = providerCatalog.active
    var remoteEndpoint by rememberSaveable { mutableStateOf(savedRemoteConfig?.endpoint.orEmpty()) }
    var remoteModel by rememberSaveable { mutableStateOf(savedRemoteConfig?.model.orEmpty()) }
    var remoteKey by remember { mutableStateOf("") }
    var revealSavedKey by remember { mutableStateOf(false) }
    var providerName by rememberSaveable { mutableStateOf("") }
    var providerMenuOpen by remember { mutableStateOf(false) }
    var selectedProviderName by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedDiaryProvider by rememberSaveable { mutableStateOf(false) }
    val savedProviders = providerCatalog.named
    var providerProfileMessage by remember { mutableStateOf<String?>(null) }
    val keyUnavailable = w.t(
        "The saved API key cannot be read. Enter it again or use your encrypted backup.",
        "Сохранённый API-ключ не читается. Введите его заново или используйте защищённую резервную копию.",
        "Cheia API salvată nu poate fi citită. Introdu-o din nou sau folosește copia de rezervă criptată.",
    )
    val selectedIdentity = when {
        selectedDiaryProvider -> providerCatalog.diary
        selectedProviderName != null -> savedProviders.firstOrNull { it.name == selectedProviderName }
            ?.let { RemoteAiPublicConfig(it.endpoint, it.model) }
        else -> savedRemoteConfig
    }
    val matchesSavedEndpoint = selectedIdentity?.endpoint == remoteEndpoint.trim().trimEnd('/')
    fun readSelectedKey() = RemoteAiConfigStore.savedKeyForEndpoint(
        context, remoteEndpoint, name = selectedProviderName, diary = selectedDiaryProvider,
    )
    fun fillProvider(identity: RemoteAiPublicConfig, name: String? = null, diary: Boolean = false) {
        remoteEndpoint = identity.endpoint
        remoteModel = identity.model
        remoteKey = ""
        revealSavedKey = false
        providerName = name.orEmpty()
        selectedProviderName = name
        selectedDiaryProvider = diary
        providerMenuOpen = false
        providerProfileMessage = if (readSelectedKey() == null) keyUnavailable
            else if (name != null || diary) w.t(
                "Save API to make this provider active.",
                "Нажмите «Сохранить API», чтобы сделать провайдера активным.",
                "Apasă «Salvează API» pentru a activa furnizorul.",
            ) else null
    }
    fun usePreset(endpoint: String, model: String, key: String = "") {
        remoteEndpoint = endpoint
        remoteModel = model
        remoteKey = key
        revealSavedKey = false
        providerName = ""
        selectedProviderName = null
        selectedDiaryProvider = false
        providerProfileMessage = null
    }
    LaunchedEffect(savedRemoteConfig) {
        vm.refreshChatProvider()
        if (remoteEndpoint.isBlank() && remoteModel.isBlank() && selectedProviderName == null && !selectedDiaryProvider) {
            savedRemoteConfig?.let { fillProvider(it) }
        }
    }
    var providerSettingsExpanded by rememberSaveable { mutableStateOf(false) }
    var remoteConsent by remember(savedRemoteConfig, readerPage) { mutableStateOf(false) }
    var chatAttachmentUris by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var lastSentAttachmentNames by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var officialModelInfo by remember { mutableStateOf<OpenRouterModelInfo?>(null) }
    var modelCheckFinished by remember { mutableStateOf(false) }
    val chatAttachments = remember(chatAttachmentUris) {
        chatAttachmentUris.mapNotNull { value -> runCatching { describeChatAttachment(context, Uri.parse(value)) }.getOrNull() }
    }
    val hasVisualAttachments = chatAttachments.any { it.mimeType.startsWith("image/", true) || it.mimeType.equals("application/pdf", true) || it.name.endsWith(".pdf", true) }
    val canSendAttachments = chatAttachments.none { it.mimeType.startsWith("image/", true) || it.mimeType.equals("application/pdf", true) || it.name.endsWith(".pdf", true) } ||
        (state.remoteEnabled && remoteConsent)
    val chatQuestion = prompt.trim().ifBlank { if (chatAttachments.isNotEmpty()) w.t("Please analyze the attached file.", "Проанализируй прикреплённый файл.", "Analizează fișierul atașat.") else "" }
    val canAsk = (state.modelBytes > 0 || (state.remoteEnabled && remoteConsent)) && canSendAttachments && chatQuestion.isNotBlank()
    LaunchedEffect(initialPrompt, readerPage) {
        if (readerPage == null && initialPrompt.isNotBlank()) {
            prompt = initialPrompt
            autoPrompt = initialPrompt
            autoAnalysisPending = true
            autoSubmitted = false
            onInitialPromptConsumed()
        }
    }
    LaunchedEffect(readerPage, autoPrompt, state.modelBytes, state.remoteEnabled, remoteConsent, state.busy) {
        if (readerPage == null && autoPrompt.isNotBlank() && (state.modelBytes > 0 || (state.remoteEnabled && remoteConsent)) && !state.busy) {
            val request = autoPrompt
            autoPrompt = ""
            autoSubmitted = true
            vm.generate(request, gpu = false, lessonContext = lessonContext, subjectId = lessonSubjectId,
                allowRemote = remoteConsent, context = studyContext)
        }
    }
    LaunchedEffect(state.busy, state.answer, autoAnalysisPending) {
        if (autoAnalysisPending && autoSubmitted && !state.busy && state.answer.isNotBlank()) {
            autoAnalysisPending = false
            onAutoAnalysisResult(state.answer)
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importModel(uri)
    }
    val attach = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val next = (chatAttachmentUris + uris.map(Uri::toString)).distinct().take(5)
        uris.forEach { uri -> runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        chatAttachmentUris = next
    }
    LaunchedEffect(remoteEndpoint, remoteModel) {
        officialModelInfo = null
        modelCheckFinished = false
        if (remoteEndpoint.contains("openrouter.ai", ignoreCase = true) && remoteModel.isNotBlank() && remoteModel != "openrouter/free") {
            kotlinx.coroutines.delay(450)
            val result = runCatching { withContext(Dispatchers.IO) { OpenRouterModelCatalog.find(remoteModel) } }.getOrNull()
            officialModelInfo = result
            modelCheckFinished = true
        }
    }
    LazyColumn(
        Modifier.fillMaxSize().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 840.dp),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (selectedPage != null) item {
            val source = selectedPage.source
            val page = requireNotNull(source.page).filePage
            Text(w.t("PDF page $page", "Страница PDF $page", "Pagina PDF $page") + " · " + source.title +
                source.section?.let { " · § $it" }.orEmpty(), style = MaterialTheme.typography.titleMedium)
            Text(w.t("Ask a question to use this page. You can remove it in Study context.",
                "Задайте вопрос по этой странице. Убрать её можно в «Учебном контексте».",
                "Pune o întrebare despre această pagină. O poți elimina din Context de studiu."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (autoAnalysisPending && state.modelBytes == 0L && !state.remoteEnabled) item {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.tertiaryContainer) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(w.t("OCR text is ready; automatic field extraction is waiting for AI Engine.", "OCR-текст готов; разбор записей ждёт модель AI Engine.", "Textul OCR este gata; extragerea automată așteaptă modelul AI Engine."), style = MaterialTheme.typography.titleSmall)
                    Text(w.t("Cloud Vision may perform the OCR step when enabled. Turning the recognized text into timetable, homework and grade entries still requires a compatible Lesson AI model; suggested entries are shown for review before saving.", "При включённом Cloud Vision само распознавание выполняется через API. Для преобразования текста в уроки, задания и оценки пока нужна совместимая AI-модель Lesson; перед сохранением записи можно проверить.", "Cloud Vision poate efectua pasul OCR când este activat. Transformarea textului recunoscut în orar, teme și note necesită încă un model AI Lesson compatibil; înregistrările sunt afișate pentru verificare înainte de salvare."), style = MaterialTheme.typography.bodySmall)
                    Text(w.t("Import a compatible MediaPipe model below. The diary scan itself already used Cloud Vision when you enabled it.", "Импортируйте совместимую модель MediaPipe ниже. Само распознавание страницы уже выполнено через Cloud Vision, если вы его включили.", "Importă mai jos un model MediaPipe compatibil. Pagina a fost deja recunoscută cu Cloud Vision dacă ai activat opțiunea."), style = MaterialTheme.typography.bodySmall)
                    LessonTextButton(onClick = { import.launch(arrayOf("*/*")) }) { Text(w.t("Choose model now", "Выбрать модель", "Alege modelul")) }
                }
            }
        }
        item {
            LessonFeaturePanel(LessonFeature.Models) {
                Text(w.t("Choose how Lesson AI runs", "Выберите, как работает AI", "Alege cum rulează AI Lesson"),
                    style = MaterialTheme.typography.titleLarge)
                Text(w.t("Use a model on this phone or connect a remote provider.", "Используйте модель на телефоне или подключите облачный провайдер.", "Folosește un model de pe telefon sau conectează un furnizor la distanță."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(w.t("Custom AI API", "Свой AI API", "API AI personalizat"), style = MaterialTheme.typography.titleMedium)
                    Text(w.t("Lesson includes no shared API secret. Provider data is sent only after you enable it and agree below.", "В Lesson нет общего API-ключа. Данные отправятся провайдеру только после включения и вашего согласия.", "Lesson nu include o cheie API comună. Datele sunt trimise numai după activare și acordul tău."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LessonButton(enabled = !state.busy, onClick = {
                        if (vm.saveRemoteConfig("https://api.llmfaucet.dev/v1", "auto", "free")) {
                            vm.setRemoteEnabled(true)
                            usePreset("https://api.llmfaucet.dev/v1", "auto", "free")
                        }
                    }) { Text(if (state.remoteEnabled && remoteEndpoint == "https://api.llmfaucet.dev/v1") w.t("Free AI is connected", "Бесплатный AI подключён", "AI gratuit este conectat") else w.t("Connect free AI automatically", "Подключить бесплатный AI", "Conectează AI gratuit")) }
                    if (state.remoteConfigured) {
                        Text(w.t("Provider saved on this phone · key encrypted", "Провайдер сохранён на телефоне · ключ зашифрован", "Furnizor salvat pe telefon · cheia este criptată"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LessonOutlinedButton(onClick = { providerSettingsExpanded = !providerSettingsExpanded }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (providerSettingsExpanded) w.t("Hide provider settings", "Скрыть настройки провайдера", "Ascunde setările") else w.t("Set up or manage another provider", "Настроить свой провайдер", "Configurează alt furnizor"))
                    }
                    AnimatedVisibility(visible = providerSettingsExpanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LessonOutlinedButton(onClick = { usePreset("https://openrouter.ai/api/v1", "openrouter/free") }, modifier = Modifier.weight(1f)) { Text("OpenRouter") }
                                LessonOutlinedButton(onClick = { usePreset("https://api.groq.com/openai/v1", "llama-3.3-70b-versatile") }, modifier = Modifier.weight(1f)) { Text("Groq") }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LessonTextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://console.groq.com/keys"))) } }) { Text(w.t("Get Groq key", "Получить ключ Groq", "Cheie Groq")) }
                                LessonTextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://openrouter.ai/keys"))) } }) { Text(w.t("Get OpenRouter key", "Получить ключ OpenRouter", "Cheie OpenRouter")) }
                            }
                            LessonTextButton(onClick = { usePreset("https://api.llmfaucet.dev/v1", "auto", "free") }) {
                                Text(w.t("Use anonymous community gateway · experimental", "Анонимный шлюз · экспериментально", "Gateway anonim · experimental"))
                            }
                            Text(w.t("The community gateway has no uptime guarantee or shared fallback contract. OpenRouter and Groq may require your own key; limits and free tiers can change.", "У экспериментального шлюза нет гарантии доступности. OpenRouter и Groq могут требовать собственный ключ; тарифы и лимиты меняются.", "Gateway-ul comunitar nu garantează disponibilitatea. OpenRouter și Groq pot cere cheia proprie; limitele se pot schimba."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // Provider settings remain editable during local model download/import.
                    val canEditRemote = true
                    Box {
                        val count = savedProviders.size + (if (savedRemoteConfig != null) 1 else 0) +
                            (if (providerCatalog.diary != null) 1 else 0)
                        LessonOutlinedButton(onClick = {
                            if (count != 0) providerMenuOpen = true
                            else providerProfileMessage = w.t(
                                "There are no saved providers on this device.",
                                "На этом устройстве нет сохранённых провайдеров.",
                                "Nu există furnizori salvați pe acest dispozitiv.",
                            )
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (count == 0) w.t("Saved providers", "Сохранённые провайдеры", "Furnizori salvați")
                                else w.t("Choose a saved provider · $count", "Выбрать сохранённый провайдер · $count", "Alege un furnizor salvat · $count"))
                        }
                        LessonDropdownMenu(expanded = providerMenuOpen && count != 0, onDismissRequest = { providerMenuOpen = false }) {
                            savedRemoteConfig?.let { config ->
                                LessonDropdownMenuItem(
                                    text = { Text(w.t("Active · ${config.model}", "Активный · ${config.model}", "Activ · ${config.model}")) },
                                    onClick = { fillProvider(config) },
                                )
                            }
                            providerCatalog.diary?.let { config ->
                                LessonDropdownMenuItem(
                                    text = { Text(w.t("Diary · ${config.model}", "Дневник · ${config.model}", "Jurnal · ${config.model}")) },
                                    onClick = { fillProvider(config, diary = true) },
                                )
                            }
                            savedProviders.forEach { saved -> LessonDropdownMenuItem(
                                text = { Text("${saved.name} · ${saved.model}") },
                                onClick = { fillProvider(RemoteAiPublicConfig(saved.endpoint, saved.model), saved.name) },
                            ) }
                        }
                    }
                    LessonTextField(providerName, { providerName = it }, modifier = Modifier.fillMaxWidth(), label = { Text(w.t("Provider name", "Название провайдера", "Numele furnizorului")) }, singleLine = true, enabled = canEditRemote)
                    LessonTextField(remoteEndpoint, {
                        if (revealSavedKey) { remoteKey = ""; revealSavedKey = false }
                        remoteEndpoint = it
                    }, modifier = Modifier.fillMaxWidth(), label = { Text("HTTPS endpoint") }, singleLine = true, enabled = canEditRemote)
                    LessonTextField(remoteModel, { remoteModel = it }, modifier = Modifier.fillMaxWidth(), label = { Text(w.t("Model ID", "Модель", "ID model")) }, singleLine = true, enabled = canEditRemote)
                    if (remoteEndpoint.contains("openrouter.ai", ignoreCase = true)) {
                        val capability = officialModelInfo
                        Text(
                            when {
                                remoteModel == "openrouter/free" -> w.t("OpenRouter free router can choose different models; image support depends on the model it selects.", "Бесплатный маршрутизатор OpenRouter выбирает разные модели; поддержка изображений зависит от выбранной модели.", "Routerul gratuit OpenRouter poate alege modele diferite; suportul imaginilor depinde de modelul ales.")
                                capability?.acceptsImages == true -> w.t("Official OpenRouter catalog confirms image input: ${capability.id}", "Официальный каталог OpenRouter подтверждает Vision: ${capability.id}", "Catalogul oficial OpenRouter confirmă intrări de imagine: ${capability.id}")
                                capability != null -> w.t("Official OpenRouter catalog lists text input only for ${capability.id}.", "В официальном каталоге OpenRouter у ${capability.id} указана только работа с текстом.", "Catalogul oficial OpenRouter indică doar text pentru ${capability.id}.")
                                modelCheckFinished -> w.t("This model ID was not found in the official OpenRouter catalog.", "Модель с таким ID не найдена в официальном каталоге OpenRouter.", "Modelul nu a fost găsit în catalogul oficial OpenRouter.")
                                else -> w.t("Checking image support in OpenRouter's official catalog…", "Проверяю поддержку изображений в официальном каталоге OpenRouter…", "Se verifică suportul imaginilor în catalogul oficial OpenRouter…")
                            }, style = MaterialTheme.typography.bodySmall, color = if (capability?.acceptsImages == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    LessonTextField(
                        value = remoteKey,
                        onValueChange = { remoteKey = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(if (matchesSavedEndpoint && remoteKey.isBlank()) w.t("Saved API key", "Сохранённый API-ключ", "Cheie API salvată") else w.t("API key (or free)", "API-ключ (или free)", "Cheie API (sau free)")) },
                        placeholder = { if (matchesSavedEndpoint && remoteKey.isBlank()) Text("••••••••") },
                        singleLine = true,
                        visualTransformation = if (revealSavedKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = if (matchesSavedEndpoint) {{
                            LessonTextButton(onClick = {
                                if (revealSavedKey) {
                                    remoteKey = ""
                                    revealSavedKey = false
                                } else {
                                    val key = readSelectedKey()
                                    if (key == null) providerProfileMessage = keyUnavailable
                                    else {
                                        remoteKey = key
                                        revealSavedKey = true
                                        providerProfileMessage = null
                                    }
                                }
                            }) { Text(if (revealSavedKey) w.t("Hide", "Скрыть", "Ascunde") else w.t("Show", "Показать", "Arată")) }
                        }} else null,
                        enabled = canEditRemote
                    )
                    LessonTextButton(enabled = canEditRemote, onClick = {
                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        revealSavedKey = false
                        remoteKey = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                    }) { Text(w.t("Paste key from clipboard", "Вставить ключ из буфера", "Lipește cheia din clipboard")) }
                    val canSave = remoteEndpoint.isNotBlank() && remoteModel.isNotBlank() &&
                        (remoteKey == "free" || remoteKey.length >= 8 || matchesSavedEndpoint && remoteKey.isBlank())
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        LessonButton(
                            modifier = Modifier.fillMaxWidth(),
                            enabled = canEditRemote && canSave,
                            onClick = {
                                val key = remoteKey.ifBlank { readSelectedKey().orEmpty() }
                                if (key.isBlank()) providerProfileMessage = keyUnavailable
                                else if (vm.saveRemoteConfig(remoteEndpoint, remoteModel, key,
                                    preserveReplacedKey = selectedProviderName != null || selectedDiaryProvider)) {
                                    selectedProviderName = null
                                    selectedDiaryProvider = false
                                    remoteKey = ""
                                    revealSavedKey = false
                                    providerProfileMessage = null
                                }
                            }
                        ) { Text(w.t("Save API", "Сохранить API", "Salvează API")) }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            LessonOutlinedButton(
                                modifier = Modifier.weight(1f),
                                enabled = canEditRemote && providerName.isNotBlank() && canSave,
                                onClick = {
                                    val name = providerName.trim().take(40)
                                    val replacing = selectedProviderName.equals(name, ignoreCase = true)
                                    if (!replacing && savedProviders.any { it.name.equals(name, ignoreCase = true) }) {
                                        providerProfileMessage = w.t(
                                            "Choose that profile to edit it, or enter a different name.",
                                            "Выберите этот профиль, чтобы изменить его, или укажите другое название.",
                                            "Alege acel profil pentru a-l edita sau introdu alt nume.",
                                        )
                                        return@LessonOutlinedButton
                                    }
                                    val key = remoteKey.ifBlank { readSelectedKey().orEmpty() }
                                    if (key.isBlank()) providerProfileMessage = keyUnavailable
                                    else runCatching {
                                        RemoteAiConfigStore.saveNamed(context, name, remoteEndpoint, remoteModel, key,
                                            replaceExisting = replacing)
                                        selectedProviderName = name
                                        selectedDiaryProvider = false
                                        remoteKey = ""
                                        revealSavedKey = false
                                    }.onSuccess {
                                        providerProfileMessage = w.t("Provider profile saved securely.", "Профиль провайдера сохранён в защищённом виде.", "Profilul furnizorului a fost salvat securizat.")
                                    }.onFailure {
                                        providerProfileMessage = w.t("Could not save this profile.", "Не удалось сохранить профиль.", "Profilul nu a putut fi salvat.")
                                    }
                                }
                            ) { Text(w.t("Save profile", "Сохранить профиль", "Salvează profilul"), maxLines = 1) }
                            if (state.remoteConfigured && selectedProviderName == null && !selectedDiaryProvider) {
                                LessonTextButton(enabled = canEditRemote, onClick = {
                                    vm.clearRemoteConfig()
                                    usePreset("", "")
                                    providerName = ""
                                }) { Text(w.t("Remove", "Удалить", "Șterge")) }
                            }
                        }
                    }
                    val managingActive = selectedProviderName == null && !selectedDiaryProvider && matchesSavedEndpoint
                    val providerNotice = providerProfileMessage ?: keyUnavailable.takeIf {
                        managingActive && !state.remoteConfigured && remoteKey.isBlank()
                    }
                    providerNotice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (state.remoteConfigured && managingActive) {
                        Text(w.t("✓ Provider and API key saved securely on this phone. The key is hidden; enter a new one above to replace it.", "✓ Провайдер и API-ключ сохранены на этом телефоне. Ключ скрыт; введите новый выше, чтобы заменить его.", "✓ Furnizorul și cheia API sunt salvate securizat pe acest telefon. Cheia este ascunsă; introdu una nouă pentru înlocuire."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            LessonCheckbox(state.remoteEnabled, { vm.setRemoteEnabled(it) }, enabled = !state.busy)
                            Text(w.t("Use this provider", "Использовать этот API", "Folosește acest API"))
                        }
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            LessonCheckbox(remoteConsent, { remoteConsent = it })
                            Text(w.t("I agree to send this question, relevant chat history, lesson context, selected RAG excerpts and up to two textbook page images for visual answers.", "Разрешаю отправить провайдеру вопрос, релевантную историю, контекст урока, фрагменты RAG и до двух изображений страниц учебника для визуальных ответов.", "Sunt de acord să trimit întrebarea, istoricul relevant, contextul lecției, fragmentele RAG și până la două imagini de pagini pentru răspunsuri vizuale."), style = MaterialTheme.typography.bodySmall)
                        }
                        Text(w.t("Only the selected question and enabled source excerpts are sent when you ask. Check the provider’s privacy policy and age requirements.", "При запросе отправляются только выбранный вопрос и включённые фрагменты источников. Проверьте политику конфиденциальности и возрастные условия провайдера.", "La întrebare sunt trimise doar întrebarea și fragmentele selectate. Verifică politica de confidențialitate și cerințele de vârstă."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                        }
                    }
                }
            }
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
                    Text(w.t("Recommended models for this phone", "Рекомендуемые модели для этого телефона", "Modele recomandate pentru acest telefon"), style = MaterialTheme.typography.titleMedium)
                    val recommendations = vm.recommendedModels
                    if (recommendations.isEmpty()) {
                        Text(w.t("No one-tap model is recommended for this device's RAM, storage, or 64-bit runtime. You can still import a compatible model manually.", "Для этого объёма памяти, свободного места или 64-битной среды сейчас нет модели для установки в один тап. Совместимую модель можно импортировать вручную.", "Nu este recomandat un model cu instalare directă pentru memoria, spațiul sau mediul 64-bit al acestui dispozitiv. Poți importa manual un model compatibil."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    recommendations.forEach { model ->
                        val modelInstalled = state.modelBytes == model.sizeBytes && state.digest.equals(model.sha256, ignoreCase = true)
                        Text(model.title, style = MaterialTheme.typography.titleSmall)
                        Text("${model.sizeBytes / (1024 * 1024)} MB · ${model.license} · MediaPipe .task", style = MaterialTheme.typography.bodySmall)
                        Text(w.t("Needs at least 4 GB RAM and about 800 MB free storage. Download is resumable and checked against SHA-256. Model quality and speed depend on phone; Russian performance has not been benchmarked in Lesson.", "Нужно не менее 4 ГБ ОЗУ и около 800 МБ свободного места. Загрузка возобновляется и проверяется по SHA-256. Качество и скорость зависят от телефона; русский язык в Lesson ещё не тестировался.", "Necesită cel puțin 4 GB RAM și aproximativ 800 MB liberi. Descărcarea poate fi reluată și verificată SHA-256. Calitatea și viteza depind de telefon; rusa nu a fost evaluată în Lesson."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (state.downloadTotal > 0 && state.busy) {
                            LinearProgressIndicator(progress = { (state.downloadBytes.toFloat() / state.downloadTotal).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                            Text("${state.downloadBytes / (1024 * 1024)} / ${state.downloadTotal / (1024 * 1024)} MB", style = MaterialTheme.typography.labelSmall)
                        }
                        if (modelInstalled) {
                            Text(w.t("Installed · ready to use", "Установлена · готова к работе", "Instalată · gata de utilizare"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        } else {
                            LessonButton(enabled = !state.busy, onClick = { vm.downloadModel(model) }) {
                                Text(if (vm.partialDownloadBytes(model) > 0) w.t("Resume download · ", "Продолжить загрузку · ", "Reia descărcarea · ") + "${vm.partialDownloadBytes(model) / (1024 * 1024)} MB" else w.t("Download model · about 521 MiB", "Скачать модель · около 521 МиБ", "Descarcă modelul · aproximativ 521 MiB"))
                            }
                        }
                    }
                    Text(if (state.modelBytes > 0) state.modelName else w.t("Add a compatible model", "Добавьте совместимую модель", "Adaugă un model compatibil"), style = MaterialTheme.typography.titleMedium)
                    Text(w.t("Import a compatible MediaPipe .task/.bin model. GGUF files are not supported by this engine.", "Импортируйте совместимую модель MediaPipe .task/.bin. Формат GGUF этот движок не поддерживает.", "Importă un model MediaPipe .task/.bin compatibil. Acest motor nu acceptă GGUF."), style = MaterialTheme.typography.bodyMedium)
                    if (vm.maximumModelBytes < AiViewModel.MAX_MODEL_BYTES) Text(w.t("32-bit runtime: choose a model up to 512 MB.", "32-битная среда: выберите модель до 512 МБ.", "Mediu pe 32 de biți: alege un model de cel mult 512 MB."), style = MaterialTheme.typography.bodySmall)
                    Text(w.t("Device memory: ", "Память устройства: ", "Memoria dispozitivului: ") + gib(vm.memoryBytes) + " GB. " + w.t("Large models need a recent phone and enough free memory; compatibility is checked when generating.", "Крупным моделям нужен современный телефон и свободная память; совместимость проверяется при генерации.", "Modelele mari necesită un telefon recent și memorie liberă; compatibilitatea se verifică la generare."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (state.modelBytes > 0) Text("${gib(state.modelBytes)} GB · SHA-256\n${state.digest}", style = MaterialTheme.typography.bodySmall)
                    if (state.importing && state.downloadTotal == 0L) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(w.t("Installing model…", "Установка модели…", "Se instalează modelul…"), style = MaterialTheme.typography.bodySmall)
                    }
                    if (state.problem != null) Text(when (state.problem) {
                        AiProblem.STORAGE -> w.t("Not enough free storage for the download.", "Недостаточно свободного места для загрузки.", "Spațiu liber insuficient pentru descărcare.")
                        AiProblem.MEMORY -> w.t("This phone does not meet the model's minimum requirements.", "Телефон не соответствует минимальным требованиям модели.", "Telefonul nu îndeplinește cerințele minime ale modelului.")
                        AiProblem.FORMAT -> w.t("The downloaded file failed size or SHA-256 verification. The existing model was kept.", "Файл не прошёл проверку размера или SHA-256. Прежняя модель сохранена.", "Fișierul nu a trecut verificarea dimensiunii sau SHA-256. Modelul existent a fost păstrat.")
                        else -> w.t("Download or model operation failed. Check internet and retry.", "Не удалось выполнить загрузку. Проверьте интернет и повторите попытку.", "Descărcarea a eșuat. Verifică internetul și încearcă din nou.")
                    }, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    LessonOutlinedButton(enabled = !state.busy, onClick = { import.launch(arrayOf("*/*")) }) { Text(w.t("Import model", "Импорт модели", "Importă modelul")) }
                    LessonTextButton(onClick = {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://ai.google.dev/edge/mediapipe/solutions/genai/llm_inference/android"))) }
                    }) { Text(w.t("Model requirements", "Требования к модели", "Cerințe pentru model")) }
                    if (state.modelBytes > 0) LessonTextButton(enabled = !state.busy, onClick = { confirmRemove = true }) { Text(w.t("Remove model", "Удалить модель", "Șterge modelul")) }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(w.t("GPU acceleration", "Ускорение GPU", "Accelerare GPU"))
                    Text(w.t("Turn off if your model or device does not support GPU.", "Выключите, если модель или устройство не поддерживает GPU.", "Dezactivează dacă modelul sau dispozitivul nu acceptă GPU."), style = MaterialTheme.typography.bodySmall)
                }
                LessonSwitch(checked = gpu, onCheckedChange = { gpu = it }, enabled = !state.busy)
            }
        }
        item {
            AiContextButton(vm, studyContext, prompt, enabled = !state.busy, subjectId = lessonSubjectId) {
                studyContext = it
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(w.t("Read textbook pages visually", "Читать страницы учебника визуально", "Citește vizual paginile manualului"))
                    Text(w.t("Send images of up to two selected PDF pages to your provider.", "Отправить провайдеру изображения не более двух выбранных страниц PDF.", "Trimite furnizorului imagini pentru cel mult două pagini PDF selectate."), style = MaterialTheme.typography.bodySmall)
                }
                LessonSwitch(checked = visualBookPages, onCheckedChange = { visualBookPages = it },
                    enabled = !state.busy && remoteConsent && studyContext.sources.any { it.kind == AiSourceKind.TEXTBOOK })
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                LessonOutlinedButton(enabled = !state.busy && chatAttachmentUris.size < 5, onClick = { attach.launch(arrayOf("image/*", "application/pdf", "text/plain", "text/markdown", "text/csv", "application/json")) }) {
                    Text(w.t("Attach files or photos", "Прикрепить файлы или фото", "Atașează fișiere sau fotografii"))
                }
                if (chatAttachmentUris.isNotEmpty()) LessonTextButton(enabled = !state.busy, onClick = { chatAttachmentUris = emptyList() }) { Text(w.t("Clear", "Очистить", "Șterge")) }
            }
            if (chatAttachments.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    chatAttachments.forEachIndexed { index, file ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("${file.name} · ${file.mimeType}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 2)
                            LessonTextButton(enabled = !state.busy, onClick = { chatAttachmentUris = chatAttachmentUris.toMutableList().apply { removeAt(index) } }) { Text("×") }
                        }
                    }
                    if (hasVisualAttachments) Text(
                        w.t("Photos and PDF pages are sent only to the enabled remote model after cloud consent. Local models can read attached text, but cannot inspect images.", "Фото и страницы PDF отправляются в облачную модель только при включённом провайдере и согласии. Локальная модель читает текстовые файлы, но не видит изображения.", "Fotografiile și paginile PDF sunt trimise modelului la distanță doar după activarea furnizorului și acord. Modelele locale pot citi textul, dar nu pot analiza imagini."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        item {
            LessonTextField(value = prompt, onValueChange = { if (it.length <= 4000) prompt = it }, label = { Text(w.t("What are you studying?", "Что вы изучаете?", "Ce studiezi?")) }, modifier = Modifier.fillMaxWidth(), enabled = !state.busy, minLines = 3, supportingText = { Text("${prompt.length}/4000") })
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                LessonOutlinedButton(
                    enabled = chatQuestion.isNotBlank() && !state.busy && !imageSearchBusy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val query = prompt.trim()
                        imageSearchBusy = true
                        imageSearchFailed = false
                        commonsImages = emptyList()
                        scope.launch {
                            val images = runCatching { withContext(Dispatchers.IO) { WikimediaImageSearch.search(query) } }
                            commonsImages = images.getOrDefault(emptyList())
                            imageSearchFailed = images.isFailure
                            imageSearchBusy = false
                        }
                    }
                ) { Text(w.t("Find images / portraits", "Найти изображения / портреты", "Caută imagini / portrete")) }
                LessonTextButton(
                    enabled = canAsk && !state.busy && !imageSearchBusy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        showResult = true
                        lastSentAttachmentNames = chatAttachments.map { it.name }
                        vm.generate(chatQuestion, gpu, lessonContext = lessonContext, subjectId = lessonSubjectId,
                            allowRemote = remoteConsent, includeVisualBookPages = visualBookPages, attachments = chatAttachments,
                            context = studyContext, mode = AiMode.EXPLAIN_TOPIC, readerPage = selectedPage)
                        chatAttachmentUris = emptyList()
                    }
                ) { Text(w.t("Explain visually", "Показать визуально", "Explică vizual")) }
            }
            Text(w.t("The image search phrase is sent to Wikimedia Commons. Image author and license are shown with each result.", "Фраза поиска отправляется в Wikimedia Commons. Автор и лицензия показаны у каждого изображения.", "Expresia de căutare este trimisă la Wikimedia Commons. Autorul și licența apar pentru fiecare rezultat."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (imageSearchBusy) item { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(w.t("Searching freely licensed images…", "Ищем свободно лицензированные изображения…", "Se caută imagini cu licență liberă…")) }
        if (imageSearchFailed) item { Text(w.t("Image search failed. Check your internet connection and retry.", "Не удалось выполнить поиск. Проверьте интернет и повторите попытку.", "Căutarea a eșuat. Verifică internetul și încearcă din nou."), color = MaterialTheme.colorScheme.error) }
        items(commonsImages) { image ->
            val bitmap = remember(image.imageBytes) { BitmapFactory.decodeByteArray(image.imageBytes, 0, image.imageBytes.size)?.asImageBitmap() }
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    bitmap?.let { Image(it, contentDescription = image.title, modifier = Modifier.fillMaxWidth().height(210.dp).clip(RoundedCornerShape(18.dp)), contentScale = ContentScale.Fit) }
                    Text(image.title, style = MaterialTheme.typography.titleSmall)
                    Text(w.t("Author: ", "Автор: ", "Autor: ") + image.author + " · " + w.t("License: ", "Лицензия: ", "Licență: ") + image.license, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LessonTextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(image.descriptionUrl))) } }) { Text(w.t("Source and reuse terms", "Источник и условия использования", "Sursa și condițiile de utilizare")) }
                }
            }
        }
        item {
            if (state.busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(if (state.stopping) w.t("Stopping safely…", "Безопасная остановка…", "Se oprește în siguranță…") else if (state.importing) w.t("Importing: ", "Импорт: ", "Se importă: ") + "${state.copiedBytes / 1048576} MB" else if (state.retrying && state.retryAttempt == 0) w.t("This model cannot read images; continuing with textbook text.", "Эта модель не читает изображения; продолжаю по тексту учебника.", "Acest model nu poate citi imagini; continui folosind textul manualului.") else if (state.retrying) w.t("Connection issue · retry ${state.retryAttempt} in ${state.retryDelayMillis / 1000}s", "Проблема соединения · попытка ${state.retryAttempt} через ${state.retryDelayMillis / 1000} с", "Problemă de conexiune · încercarea ${state.retryAttempt} în ${state.retryDelayMillis / 1000}s") else if (state.remoteEnabled) w.t("Waiting for AI provider…", "Ожидаем ответ AI API…", "Se așteaptă răspunsul furnizorului AI…") else w.t("Generating on this device…", "Генерация на устройстве…", "Generare pe dispozitiv…"), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                LessonTextButton(enabled = !state.stopping, onClick = vm::cancel) { Text(w.t("Stop", "Остановить", "Oprește")) }
            } else LessonButton(onClick = {
                showResult = true
                lastSentAttachmentNames = chatAttachments.map { it.name }
                vm.generate(chatQuestion, gpu, lessonContext = lessonContext, subjectId = lessonSubjectId,
                    allowRemote = remoteConsent, includeVisualBookPages = visualBookPages, attachments = chatAttachments,
                    context = studyContext, readerPage = selectedPage)
                chatAttachmentUris = emptyList()
            }, enabled = canAsk) { Text(if (state.remoteEnabled && remoteConsent) w.t("Ask provider", "Спросить AI API", "Întreabă furnizorul") else w.t("Ask locally", "Спросить локально", "Întreabă local")) }
        }
        state.problem?.let { problem -> item {
            Text(when (problem) {
                AiProblem.STORAGE -> w.t("Not enough storage. Free space and retry; the previous model is intact.", "Недостаточно места. Освободите память и повторите; прежняя модель сохранена.", "Spațiu insuficient. Eliberează spațiu și reîncearcă; modelul anterior este păstrat.")
                AiProblem.FORMAT -> w.t("This file is incomplete, too large, or not a compatible model file.", "Файл неполный, слишком большой или имеет неподдерживаемый формат.", "Fișierul este incomplet, prea mare sau într-un format incompatibil.")
                AiProblem.IMPORT -> w.t("Could not read or store the file. Choose a local file and try again.", "Не удалось прочитать или сохранить файл. Выберите локальный файл и повторите.", "Fișierul nu a putut fi citit sau salvat. Alege un fișier local și reîncearcă.")
                AiProblem.PROMPT -> if (state.errorDetail == "CONTEXT_SOURCE_UNAVAILABLE") w.t(
                    "A selected source could not be read. Check the file and page or change Study context, then retry.",
                    "Не удалось прочитать выбранный источник. Проверьте файл и страницу или измените учебный контекст и повторите вопрос.",
                    "O sursă selectată nu a putut fi citită. Verifică fișierul și pagina sau modifică contextul de studiu și reîncearcă.",
                ) else w.t("The question exceeds this model's context. Shorten it and retry.", "Вопрос превышает контекст модели. Сократите его и повторите.", "Întrebarea depășește contextul modelului. Scurteaz-o și reîncearcă.")
                AiProblem.MEMORY -> w.t("Not enough memory. Close other apps or import a smaller model.", "Недостаточно оперативной памяти. Закройте другие приложения или импортируйте меньшую модель.", "Memorie insuficientă. Închide alte aplicații sau importă un model mai mic.")
                AiProblem.REMOTE_CONFIG -> w.t("Could not save provider settings. Check the HTTPS URL and API key.", "Не удалось сохранить настройки API. Проверьте HTTPS-адрес и ключ.", "Setările API nu au putut fi salvate. Verifică adresa HTTPS și cheia.")
                AiProblem.REMOTE_CONSENT -> w.t("Enable the cloud-sharing consent above to continue this remote request.", "Чтобы продолжить облачный запрос, включите согласие выше.", "Activează acordul de trimitere în cloud de mai sus pentru a continua.")
                AiProblem.ATTACHMENT -> w.t("This attachment could not be read, is too large, or needs an enabled remote vision model and cloud consent.", "Не удалось прочитать вложение, его размер превышен или для изображения нужны включённая облачная vision-модель и согласие.", "Atașamentul nu poate fi citit, este prea mare sau necesită un model vision la distanță și acordul pentru cloud.")
                AiProblem.INFERENCE -> w.t("The model could not run. Check the model format, disable GPU, or try a smaller model.", "Не удалось запустить модель. Проверьте формат, выключите GPU или попробуйте меньшую модель.", "Modelul nu a putut rula. Verifică formatul, dezactivează GPU sau încearcă un model mai mic.")
            }, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            state.errorDetail?.takeUnless { it == "CONTEXT_SOURCE_UNAVAILABLE" }?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        } }
        if (showResult && state.sources.isNotEmpty()) item {
            Text(w.t("Study sources used", "Учебные источники", "Surse de studiu folosite"), style = MaterialTheme.typography.titleMedium)
            state.sources.forEach { source ->
                val citationTitle = buildString {
                    source.sourceId?.let { append("[$it] ") }
                    append(source.title)
                    source.pageNumber?.let { append(" · PDF $it") }
                    source.printedPage?.let { append(" · ${w.t("Printed", "Печатная", "Tipărită")} $it") }
                }
                if (source.bookId != null && source.pageNumber != null) {
                    LessonTextButton(onClick = { onOpenBook(source.bookId, source.pageNumber) }) { Text(citationTitle) }
                } else Text(citationTitle, style = MaterialTheme.typography.titleSmall)
                Text(source.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
            }
        }
        if (showResult && state.retrievalAttempted && !state.busy && state.sources.isEmpty()) item {
            Text(w.t("No relevant study excerpts were added. Try a more specific question.", "Подходящие фрагменты не найдены. Попробуйте более конкретный вопрос.", "Nu au fost găsite fragmente relevante. Încearcă o întrebare mai precisă."), style = MaterialTheme.typography.bodySmall)
        }
        if (showResult && state.stopped && !state.busy) item {
            Text(w.t("Stopped. Any response shown may be incomplete.", "Остановлено. Показанный ответ может быть неполным.", "Oprit. Răspunsul afișat poate fi incomplet."), color = MaterialTheme.colorScheme.onSurfaceVariant)
            LessonButton(enabled = state.studySession?.pendingQuestion?.isNotBlank() == true || prompt.isNotBlank(), onClick = {
                vm.resumePending(gpu, false, allowRemote = remoteConsent, includeVisualBookPages = visualBookPages)
            }) { Text(w.t("Continue request", "Продолжить запрос", "Continuă cererea")) }
        }
        if (showResult && state.answer.isNotBlank()) item {
            Text(w.t("Model response", "Ответ модели", "Răspunsul modelului"), style = MaterialTheme.typography.titleMedium)
            if (lastSentAttachmentNames.isNotEmpty()) Text(w.t("Attached: ", "Вложено: ", "Atașat: ") + lastSentAttachmentNames.joinToString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!state.busy && state.problem == null) AiVisualizationParser.parse(state.answer)?.let { AiAnswerVisualization(it) }
            LessonMarkdown(state.answer, preview = state.busy || state.stopped || state.problem != null)
        }
        item { Text(w.t("Model answers may be wrong. Check calculations and sources. This session stays in memory and is not included in backups.", "Модель может ошибаться. Проверяйте вычисления и источники. Сеанс хранится в памяти и не включается в резервные копии.", "Modelul poate greși. Verifică calculele și sursele. Sesiunea se păstrează în memorie și nu este inclusă în copiile de siguranță."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { Spacer(Modifier.height(80.dp)) }
    }
    if (confirmRemove) LessonDialog(onDismissRequest = { confirmRemove = false }, title = { Text(w.t("Remove local model?", "Удалить локальную модель?", "Ștergi modelul local?")) }, text = { Text(w.t("School data is kept. You can import a model again later.", "Учебные данные сохранятся. Позже можно снова импортировать модель.", "Datele școlare sunt păstrate. Poți importa din nou un model mai târziu.")) }, confirmButton = { LessonTextButton(onClick = { confirmRemove = false; vm.removeModel() }) { Text(w.delete) } }, dismissButton = { LessonTextButton(onClick = { confirmRemove = false }) { Text(w.cancel) } })
}

private fun gib(bytes: Long) = String.format(Locale.getDefault(), "%.1f", bytes / 1073741824.0)

internal fun describeChatAttachment(context: android.content.Context, uri: Uri): AiChatAttachment {
    var name = uri.lastPathSegment?.substringAfterLast('/')?.take(160).orEmpty().ifBlank { "attachment" }
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) name = cursor.getString(0)?.take(160).orEmpty().ifBlank { name }
        }
    }
    val mime = context.contentResolver.getType(uri).orEmpty().ifBlank {
        when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "pdf" -> "application/pdf"
            "txt", "md", "csv", "json" -> "text/plain"
            else -> "application/octet-stream"
        }
    }
    return AiChatAttachment(uri.toString(), name, mime)
}
