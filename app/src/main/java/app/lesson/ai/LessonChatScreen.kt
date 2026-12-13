package app.lesson.ai

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.testTag
import app.lesson.visual.VisualLessonCard
import app.lesson.visual.VisualSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.lesson.data.StudyAnalyticsRepository
import app.lesson.data.BookEntity
import app.lesson.data.LessonDatabase
import java.io.File
import app.lesson.system.WearChatPhone
import app.lesson.library.LocalDocumentText
import app.lesson.ui.LessonDropdownMenu
import app.lesson.ui.LessonDropdownMenuItem
import app.lesson.ui.LessonOverflowMenu
import app.lesson.ui.LessonOverflowMenuSection
import app.lesson.ui.LessonButton
import app.lesson.ui.LessonCheckbox
import app.lesson.ui.LessonExpansionArrow
import app.lesson.ui.LessonFilterChip
import app.lesson.ui.LessonIconButton
import app.lesson.ui.LessonOutlinedButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LessonViewModel
import app.lesson.ui.LocalLessonReducedMotion
import app.lesson.ui.LocalWords
import app.lesson.ui.Words
import app.lesson.ui.accentAgainst
import app.lesson.ui.cameraPermissionDenied
import app.lesson.ui.lessonTabShape
import app.lesson.ui.rememberLessonCameraRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.util.UUID

private data class ChatModelChoice(
    val id: String, val label: String, val remote: Boolean, val profile: String? = null,
    val endpoint: String = "", val modelId: String = "",
) {
    val accessKey get() = "$id|$endpoint|$modelId"
}

internal const val LESSON_CHAT_AI_KEY = "lesson-standalone-chat"

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun LessonChatScreen(
    onManageProvider: () -> Unit,
    onStudyPack: (() -> Unit)? = null,
    initialPrompt: String? = null,
    initialChatId: String? = null,
    onSolveMath: ((String, String?) -> Unit)? = null,
    smartToday: SmartTodayTutorContext? = null,
    smartTodayHeader: (@Composable (Boolean, @Composable () -> Unit) -> Unit)? = null,
    smartTodayActions: SmartTodayTutorActions? = null,
    onOpenTextbook: ((Long, Int) -> Unit)? = null,
    smartTodayActionBusy: Boolean = false,
    onClose: (() -> Unit)? = null,
    welcomeQuestion: ((String) -> String)? = null,
) {
    val context = LocalContext.current
    val store = remember(context) { LessonChatStore(context) }
    val storedChats: List<LessonChat>? by store.chats.collectAsStateWithLifecycle(initialValue = null)
    val chats = storedChats.orEmpty()
    val scope = rememberCoroutineScope()
    val vm: AiViewModel = viewModel(key = LESSON_CHAT_AI_KEY)
    LaunchedEffect(vm) { vm.refreshChatProvider() }
    var selected by rememberSaveable(initialChatId, initialPrompt) {
        mutableStateOf(initialChatId ?: UUID.randomUUID().toString())
    }
    val chatId = smartToday?.chatId ?: selected
    val conversation = chats.firstOrNull { it.id == chatId }
    val openingQuestion = if (smartToday == null && initialPrompt == null && initialChatId == null &&
        conversation?.turns.isNullOrEmpty()
    ) welcomeQuestion?.invoke(chatId) else null
    val state = rememberSaveableStateHolder()
    val body: @Composable () -> Unit = {
        state.SaveableStateProvider(chatId) {
            LessonChatConversation(
                chatId, conversation, storedChats != null, store, scope, vm, onManageProvider, onStudyPack,
                initialPrompt, onSolveMath, smartToday, smartTodayHeader, smartTodayActions,
                onOpenTextbook, smartTodayActionBusy, openingQuestion,
            )
        }
    }
    if (smartToday == null && initialPrompt == null) {
        val newChat = {
            if (conversation == null) state.removeState(chatId)
            selected = UUID.randomUUID().toString()
        }
        LessonChatHistory(
            chats, chatId, store, onOpenChat = { selected = it }, onNewChat = newChat,
            onClose = onClose?.let { close -> { newChat(); close() } }, content = body,
        )
    } else body()
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun LessonChatConversation(
    chatId: String,
    conversation: LessonChat?,
    historyReady: Boolean,
    store: LessonChatStore,
    scope: CoroutineScope,
    vm: AiViewModel,
    onManageProvider: () -> Unit,
    onStudyPack: (() -> Unit)?,
    initialPrompt: String?,
    onSolveMath: ((String, String?) -> Unit)?,
    smartToday: SmartTodayTutorContext?,
    smartTodayHeader: (@Composable (Boolean, @Composable () -> Unit) -> Unit)?,
    smartTodayActions: SmartTodayTutorActions?,
    onOpenTextbook: ((Long, Int) -> Unit)?,
    smartTodayActionBusy: Boolean,
    openingQuestion: String?,
) {
    val context = LocalContext.current
    val w = LocalWords.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val composerFocus = remember { FocusRequester() }
    val localBookScope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val reducedMotion = LocalLessonReducedMotion.current
    if (conversation?.fromWear == true) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(conversation.turns, key = { it.id }) { turn ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(turn.question, style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary)
                    LessonMarkdown(turn.answer)
                }
            }
        }
        return
    }
    val model by vm.state.collectAsStateWithLifecycle()
    val studyAnalytics = remember(context) { StudyAnalyticsRepository(context) }
    var activeTurn by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var localBookJob by remember { mutableStateOf<Job?>(null) }
    var localBookScan by remember { mutableStateOf<BookScanProgress?>(null) }
    var storageError by remember { mutableStateOf(false) }
    var selectedModel by rememberSaveable { mutableStateOf<String?>(null) }
    var modelMenuOpen by remember { mutableStateOf(false) }
    val providerCatalogFlow = remember(context) { RemoteAiConfigStore.observeCatalog(context) }
    val providerCatalog by providerCatalogFlow.collectAsStateWithLifecycle(
        initialValue = remember(context) { RemoteAiConfigStore.catalog(context) },
    )
    val defaultRemote = providerCatalog.active
    val named = providerCatalog.named
    val choices = buildList {
        if (model.modelName.isNotBlank()) add(ChatModelChoice("local", model.modelName, false))
        if (model.remoteEnabled && defaultRemote != null) add(ChatModelChoice(
            "cloud", defaultRemote.model, true, endpoint = defaultRemote.endpoint, modelId = defaultRemote.model))
        named.forEach { profile -> add(ChatModelChoice("named:${profile.name}", "${profile.name} · ${profile.model}", true,
            profile.name, profile.endpoint, profile.model)) }
    }
    val chosenId = if (smartToday != null) smartTodayActions?.chatModelId else selectedModel
    val choice = choices.firstOrNull { it.id == chosenId } ?: choices.firstOrNull()

    val turns = conversation?.turns.orEmpty()
    val savedContext = smartToday?.studyContext(conversation?.context, w.language)
        ?: conversation?.context ?: AiStudyContext()
    val lessonVm: LessonViewModel = viewModel()
    val loadedBooks by lessonVm.books.collectAsStateWithLifecycle()
    val allBooks = loadedBooks.orEmpty()
    val homeworkId = smartToday?.homeworkId
    val homeworkPage by produceState<AiSourceRef?>(null, homeworkId, smartToday?.assignment, allBooks) {
        value = null
        if (homeworkId != null && allBooks.isNotEmpty()) {
            val database = LessonDatabase.get(context)
            val task = database.dao().homeworkForContext(homeworkId)
            if (task != null) {
                val lookup = HomeworkPageLookup(context, database)
                try {
                    value = lookup.find(task).exact.singleOrNull()?.takeIf { lookup.canOpen(task, it) }?.source
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    // The textbook picker is still available if the document provider is unavailable.
                }
            }
        }
    }
    var dismissedPage by rememberSaveable(chatId) { mutableStateOf<String?>(null) }
    val automaticPage = homeworkPage?.takeIf { source ->
        source.id != dismissedPage && savedContext.sources.none { it.kind == AiSourceKind.TEXTBOOK } &&
            savedContext.sources.size < AiContextEngine.MAX_SELECTED
    }
    val studyContext = automaticPage?.let { savedContext.copy(sources = savedContext.sources + it) } ?: savedContext
    var draft by rememberSaveable(chatId) { mutableStateOf(initialPrompt.orEmpty()) }
    var requestVisual by rememberSaveable(chatId) { mutableStateOf(false) }
    var attachedScene by rememberSaveable(chatId) { mutableStateOf<String?>(null) }
    var attachmentUris by rememberSaveable(chatId) { mutableStateOf(emptyList<String>()) }
    var bookPickerOpen by rememberSaveable(chatId) { mutableStateOf(false) }
    var attachmentError by remember(chatId) { mutableStateOf<String?>(null) }
    val photoError = w.t("Could not add the photo. You can choose one from your gallery.",
        "Не удалось добавить фото. Можно выбрать его из галереи.", "Fotografia nu a putut fi adăugată. Poți alege una din galerie.")
    val fileError = w.t("Could not read the selected file.", "Не удалось прочитать выбранный файл.", "Fișierul selectat nu a putut fi citit.")
    var pendingPhoto by rememberSaveable(chatId) { mutableStateOf<String?>(null) }
    val camera = remember {
        object : ActivityResultContracts.TakePicture() {
            override fun createIntent(context: Context, input: Uri): Intent = super.createIntent(context, input).apply {
                clipData = ClipData.newRawUri("Lesson photo", input)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
        }
    }
    val capturePhoto = rememberLauncherForActivityResult(camera) { captured ->
        pendingPhoto?.let { name ->
            val photo = File(context.filesDir, "chat-images/$name")
            if (captured && photo.length() > 0 && attachmentUris.size < 5) {
                attachmentUris = attachmentUris + FileProvider.getUriForFile(context, "${context.packageName}.files", photo).toString()
            } else {
                photo.delete()
                if (captured) attachmentError = photoError
            }
        }
        pendingPhoto = null
    }
    fun takePhoto() {
        if (attachmentUris.size >= 5) return
        attachmentError = null
        val name = "photo-${UUID.randomUUID()}.jpg"
        val folder = File(context.filesDir, "chat-images")
        pendingPhoto?.let { previous -> File(folder, previous).delete() }
        val photo = File(folder, name)
        runCatching {
            folder.mkdirs()
            check(photo.createNewFile())
            pendingPhoto = name
            capturePhoto.launch(FileProvider.getUriForFile(context, "${context.packageName}.files", photo))
        }.onFailure {
            pendingPhoto = null
            photo.delete()
            attachmentError = photoError
        }
    }
    val requestChatPhoto = rememberLessonCameraRequest(::takePhoto) { attachmentError = w.cameraPermissionDenied() }
    val draftAttachments = remember(attachmentUris, w.language) {
        attachmentUris.map { item ->
            val uri = Uri.parse(item)
            val attachment = describeChatAttachment(context, uri)
            if (uri.authority == "${context.packageName}.files" && uri.pathSegments.firstOrNull() == "chat-images") {
                attachment.copy(name = w.t("Photo", "Фото", "Fotografie"))
            } else attachment
        }
    }
    val pickDocuments = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val selectedUris = uris.distinct().filter { it.toString() !in attachmentUris }
            .take((5 - attachmentUris.size).coerceAtLeast(0))
        if (selectedUris.isNotEmpty()) scope.launch {
            for (uri in selectedUris) {
                if (attachmentUris.size >= 5) break
                try {
                    val saved = withContext(Dispatchers.IO) { retainChatDocument(context, uri) }
                    if (attachmentUris.size < 5 && saved.toString() !in attachmentUris) {
                        attachmentUris = attachmentUris + saved.toString()
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    attachmentError = fileError
                }
            }
        }
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && attachmentUris.size < 5) scope.launch {
            try {
                val saved = withContext(Dispatchers.IO) { copyStudyPhoto(context, uri) }
                if (attachmentUris.size < 5 && saved.toString() !in attachmentUris) attachmentUris = attachmentUris + saved.toString()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                attachmentError = photoError
            }
        }
    }
    val list = rememberLazyListState()
    var chatCloudAccess by rememberSaveable(chatId) { mutableStateOf<ChatCloudAccess?>(null) }
    val cloudAccess = (if (smartToday != null) smartTodayActions?.cloudAccess else chatCloudAccess)
        ?.takeIf { it.provider == choice?.accessKey }
    var analyticsRemoteConsent by remember(chatId, choice?.accessKey) { mutableStateOf(false) }
    val allowRemote = choice?.remote == true && cloudAccess != null
    val historyConsent = cloudAccess?.history == true
    var consentDialogOpen by rememberSaveable(chatId, choice?.accessKey) { mutableStateOf(false) }
    var pendingCloudTurn by remember(chatId, choice?.accessKey) { mutableStateOf<ChatTurn?>(null) }
    val appActionDraft = remember(draft, smartToday != null) {
        if (smartToday == null) LessonChatAppActions.intent(draft) else null
    }
    val hasBookContext = remember(studyContext, allBooks, smartToday?.subjectId) {
        studyContext.sources.any { it.kind == AiSourceKind.TEXTBOOK } ||
            studyContext.withAutomaticStudyTextbook(allBooks, smartToday?.subjectId).textbook != null
    }
    fun wantsBookImages(question: String): Boolean =
        isTextbookImageRequest(question, smartToday != null && hasBookContext)

    val imageDraft = LessonImageSearch.queryFor(draft).takeUnless { wantsBookImages(draft) }
    val analyticsDraft = remember(draft, smartToday != null) { if (smartToday == null) StudyTimeChat.parse(draft) else null }
    val readyToSend = (smartToday == null || historyReady) && choice != null && !model.busy && !smartTodayActionBusy && !saving
    val canSend = readyToSend && (choice?.remote != true || allowRemote)
    val currentTurn = activeTurn
    val isCurrentChatBusy = model.busy && turns.any { it.id == currentTurn }
    val previousSolid = turns.lastOrNull { it.visual?.kind?.solid == true }?.visual
    val previousScene = turns.lastOrNull { it.visual != null }?.visual
    val canUseLocalAction = !model.busy && !saving
    fun localSceneEdit(question: String, scene: VisualSpec?): VisualSpec? = when {
        asksToShowSection(question) && referencesSection(question) -> scene?.withSection()
        asksForDiagonals(question) -> scene?.withDiagonals()
        else -> null
    }
    fun saveContext(updated: AiStudyContext) {
        saving = true
        storageError = false
        scope.launch {
            try { store.setContext(chatId, updated) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { storageError = true }
            finally { saving = false }
        }
    }
    fun canSendPhotoOnly(attachments: List<AiChatAttachment>): Boolean =
        readyToSend && choice?.remote == true && !allowRemote && attachments.isDirectPhotoMessage()

    val hasLibraryPdf = remember(allBooks) { allBooks.any(BookEntity::isHomeworkPdf) }
    fun priorBookTurn(question: String): ChatTurn? = if (studyFollowUp(question)) {
        turns.lastOrNull { it.answer.isNotBlank() && !it.tutorOpening }
            ?.takeIf { turn -> turn.context.sources.any { it.kind == AiSourceKind.TEXTBOOK } }
    } else null
    fun bookTopic(question: String): String =
        smartToday?.assignment ?: priorBookTurn(question)?.let { it.context.topic.ifBlank { it.question } } ?: studyContext.topic
    fun searchesLibrary(question: String, attachments: List<AiChatAttachment>): Boolean =
        hasLibraryPdf && attachments.isEmpty() && (if (smartToday != null) {
            shouldLookUpStudyMaterial(question, bookTopic(question), hasBookContext)
        } else shouldLookUpChatMaterial(question, bookTopic(question), studyContext.textbook != null))
    fun needsOriginalMathPage(question: String): Boolean {
        val preferred = studyContext.withAutomaticStudyTextbook(allBooks, smartToday?.subjectId, question).textbook
        val title = allBooks.firstOrNull { it.id == preferred?.id }?.title.orEmpty()
        return isMathTextbook(smartToday?.subject ?: studyContext.subject, title) &&
            (hasExplicitWholeBookTargets(question) || textbookExerciseNumber(question, bookTopic(question)) != null)
    }
    fun canReadBookLocally(question: String, attachments: List<AiChatAttachment>): Boolean =
        historyReady && canUseLocalAction &&
            (!canSend || choice?.remote == false && needsOriginalMathPage(question)) && !smartTodayActionBusy &&
            LessonChatScheduling.intent(question) == null &&
            (smartToday != null || LessonChatScheduling.studyFollowUp(question) == null &&
                LessonChatAppActions.intent(question) == null && StudyTimeChat.parse(question) == null) &&
            searchesLibrary(question, attachments)

    fun send(turn: ChatTurn, isNew: Boolean, photoAction: Boolean = false) {
        val photoOnly = photoAction && !turn.tutorOpening && canSendPhotoOnly(turn.attachments)
        val localBook = !turn.quizRequest && !turn.flashcardRequest && !turn.visualRequest &&
            canReadBookLocally(turn.question, turn.attachments)
        val appAction = LessonChatAppActions.intent(turn.question).takeIf { smartToday == null && !photoOnly }
        val scheduling = if (!photoOnly && appAction == null) {
            LessonChatScheduling.intent(turn.question) ?: LessonChatScheduling.studyFollowUp(turn.question).takeIf {
                smartToday == null && !turn.visualRequest && !turn.quizRequest && !turn.flashcardRequest &&
                    turns.none { previous -> previous.scheduleProposal != null }
            }
        } else null
        val imageQuery = LessonImageSearch.queryFor(turn.question).takeIf { !photoOnly && scheduling == null && appAction == null && !wantsBookImages(turn.question) }
        val analytics = StudyTimeChat.parse(turn.question).takeIf { !photoOnly && smartToday == null && imageQuery == null && scheduling == null && appAction == null }
        val sceneEdit = if (analytics == null && !photoOnly) localSceneEdit(turn.question, turn.visualContext) else null
        val regularBook = smartToday == null && !photoOnly && scheduling == null && appAction == null &&
            analytics == null && imageQuery == null && sceneEdit == null &&
            !turn.visualRequest && !turn.quizRequest && !turn.flashcardRequest && searchesLibrary(turn.question, turn.attachments)
        val topic = bookTopic(turn.question)
        val requestContext = when {
            photoOnly -> AiStudyContext(language = w.language)
            smartToday != null -> studyContext.withAutomaticStudyTextbook(allBooks, smartToday.subjectId, turn.question)
            regularBook -> {
                val previous = priorBookTurn(turn.question)?.context?.sources?.firstNotNullOfOrNull { ref ->
                    ref.objectId.toLongOrNull()?.takeIf { ref.kind == AiSourceKind.TEXTBOOK }
                }
                studyContext.copy(
                    topic = topic.ifBlank { turn.question }.take(240),
                    textbook = studyContext.textbook ?: previous?.let { ChatTextbook(it, fullScan = false) },
                ).withAutomaticStudyTextbook(allBooks, null, turn.question)
            }
            else -> studyContext
        }
        val clarifyHomework = !photoOnly && !turn.tutorOpening && turn.attachments.isEmpty() &&
            scheduling == null && appAction == null && analytics == null && imageQuery == null && sceneEdit == null &&
            needsHomeworkLocation(turn.question, topic, requestContext.sources)
        if (!canSend && !photoOnly && !localBook && !clarifyHomework &&
            (!canUseLocalAction || (analytics == null && sceneEdit == null && imageQuery == null && appAction == null))
        ) return
        saving = true
        storageError = false
        val history = if (photoOnly || localBook || scheduling != null || analytics != null ||
            (allowRemote && !historyConsent)
        ) emptyList() else turns.filter {
            it.id != turn.id && StudyTimeChat.parse(it.question) == null
        }.map(ChatTurn::withQuizEvidence)
        val recentAttachments = if (smartToday == null || turn.tutorOpening) emptyList() else history.asReversed()
            .firstOrNull { it.answer.isNotBlank() && it.attachments.isNotEmpty() }?.attachments.orEmpty()
        val explainRemotely = choice?.remote == true && analyticsRemoteConsent
        val canExplain = choice != null && (!choice.remote || explainRemotely)
        val job = (if (localBook) localBookScope else scope).launch {
            try {
                val localMatches = if (!clarifyHomework && localBook && (smartToday != null || regularBook)) {
                    AiLibraryContext(context, LessonDatabase.get(context)).readChatTextbooks(
                        requestContext, turn.question, topic, smartToday?.subjectId, includeImageOnlyPages = true,
                        onProgress = { processed, total -> localBookScan = BookScanProgress(processed, total) },
                    )
                } else emptyList()
                if (turn.tutorOpening && localBook && localMatches.isEmpty()) return@launch
                val savedTurn = if (analytics == null && appAction == null) turn.copy(context = requestContext) else turn.copy(
                    context = AiStudyContext(), visualRequest = false, visualContext = null,
                )
                if (isNew && turn.tutorOpening) {
                    if (!store.addOpening(chatId, savedTurn)) return@launch
                } else store.saveTurn(chatId, savedTurn)
                if (isNew && !turn.tutorOpening) {
                    draft = ""
                    requestVisual = false
                    attachedScene = null
                    attachmentUris = emptyList()
                }
                if (smartTodayActions?.isCurrentStep?.invoke() == false) {
                    store.interrupt(chatId, turn.id, "", "CANCELLED")
                    return@launch
                }
                if (clarifyHomework || localBook && (smartToday != null || regularBook)) {
                    val excerpt = localMatches.firstNotNullOfOrNull { it.text.trim().takeIf(String::isNotBlank) }
                    val answer = when {
                        clarifyHomework || (localMatches.isEmpty() && requestsTextbookHomework(turn.question)) -> w.t(
                            "Which exercise are you working on? Give me the number and page or section, or attach a photo.",
                            "Какое упражнение разбираем? Напиши номер и страницу или параграф. Можно прислать фото задания.",
                            "Ce exercițiu rezolvăm? Spune numărul și pagina sau paragraful. Poți trimite și o fotografie.",
                        )
                        localMatches.isEmpty() -> w.t(
                            "I couldn’t find a matching page. What topic or section should I look for?",
                            "Я не нашёл подходящую страницу. Какую тему или параграф нужно посмотреть?",
                            "Nu am găsit o pagină potrivită. Ce subiect sau paragraf să caut?",
                        )
                        excerpt == null -> originalMathPageMessage(w)
                        else -> w.t(
                            "Found in the Lesson library", "Найдено в библиотеке Lesson", "Găsit în biblioteca Lesson",
                        ) + "\n\n" + excerpt.take(AiContextEngine.MAX_EXCERPT).lineSequence()
                            .filter(String::isNotBlank).joinToString("\n") { line ->
                                "> " + line.trim().replace("\\", "\\\\").replace("[", "\\[").replace("<", "\\<")
                            }
                    }
                    store.answer(chatId, turn.id, answer, usedSources = localMatches.mapNotNull(StudySnippet::ref))
                    return@launch
                }
                if (photoOnly) {
                    // This action grants only the photo and this message to the selected provider.
                    activeTurn = turn.id
                    vm.generate(
                        turn.question, gpu = false, allowRemote = true, requireRemote = true,
                        chatRemoteProfile = choice?.profile, context = requestContext,
                        attachments = turn.attachments, chatId = chatId,
                        saveInterrupted = { partial, reason -> store.interrupt(chatId, turn.id, partial, reason) },
                        saveAnswer = { answer -> store.answer(chatId, turn.id, answer) },
                    )
                    return@launch
                }
                if (appAction != null) {
                    activeTurn = null
                    val result = LessonChatAppActions.propose(context, appAction, w)
                    store.answer(chatId, turn.id, result.answer, scheduleProposal = result.proposal)
                    return@launch
                }
                if (analytics != null) {
                    activeTurn = null
                    val result = StudyTimeChat.run(analytics, studyAnalytics, LocalDateTime.now(), w)
                    store.answer(chatId, turn.id, result.answer)
                    val input = result.explanationInput
                    if (input != null && canExplain) {
                        activeTurn = turn.id
                        vm.generate(
                            input, gpu = false, allowRemote = explainRemotely,
                            chatRemoteProfile = choice?.profile, requireRemote = choice?.remote == true,
                            context = AiStudyContext(language = w.language), mode = AiMode.STUDY_TIME_ANALYTICS,
                            chatId = chatId,
                            saveStructured = { reply ->
                                val explanation = (reply.blocks.single().content as AiBlockContent.Text).text
                                val heading = w.t("AI explanation", "Пояснение ИИ", "Explicație AI")
                                store.answer(chatId, turn.id, "${result.answer}\n\n$heading\n$explanation")
                            },
                        )
                    }
                    return@launch
                }
                if (imageQuery != null) {
                    activeTurn = null
                    focus.clearFocus()
                    keyboard?.hide()
                    val result = try {
                        LessonImageSearch.search(imageQuery)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        store.interrupt(chatId, turn.id, "", "IMAGE_SEARCH")
                        return@launch
                    }
                    val response = if (result.isEmpty()) w.t("No matching reusable images were found.",
                        "Подходящих изображений с открытой лицензией не найдено.", "Nu s-au găsit imagini reutilizabile potrivite.")
                    else w.t("Images from Wikimedia Commons", "Изображения из Wikimedia Commons", "Imagini din Wikimedia Commons")
                    store.imageResults(chatId, turn.id, response, result)
                    if (canSend && result.isNotEmpty() && smartTodayActions?.isCurrentStep?.invoke() != false) {
                        val sources = LessonImageSearch.modelSources(result)
                        activeTurn = turn.id
                        vm.generate(
                            "Briefly explain how the attached Wikimedia Commons search results relate to this request. " +
                                "Use only their source metadata, acknowledge uncertainty, and omit all URLs and image markup.\n" +
                                turn.question.take(3000),
                            gpu = false, allowRemote = allowRemote,
                            chatRemoteProfile = choice?.profile, requireRemote = choice?.remote == true,
                            context = AiStudyContext(language = w.language, sources = sources.map { it.ref }),
                            selectedMaterials = sources, chatId = chatId,
                            saveAnswer = { description ->
                                if (description.isNotBlank() &&
                                    !Regex("""(?i)\b(?:https?://|www\.)|!\[""").containsMatchIn(description)
                                ) store.imageResults(chatId, turn.id, "${response}\n\n$description", result)
                            },
                        )
                    }
                    return@launch
                }
                if (sceneEdit != null) {
                    activeTurn = null
                    val message = if (asksForDiagonals(turn.question)) w.t("Diagonals of the previous figure.",
                        "Диагонали предыдущей фигуры.", "Diagonalele figurii precedente.")
                    else w.t("Horizontal section of the previous solid.",
                        "Горизонтальное сечение предыдущего тела.", "Secțiunea orizontală a corpului anterior.")
                    store.answer(chatId, turn.id, message, sceneEdit)
                    return@launch
                }
                val sessionFlashcards = smartTodayActions?.onFlashcards
                if (smartToday != null && scheduling == null && !turn.tutorOpening && turn.flashcardRequest &&
                    sessionFlashcards != null
                ) {
                    activeTurn = turn.id
                    sessionFlashcards(SmartTodayTutorMessage(
                        smartToday, turn.id, turn.question, requestContext, allowRemote, choice?.profile,
                        history.filter { it.quiz?.completed ?: it.answer.isNotBlank() }.takeLast(if (allowRemote) 3 else 6),
                        attachments = (turn.attachments + recentAttachments).distinctBy { it.uri }.take(5),
                    ))
                    return@launch
                }
                if (smartToday != null && scheduling == null && !turn.tutorOpening && !turn.visualRequest &&
                    !turn.quizRequest && !turn.flashcardRequest) {
                    val handled = smartTodayActions?.onMessage?.invoke(SmartTodayTutorMessage(
                        smartToday, turn.id, turn.question, requestContext, allowRemote, choice?.profile,
                        history.filter { it.answer.isNotBlank() }.takeLast(3),
                    ))
                    if (handled == true) return@launch
                }
                activeTurn = turn.id
                val mode = when {
                    scheduling != null -> AiMode.SCHEDULING
                    turn.quizRequest -> AiMode.GENERATE_QUIZ
                    turn.flashcardRequest -> AiMode.GENERATE_FLASHCARDS
                    turn.visualRequest -> AiMode.VISUAL_GENERATION
                    smartToday != null -> AiMode.SMART_TODAY_SESSION_TUTOR
                    else -> AiMode.TUTOR
                }
                val visualContext = turn.visualContext
                val question = if (mode != AiMode.VISUAL_GENERATION || visualContext == null) turn.question else
                    turn.question.take(3400) + "\nSelected scene data: " + visualContext.reference()
                vm.generate(
                    question, gpu = false, allowRemote = allowRemote,
                    useTextbooks = regularBook,
                    includeVisualBookPages = (smartToday != null || regularBook) && allowRemote && scheduling == null,
                    webSearchLanguage = w.language.takeIf {
                        smartTodayActions?.webResearch == true && smartToday != null && !turn.tutorOpening &&
                            mode == AiMode.SMART_TODAY_SESSION_TUTOR
                    },
                    subjectId = smartToday?.subjectId,
                    attachments = if (scheduling != null) emptyList() else
                        (turn.attachments + recentAttachments).distinctBy { it.uri }.take(5),
                    chatHistory = if (mode == AiMode.VISUAL_GENERATION && !allowRemote) {
                        history.takeLast(1).map { it.copy(question = it.question.take(120), answer = it.answer.take(160)) }
                    } else history,
                    chatRemoteProfile = choice?.profile, requireRemote = choice?.remote == true,
                    context = if (scheduling != null) AiStudyContext(language = w.language) else requestContext, mode = mode,
                    smartToday = smartToday?.let { SmartTodayTutorInput(it, turn.tutorOpening) },
                    chatInteractive = turn.quizRequest || turn.flashcardRequest,
                    chatId = chatId,
                    saveInterrupted = { partial, reason -> store.interrupt(chatId, turn.id, partial, reason) },
                    saveStructured = when (mode) {
                        AiMode.VISUAL_GENERATION -> { result ->
                            val visual = result.blocks.mapNotNull { (it.content as? AiBlockContent.Visual)?.scene }.singleOrNull()
                            val answer = result.blocks.mapNotNull { (it.content as? AiBlockContent.Text)?.text }
                                .joinToString("\n\n").ifBlank { w.t("Interactive visualization",
                                    "Интерактивная визуализация", "Vizualizare interactivă") }
                            store.answer(chatId, turn.id, answer, visual)
                        }
                        AiMode.GENERATE_QUIZ -> { result ->
                            val questions = result.blocks.map { it.content as AiBlockContent.Quiz }
                            val topic = result.blocks.firstNotNullOfOrNull { it.topicId.takeIf(String::isNotBlank) }
                                ?: requestContext.topic.ifBlank { requestContext.subject }
                            store.answer(chatId, turn.id, w.t("Practice quiz", "Проверочный тест", "Test de exersare"),
                                quiz = ChatQuiz(topic, questions))
                        }
                        AiMode.GENERATE_FLASHCARDS -> { result ->
                            val cards = result.blocks.map { it.content as AiBlockContent.Card }
                            store.answer(chatId, turn.id, w.t("Flashcards", "Карточки", "Fișe"), cards = cards)
                        }
                        AiMode.SCHEDULING -> { result ->
                            val answer = (result.blocks.firstOrNull { it.kind == AiBlockKind.PARAGRAPH }
                                ?.content as? AiBlockContent.Text)?.text.orEmpty()
                            val proposal = (result.blocks.firstOrNull { it.kind == AiBlockKind.SCHEDULE_PROPOSAL }
                                ?.content as? AiBlockContent.Text)?.text
                            val text = answer.takeIf { proposal == null || scheduling?.studyFollowUp == true }.orEmpty()
                            store.answer(chatId, turn.id, text, scheduleProposal = proposal)
                        }
                        else -> null
                    },
                ) { answer ->
                    val sources = vm.state.value.sources
                    val retrievedPages = if (smartToday != null || regularBook) sources.mapNotNull(StudySnippet::ref) else null
                    val links = if (smartToday != null) sources.mapNotNull(StudySnippet::url).distinct() else emptyList()
                    val webReferences = links.mapIndexed { index, url -> "[${index + 1}](<$url>)" }.joinToString(" · ")
                    val answerWithReferences = if (links.isEmpty()) answer else answer + "\n\n" +
                        w.t("Web sources", "Источники из интернета", "Surse web") + " · " + webReferences
                    store.answer(chatId, turn.id, answerWithReferences, usedSources = retrievedPages)
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                storageError = true
            } finally {
                if (localBook) {
                    localBookScan = null
                    localBookJob = null
                }
                saving = false
            }
        }
        if (localBook && job.isActive) localBookJob = job
    }

    fun submit(turn: ChatTurn, allowLocalAction: Boolean = false) {
        if (canSendPhotoOnly(turn.attachments)) {
            send(turn, isNew = true, photoAction = true)
        } else if (choice?.remote == true && !allowRemote && !allowLocalAction &&
            !(turn.attachments.isEmpty() && needsHomeworkLocation(turn.question, bookTopic(turn.question), studyContext.sources))
        ) {
            pendingCloudTurn = turn
            consentDialogOpen = true
        } else send(turn, isNew = true)
    }

    val openingPrompt = w.t("Start helping me with this study block.",
        "Помоги начать работу над этим заданием.", "Ajută-mă să încep lucrul la această temă.")
    var openingAttempted by remember(chatId) { mutableStateOf(false) }
    val canOpenTutorLocally = smartToday?.assignment?.isNotBlank() == true &&
        canReadBookLocally(openingPrompt, emptyList())
    val booksReady = loadedBooks != null
    val openingHasLocation = !needsHomeworkLocation("homework", bookTopic(openingPrompt), studyContext.sources)
    LaunchedEffect(chatId, canSend, canOpenTutorLocally, historyReady, booksReady, openingHasLocation, turns.isEmpty(), pendingCloudTurn) {
        val queued = pendingCloudTurn
        if (canSend && queued != null) {
            pendingCloudTurn = null
            openingAttempted = true
            send(queued, isNew = true)
        } else if (smartToday != null && historyReady && booksReady && turns.isEmpty() && !openingAttempted &&
            draft.isBlank() && openingHasLocation && (canSend || canOpenTutorLocally)
        ) {
            openingAttempted = true
            send(ChatTurn("opening", openingPrompt, tutorOpening = true), isNew = true)
        }
    }

    val unreportedQuizzes = turns.filter { it.quiz?.let { quiz -> quiz.completed && !quiz.reported } == true }
    var quizReportRetry by remember(chatId) { mutableIntStateOf(0) }
    var quizReportError by remember(chatId) { mutableStateOf(false) }
    LaunchedEffect(chatId, unreportedQuizzes.map { it.id }, quizReportRetry) {
        if (smartTodayActions == null) return@LaunchedEffect
        quizReportError = false
        try {
            for (turn in unreportedQuizzes) {
                val quiz = requireNotNull(turn.quiz)
                smartTodayActions.onQuizCompleted("$chatId:${turn.id}", quiz.topic, quiz.score, quiz.questions.size)
                store.markQuizReported(chatId, turn.id)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            quizReportError = true
        }
    }

    var followSessionTail by remember(chatId) { mutableStateOf(true) }
    LaunchedEffect(list, chatId) {
        if (smartToday != null) list.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> followSessionTail = false
                is DragInteraction.Stop, is DragInteraction.Cancel -> followSessionTail = !list.canScrollForward
            }
        }
    }
    LaunchedEffect(list, chatId) {
        if (smartToday != null) snapshotFlow { list.canScrollForward }.collect { canContinue ->
            if (!canContinue) followSessionTail = true
        }
    }
    LaunchedEffect(chatId, turns.size, turns.lastOrNull()?.foundImages?.size, isCurrentChatBusy, reducedMotion) {
        if (turns.isNotEmpty() && (smartToday == null || followSessionTail)) {
            if (reducedMotion) list.scrollToItem(turns.lastIndex)
            else list.animateScrollToItem(turns.lastIndex)
        }
    }

    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var chatMenuOpen by remember(chatId) { mutableStateOf(false) }
    var inlineModelsOpen by remember(chatId) { mutableStateOf(false) }
    val wearEnabled = WearChatPhone.enabled(context)
    var wearSending by remember(chatId) { mutableStateOf(false) }
    var wearStatus by remember(chatId) { mutableStateOf<String?>(null) }
    var sourceDialogOpen by rememberSaveable(chatId) { mutableStateOf(false) }
    val sourceQuery = draft.ifBlank { turns.lastOrNull()?.takeUnless { it.tutorOpening }?.question ?: studyContext.topic }
    if (smartToday != null && bookPickerOpen) {
        SmartTodayTextbookDialog(
            books = allBooks.sortedBy { it.subjectId != smartToday.subjectId },
            selectedSources = studyContext.sources,
            textbook = studyContext.textbook,
            supportsWholePdf = choice?.remote == true && supportsFullTextbook(choice.endpoint),
            onSelectTextbook = { selected ->
                saveContext(savedContext.copy(textbook = selected))
            },
            onClose = { bookPickerOpen = false },
            onOpen = onOpenTextbook?.let { open -> { id, page -> bookPickerOpen = false; open(id, page) } },
            onSelect = { source ->
                val remaining = savedContext.sources.filterNot { it.kind == AiSourceKind.TEXTBOOK && it.objectId == source.objectId }
                val sources = listOf(source) + remaining.take(AiContextEngine.MAX_SELECTED - 1)
                saveContext(savedContext.copy(sources = sources))
                bookPickerOpen = false
            },
            onRemove = { source ->
                dismissedPage = homeworkPage?.id
                if (source != automaticPage) saveContext(savedContext.copy(sources = savedContext.sources - source))
            },
        )
    }
    if (smartToday != null && sourceDialogOpen) AiContextDialog(
        vm, studyContext, sourceQuery, subjectId = smartToday.subjectId, onClose = { sourceDialogOpen = false },
    ) { updated ->
        if (automaticPage != null && automaticPage !in updated.sources) dismissedPage = automaticPage.id
        saveContext(updated)
    }
    if (choice?.remote == true && consentDialogOpen) ChatCloudConsent(
        choice.label, allowRemote, historyConsent, turns.any { it.answer.isNotBlank() },
        inSession = smartToday != null, fullPdf = studyContext.textbook?.sendFullPdf == true,
        onClose = { pendingCloudTurn = null; consentDialogOpen = false },
        onSave = { allow, includeHistory ->
            val access = if (allow) ChatCloudAccess(choice.accessKey, includeHistory) else null
            if (smartToday != null) smartTodayActions?.onCloudAccess?.invoke(access)
            else chatCloudAccess = access
            if (!allow) pendingCloudTurn = null
            consentDialogOpen = false
        },
    )

    fun pickFiles() {
        attachmentError = null
        runCatching {
            pickDocuments.launch(arrayOf("image/*", "application/pdf", "text/plain", "text/markdown", "text/csv", "application/json"))
        }.onFailure { attachmentError = fileError }
    }

    fun startQuiz() {
        val question = draft.trim().ifBlank {
            w.t("Quiz me on this assignment.", "Проверь меня по этому заданию.", "Testează-mă pe această temă.")
        }
        submit(ChatTurn(UUID.randomUUID().toString(), question, attachments = draftAttachments, quizRequest = true))
    }

    val modelRows: @Composable (() -> Unit) -> Unit = { closeMenu ->
        choices.forEach { option ->
            LessonDropdownMenuItem(
                text = { Text(option.label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                trailingIcon = if (option.id == choice?.id) ({ Icon(Icons.Outlined.Check, null) }) else null,
                onClick = {
                    if (smartToday != null) smartTodayActions?.onChatModel?.invoke(option.id)
                    else selectedModel = option.id
                    closeMenu()
                },
            )
        }
        LessonDropdownMenuItem(
            text = { Text(w.t("Manage models", "Управление моделями", "Gestionează modelele")) },
            leadingIcon = { Icon(Icons.Outlined.Tune, null) },
            onClick = { closeMenu(); onManageProvider() },
        )
    }
    val chatTools: @Composable () -> Unit = {
            Box {
                LessonIconButton(onClick = { inlineModelsOpen = false; chatMenuOpen = true }) {
                    Icon(Icons.Outlined.MoreVert, w.t("Chat options", "Действия в чате", "Opțiuni de chat"))
                }
                LessonOverflowMenu(chatMenuOpen, onDismissRequest = { chatMenuOpen = false }) {
                    val showModelsLabel = if (inlineModelsOpen) w.t("Expanded", "Развёрнуто", "Extins")
                        else w.t("Collapsed", "Свёрнуто", "Restrâns")
                    val modelLabel = w.t("Model", "Модель", "Model")
                    LessonDropdownMenuItem(
                        text = {
                            Text(choice?.let { "$modelLabel · ${it.label}" }
                                ?: w.t("Choose a model", "Выбрать модель", "Alege un model"),
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        },
                        enabled = !model.busy,
                        leadingIcon = { Icon(Icons.Outlined.Memory, null) },
                        trailingIcon = { LessonExpansionArrow(inlineModelsOpen) },
                        onClick = { inlineModelsOpen = !inlineModelsOpen },
                        modifier = Modifier.testTag(if (smartToday != null) "smart-today-chat-model" else "lesson-chat-menu-model")
                            .semantics { stateDescription = showModelsLabel },
                    )
                    LessonOverflowMenuSection(
                        expanded = inlineModelsOpen,
                        content = {
                            Column(Modifier.fillMaxWidth().padding(start = 16.dp)) {
                                modelRows { chatMenuOpen = false }
                            }
                        },
                    ) {
                        if (choice?.remote == true) LessonDropdownMenuItem(
                            text = { Text(w.t("Cloud sharing", "Отправка в облако", "Trimitere în cloud")) },
                            leadingIcon = { Icon(Icons.Outlined.CloudQueue, null) },
                            enabled = !model.busy,
                            onClick = { chatMenuOpen = false; consentDialogOpen = true },
                        )
                        if (smartToday == null) LessonDropdownMenuItem(
                            text = { Text(if (requestVisual) w.t("Turn off visualization", "Выключить визуализацию", "Oprește vizualizarea")
                                else w.t("Visualize next answer", "Визуализировать следующий ответ", "Vizualizează răspunsul următor")) },
                            leadingIcon = { Icon(Icons.Outlined.AutoAwesome, null) },
                            enabled = !model.busy,
                            onClick = { chatMenuOpen = false; requestVisual = !requestVisual },
                        )
                        if (smartToday != null) {
                            val webOn = smartTodayActions?.webResearch == true
                            LessonDropdownMenuItem(
                                text = { Text(if (webOn) w.t("Turn off web search", "Выключить веб-поиск", "Oprește căutarea web")
                                    else w.t("Allow sending questions to web search", "Разрешить поиск вопроса в интернете", "Permite căutarea întrebării pe web")) },
                                leadingIcon = { Icon(Icons.Outlined.Language, null) },
                                enabled = !model.busy,
                                onClick = {
                                    chatMenuOpen = false
                                    smartTodayActions?.onWebResearch?.invoke(!webOn)
                                },
                            )
                            LessonDropdownMenuItem(
                                text = { Text(w.t("Study sources", "Учебные источники", "Surse de studiu")) },
                                leadingIcon = { Icon(Icons.Outlined.AutoStories, null) },
                                enabled = !model.busy && !saving,
                                onClick = { chatMenuOpen = false; sourceDialogOpen = true },
                            )
                            LessonDropdownMenuItem(
                                text = { Text(if (requestVisual) w.t("Turn off visualization", "Выключить визуализацию", "Oprește vizualizarea")
                                    else w.t("Visualize next answer", "Визуализировать следующий ответ", "Vizualizează răspunsul următor")) },
                                leadingIcon = { Icon(Icons.Outlined.AutoAwesome, null) },
                                enabled = !model.busy,
                                onClick = { chatMenuOpen = false; requestVisual = !requestVisual },
                            )
                            LessonDropdownMenuItem(text = { Text(w.t("Quiz", "Тест", "Test")) },
                                leadingIcon = { Icon(Icons.Outlined.Quiz, null) }, enabled = readyToSend,
                                onClick = { chatMenuOpen = false; startQuiz() })
                            LessonDropdownMenuItem(
                                text = { Text(w.t("Explain this assignment", "Объясни это задание", "Explică această temă")) },
                                leadingIcon = { Icon(Icons.Outlined.Lightbulb, null) },
                                onClick = {
                                    chatMenuOpen = false
                                    draft = w.t("Explain how to approach this assignment.",
                                        "Объясни, как подойти к этому заданию.", "Explică cum să abordez această temă.")
                                },
                            )
                            val flashcards = smartTodayActions?.onFlashcards
                            val studyExchanges = turns.filter { it.quiz?.completed ?: it.answer.isNotBlank() }
                                .map(ChatTurn::withQuizEvidence)
                            if (flashcards != null) LessonDropdownMenuItem(
                                text = { Text(w.t("Create flashcards", "Создать карточки", "Creează fișe")) },
                                leadingIcon = { Icon(Icons.Outlined.Style, null) },
                                enabled = canSend && (!allowRemote || historyConsent) && studyExchanges.any { !it.tutorOpening },
                                onClick = {
                                    chatMenuOpen = false
                                    scope.launch {
                                        try {
                                            flashcards(SmartTodayTutorMessage(smartToday, UUID.randomUUID().toString(), "",
                                                studyContext, allowRemote, choice?.profile, studyExchanges.takeLast(if (allowRemote) 3 else 6)))
                                        } catch (cancel: CancellationException) {
                                            throw cancel
                                        } catch (_: Exception) {
                                            storageError = true
                                        }
                                    }
                                },
                            )
                        }
                        if (onStudyPack != null) LessonDropdownMenuItem(
                            text = { Text(w.t("Study Pack", "Учебный набор", "Pachet de studiu")) },
                            leadingIcon = { Icon(Icons.Outlined.AutoStories, null) },
                            onClick = { chatMenuOpen = false; onStudyPack() },
                        )
                        if (onSolveMath != null) LessonDropdownMenuItem(
                            text = { Text(w.t("Solve in LessCalc", "Решить в LessCalc", "Rezolvă în LessCalc")) },
                            leadingIcon = { Icon(Icons.Outlined.Calculate, null) },
                            onClick = {
                                chatMenuOpen = false
                                onSolveMath(draft.ifBlank { turns.lastOrNull()?.question.orEmpty() }, chatId)
                            },
                        )
                        LessonDropdownMenuItem(
                            text = { Text(w.t("AI settings", "Настройки ИИ", "Setări AI")) },
                            leadingIcon = { Icon(Icons.Outlined.Tune, null) },
                            onClick = { chatMenuOpen = false; onManageProvider() },
                        )
                    }
                }
            }
    }
    Column(Modifier.fillMaxSize().wrapContentWidth(Alignment.CenterHorizontally)
        .widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 16.dp)) {
        if (smartTodayHeader != null) smartTodayHeader(keyboardVisible, chatTools)
        else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                LessonTextButton(
                    enabled = !model.busy,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("lesson-chat-model"),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    onClick = { modelMenuOpen = !modelMenuOpen },
                ) {
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(choice?.label ?: w.t("Choose a model", "Выбрать модель", "Alege un model"),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (choice != null && !keyboardVisible) Text(
                            if (choice.remote) w.t("Cloud model", "Облачная модель", "Model în cloud")
                            else w.t("On this device", "На устройстве", "Pe dispozitiv"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    LessonExpansionArrow(modelMenuOpen)
                }
                LessonDropdownMenu(expanded = modelMenuOpen, onDismissRequest = { modelMenuOpen = false },
                    modifier = Modifier.widthIn(max = 320.dp)) {
                    modelRows { modelMenuOpen = false }
                }
            }
            if (!keyboardVisible) AiContextButton(vm, studyContext, sourceQuery,
                enabled = !model.busy && !saving, compact = true, onSave = ::saveContext)
            chatTools()
        }
        if (wearEnabled) wearStatus?.let { status ->
            Text(status, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp))
        }
        LazyColumn(
            state = list,
            modifier = Modifier.weight(1f).fillMaxWidth().testTag("lesson-chat-messages"),
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (smartToday != null && turns.isEmpty()) {
                val selectedBook = allBooks.firstOrNull { it.id == studyContext.textbook?.id }
                if (selectedBook != null) item {
                    LessonTextButton(onClick = { bookPickerOpen = true }) {
                        Text(selectedBook.title.take(48) + " · " + w.t("Whole textbook", "Весь учебник", "Tot manualul"),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                val selection = studyContext.sources.lastOrNull { it.page != null }
                if (selection != null) item {
                    val page = requireNotNull(selection.page)
                    LessonTextButton(onClick = { bookPickerOpen = true }) {
                        Text(selection.title.take(48) + " · PDF ${page.filePage}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (turns.isEmpty()) item {
                Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(top = 12.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val intro = when {
                        smartToday == null -> openingQuestion
                            ?: w.t("Start with a question", "Начни с вопроса", "Începe cu o întrebare")
                        canSendPhotoOnly(draftAttachments) -> w.t("Ask a question about your photo.",
                            "Задай вопрос по фото.", "Pune o întrebare despre fotografie.")
                        hasLibraryPdf && (choice == null || choice.remote && !allowRemote) ->
                            w.t("What should I look for in the textbook?",
                                "Что поискать в учебнике?", "Ce să caut în manual?")
                        choice == null -> w.t("Choose an AI model to start", "Выбери модель ИИ, чтобы начать", "Alege un model AI pentru a începe")
                        choice.remote && !allowRemote -> w.t("Allow sending the study context to start", "Разреши отправку учебного контекста, чтобы начать",
                            "Permite trimiterea contextului de studiu pentru a începe")
                        studyContext.textbook != null -> w.t("What should I look for in the textbook?",
                            "Что поискать в учебнике?", "Ce să caut în manual?")
                        else -> w.t("Opening the tutor", "Запускаем репетитора", "Se pornește tutorele")
                    }
                    Surface(
                        shape = lessonTabShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(intro, Modifier.weight(1f).semantics { heading() },
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
                        }
                    }
                    if (smartToday == null && !keyboardVisible && draft.isBlank() && draftAttachments.isEmpty() &&
                        initialPrompt == null && choice != null) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val starters = listOf(
                                w.t("Explain a topic", "Объяснить тему", "Explică o temă") to
                                    w.t("Explain this topic: ", "Объясни тему: ", "Explică tema: "),
                                w.t("Work through a problem", "Разобрать задачу", "Rezolvă o problemă") to
                                    w.t("Help me with this problem: ", "Помоги разобрать задачу: ", "Ajută-mă cu problema: "),
                            )
                            starters.forEach { (title, prompt) ->
                                LessonOutlinedButton(onClick = {
                                    draft = prompt
                                    composerFocus.requestFocus()
                                    keyboard?.show()
                                }) { Text(title) }
                            }
                        }
                    }
                    if (smartToday != null && choice == null) {
                        LessonTextButton(onClick = onManageProvider) {
                            Text(w.t("Open model settings", "Открыть настройки модели", "Deschide setările modelului"))
                        }
                    } else if (smartToday != null && choice?.remote == true && !allowRemote &&
                        !canSendPhotoOnly(draftAttachments)) {
                        LessonTextButton(onClick = { consentDialogOpen = true }) {
                            Text(w.t("Cloud sharing", "Отправка в облако", "Trimitere în cloud"))
                        }
                    }
                    if (smartToday != null && storageError && canSend) {
                        LessonTextButton(onClick = { send(ChatTurn("opening", openingPrompt, tutorOpening = true), isNew = true) }) {
                            Text(w.t("Retry", "Повторить", "Încearcă din nou"))
                        }
                    }
                }
            }
            items(turns, key = { it.id }) { turn ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!turn.tutorOpening) Surface(
                        modifier = Modifier.align(Alignment.End).widthIn(max = 360.dp),
                        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ) { SelectionContainer { Text(turn.question, Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) } }
                    for (source in turn.context.sources) {
                        val bookId = source.objectId.toLongOrNull()
                        val page = source.page
                        if (source.kind == AiSourceKind.TEXTBOOK && page != null && bookId != null && onOpenTextbook != null) {
                            LessonTextButton(onClick = { onOpenTextbook(bookId, page.filePage) }) {
                                Text(w.t("Open PDF page ${page.filePage}", "Открыть страницу PDF ${page.filePage}",
                                    "Deschide pagina PDF ${page.filePage}") + " · " + source.title,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        } else {
                            Text(source.title, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    turn.attachments.filterNot { it.mimeType.startsWith("image/") }.takeIf { it.isNotEmpty() }?.let { files ->
                        Text(files.joinToString { it.name }, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (turn.attachments.any { it.mimeType.startsWith("image/") }) {
                        var openAttachment by remember(turn.id) { mutableStateOf<AiChatAttachment?>(null) }
                        turn.attachments.filter { it.mimeType.startsWith("image/") }.forEach { image ->
                            LessonTextButton(onClick = { openAttachment = image }) { Text(image.name) }
                        }
                        openAttachment?.let { image ->
                            LocalLessonImageViewer(android.net.Uri.parse(image.uri), image.name, close = { openAttachment = null })
                        }
                    }
                    val pending = turn.id == activeTurn
                    val streaming = pending && model.busy && model.answer.isNotBlank()
                    val rawAnswer = if (streaming) model.answer else readableSavedTextbookReply(turn, w)
                    val answer = if (smartToday == null) rawAnswer else readableBookCitations(rawAnswer, turn.context.sources, w)
                    if (answer.isNotBlank()) {
                        if (turn.visual == null && !streaming && turn.interruption == null)
                            AiVisualizationParser.parse(answer)?.let { AiAnswerVisualization(it) }
                        LessonMarkdown(answer, Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 4.dp),
                            preview = streaming || turn.interruption != null)
                        turn.visual?.let { scene ->
                            VisualLessonCard(scene, onAsk = { followUp ->
                                draft = followUp.substringBefore('\n')
                                attachedScene = followUp.substringAfter('\n', "")
                            })
                        }
                        turn.quiz?.let { quiz ->
                            SmartTodayChatQuiz(quiz) { index, option ->
                                scope.launch {
                                    try { store.answerQuizQuestion(chatId, turn.id, index, option) }
                                    catch (cancel: CancellationException) { throw cancel }
                                    catch (_: Exception) { storageError = true }
                                }
                            }
                        }
                        if (turn.cards.isNotEmpty()) LessonChatFlashcards(turn.cards)
                        if (turn.answer.isNotBlank() && !(pending && model.busy)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                LessonIconButton(onClick = { clipboard.setText(AnnotatedString(answer)) }) {
                                    Icon(Icons.Outlined.ContentCopy,
                                        w.t("Copy reply", "Копировать ответ", "Copiază răspunsul"),
                                        modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (wearEnabled && smartToday == null) {
                                    LessonTextButton(enabled = !wearSending, onClick = {
                                        wearSending = true
                                        wearStatus = null
                                        scope.launch {
                                            try {
                                                val queued = try {
                                                    WearChatPhone.share(context, chatId, turn.id)
                                                } catch (cancel: CancellationException) {
                                                    throw cancel
                                                } catch (_: Exception) { false }
                                                wearStatus = if (queued) w.t("Queued for the band.",
                                                    "Ответ поставлен в очередь для браслета.",
                                                    "Răspunsul a fost pus în coada pentru brățară.")
                                                else w.t("The answer could not be queued for the band.",
                                                    "Не удалось поставить ответ в очередь для браслета.",
                                                    "Răspunsul nu a putut fi pus în coada pentru brățară.")
                                            } finally {
                                                wearSending = false
                                            }
                                        }
                                    }) { Text(w.t("Send to band", "Отправить на браслет", "Trimite pe brățară")) }
                                }
                            }
                        }
                    }
                    ChatImageGallery(turn.foundImages)
                    LessonChatActionCard(chatId = chatId, turn = turn, store = store)
                    if (pending && model.busy && (answer.isBlank() || turn.answer.isNotBlank())) {
                        if (smartToday != null && reducedMotion) {
                            Text(w.t("Preparing an answer…", "Готовим ответ…", "Pregătim răspunsul…"),
                                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = MaterialTheme.typography.bodySmall)
                        } else LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    val actionPending = pending && smartTodayActionBusy && turn.flashcardRequest
                    if ((turn.interruption != null || (turn.answer.isBlank() && turn.scheduleProposal == null)) &&
                        !(pending && model.busy) && !actionPending
                    ) {
                        turn.interruption?.let { reason -> Text(
                            when (reason) {
                                "CANCELLED" -> w.t("Stopped", "Генерация остановлена", "Generarea a fost oprită")
                                "LENGTH" -> w.t("The model reached its output limit.", "Модель достигла лимита длины ответа.",
                                    "Modelul a atins limita de răspuns.")
                                "REMOTE_TIMEOUT" -> w.t("The model took too long to respond.", "Истекло время ожидания модели.",
                                    "Modelul a răspuns prea lent.")
                                "IMAGE_SEARCH" -> w.t("Image search is unavailable. Check your connection.",
                                    "Поиск изображений недоступен. Проверьте подключение.", "Căutarea imaginilor nu este disponibilă. Verifică conexiunea.")
                                "FLASHCARDS_UNAVAILABLE" -> w.t("Could not prepare flashcards. Check the provider and retry.",
                                    "Не удалось подготовить карточки. Проверь провайдера и повтори запрос.",
                                    "Fișele nu au putut fi pregătite. Verifică furnizorul și reîncearcă.")
                                "TOOL_CALL" -> w.t("The model requested an unsupported tool.", "Модель запросила неподдерживаемый инструмент.",
                                    "Modelul a cerut un instrument neacceptat.")
                                "INVALID_STRUCTURED_RESULT" -> if (turn.visualRequest) w.t(
                                    "The model could not complete the scene.", "Модель не смогла завершить сцену.",
                                    "Modelul nu a putut finaliza scena.",
                                ) else w.t("The model returned an invalid result.", "Модель вернула некорректный результат.",
                                    "Modelul a returnat un rezultat nevalid.")
                                else -> w.t("The reply was interrupted.", "Получение ответа прервалось.", "Răspunsul a fost întrerupt.")
                            },
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                        ) }
                        val analytics = remember(turn.question, smartToday != null) {
                            StudyTimeChat.parse(turn.question).takeIf { smartToday == null }
                        }
                        LessonTextButton(enabled = canSend || canSendPhotoOnly(turn.attachments) ||
                            (!turn.visualRequest && !turn.quizRequest && !turn.flashcardRequest &&
                                canReadBookLocally(turn.question, turn.attachments)) || (canUseLocalAction &&
                            (analytics != null || (smartToday == null && LessonChatAppActions.intent(turn.question) != null) ||
                                (LessonImageSearch.queryFor(turn.question) != null && !wantsBookImages(turn.question)) ||
                                localSceneEdit(turn.question, turn.visualContext) != null)),
                            onClick = { send(turn, isNew = false, photoAction = true) }) {
                            Text(w.t("Retry", "Повторить", "Încearcă din nou"))
                        }
                    }
                }
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (draftAttachments.isNotEmpty() || requestVisual || attachedScene != null) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(draftAttachments, key = { it.uri }) { file ->
                            LessonOutlinedButton(onClick = { attachmentUris = attachmentUris - file.uri },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                                Text(file.name, Modifier.widthIn(max = 144.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Icon(Icons.Outlined.Close, w.t("Remove attachment", "Убрать вложение", "Elimină atașamentul"),
                                    modifier = Modifier.padding(start = 6.dp).size(16.dp))
                            }
                        }
                        if (requestVisual) item(key = "visual-mode") {
                            LessonFilterChip(true, { requestVisual = false }, enabled = !model.busy,
                                label = { Text(w.t("Visualization on", "Визуализация включена", "Vizualizare activată"), maxLines = 1) })
                        }
                        if (attachedScene != null) item(key = "attached-scene") {
                            LessonOutlinedButton(onClick = { attachedScene = null },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                                Text(w.t("Scene attached", "Сцена приложена", "Scenă atașată"))
                                Icon(Icons.Outlined.Close, w.t("Remove scene", "Убрать сцену", "Elimină scena"),
                                    modifier = Modifier.padding(start = 6.dp).size(16.dp))
                            }
                        }
                    }
                }
                attachmentError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (quizReportError) LessonTextButton(onClick = { quizReportRetry++ }) {
                    Text(w.t("Retry saving quiz results", "Сохранить результат теста повторно", "Reîncearcă salvarea rezultatului"))
                }
                if (smartToday == null && choice?.remote == true && analyticsDraft?.explain == true) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LessonCheckbox(analyticsRemoteConsent, { analyticsRemoteConsent = it }, enabled = !model.busy)
                        Text(w.t("Send the study-time summary to this provider for an explanation",
                            "Отправить сводку учебного времени этому провайдеру для пояснения",
                            "Trimite acestui furnizor rezumatul timpului de studiu pentru o explicație"),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (storageError || (model.problem != null && turns.any { it.id == activeTurn })) {
                    val invalidScene = model.errorDetail == "INVALID_STRUCTURED_RESULT" &&
                        turns.any { it.id == activeTurn && it.visualRequest }
                    val message = when {
                        invalidScene -> w.t(
                            "The model returned an invalid scene. Retry or select another model.",
                            "Модель вернула некорректную сцену. Повтори запрос или выбери другую модель.",
                            "Modelul a returnat o scenă nevalidă. Încearcă din nou sau alege alt model.",
                        )
                        smartToday != null && !storageError -> when (model.errorDetail) {
                            "TEXTBOOK_NO_MATCH" -> w.t("The textbook search found no match. Try a topic, exercise or page number.",
                                "В учебнике не найдено совпадение. Попробуй указать тему, номер упражнения или страницы.",
                                "Căutarea nu a găsit rezultate. Încearcă o temă, un exercițiu sau o pagină.")
                            "TEXTBOOK_NO_TEXT" -> w.t("This device cannot read the book's full text. Choose a page or use full PDF via OpenRouter.",
                                "На устройстве недоступен текст всей книги. Выбери страницу или отправь PDF целиком через OpenRouter.",
                                "Textul complet nu poate fi citit pe dispozitiv. Alege o pagină sau trimite PDF-ul prin OpenRouter.")
                            "TEXTBOOK_INDEX_LIMIT" -> w.t("The book exceeds the on-device indexing limit. Choose a page or use full PDF via OpenRouter.",
                                "Книга превышает лимит индексации на устройстве. Выбери страницу или отправь PDF целиком через OpenRouter.",
                                "Manualul depășește limita de indexare. Alege o pagină sau trimite PDF-ul prin OpenRouter.")
                            "TEXTBOOK_PDF_PROVIDER" -> w.t("Choose OpenRouter to send a full PDF, or use on-device search.",
                                "Для передачи всего PDF выбери OpenRouter или включи поиск на устройстве.",
                                "Alege OpenRouter pentru PDF-ul întreg sau caută pe dispozitiv.")
                            "PHOTOS_NEED_VISION" -> w.t("This model could not read the image. Choose a vision model or attach a clearer photo of the text.",
                                "Модель не прочитала изображение. Выбери модель с поддержкой фото или прикрепи более чёткий снимок текста.",
                                "Modelul nu a putut citi imaginea. Alege un model cu suport pentru imagini sau atașează o fotografie mai clară.")
                            "REMOTE_QUOTA" -> w.t("The provider's request limit was reached.", "У провайдера закончился лимит запросов.", "Limita de solicitări a furnizorului a fost atinsă.")
                            "REMOTE_TIMEOUT" -> w.t("The provider didn't reply in time.", "Провайдер не успел ответить.", "Furnizorul nu a răspuns la timp.")
                            "TEXTBOOK_VISION_REQUIRED" -> w.t("Choose a model that can read PDF page images.",
                                "Выбери модель, которая принимает изображения страниц PDF.",
                                "Alege un model care poate citi imaginile paginilor PDF.")
                            "CONTEXT_SOURCE_UNAVAILABLE" -> w.t("Check the selected textbook page or section, then retry.",
                                "Проверь выбранную страницу или параграф и повтори запрос.",
                                "Verifică pagina sau secțiunea selectată, apoi reîncearcă.")
                            "PROMPT_TOO_LONG" -> w.t("This model needs a shorter question or less selected material.",
                                "Сократи вопрос или выбери меньше материала для этой модели.",
                                "Acest model are nevoie de o întrebare mai scurtă sau de mai puține materiale.")
                            "ATTACHMENT_UNSUPPORTED", "ATTACHMENT_READ_FAILED", "ATTACHMENT_TOO_LARGE" ->
                                w.t("The attachment could not be read. Try a clearer photo or a smaller file.",
                                    "Не удалось прочитать вложение. Попробуй более чёткое фото или файл поменьше.",
                                    "Atașamentul nu a putut fi citit. Încearcă o fotografie mai clară sau un fișier mai mic.")
                            else -> model.errorDetail?.takeIf { it.startsWith("AI API HTTP ") }?.let { detail ->
                                val status = detail.substringAfterLast(' ')
                                w.t("The selected AI provider rejected the request (HTTP $status).",
                                    "Выбранный AI-провайдер отклонил запрос (HTTP $status).",
                                    "Furnizorul AI selectat a respins solicitarea (HTTP $status).")
                            }
                        }
                        else -> null
                    } ?: w.t("Couldn't save or get a reply. Retry the message.",
                        "Не удалось сохранить или получить ответ. Повтори запрос.",
                        "Nu s-a putut salva sau primi răspunsul. Încearcă din nou.")
                    Text(message, color = MaterialTheme.colorScheme.error)
                }
                if (choice?.remote == true && !allowRemote && draftAttachments.isDirectPhotoMessage()) {
                    Text(
                        w.t("Send shares this photo and message with ${choice.label}.",
                            "Фото и сообщение получит ${choice.label}.",
                            "Fotografia și mesajul vor ajunge la ${choice.label}."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                }
                val regularLocalAction = canUseLocalAction && (appActionDraft != null || analyticsDraft != null || imageDraft != null ||
                    localSceneEdit(draft, if (asksForDiagonals(draft)) previousScene else previousSolid) != null)
                val bookLookup = canReadBookLocally(draft, draftAttachments) && !requestVisual &&
                    !quizRequestWords.containsMatchIn(draft) && !flashcardRequestWords.containsMatchIn(draft) &&
                    (!isVisualQuestion(draft) || wantsBookImages(draft))
                val scan = localBookScan ?: model.bookScanProgress.takeIf { isCurrentChatBusy }
                if (scan != null) {
                    Text(w.t("Searching the scanned book · ${scan.processed}/${scan.total}",
                        "Поиск по скану учебника · ${scan.processed}/${scan.total}",
                        "Căutare în manualul scanat · ${scan.processed}/${scan.total}"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LessonChatComposer(
                    draft = draft,
                    onDraft = { draft = it.take(4000) },
                    focusRequester = composerFocus,
                    maxLines = if (keyboardVisible) 3 else 4,
                    canAttach = attachmentUris.size < 5,
                    onCamera = requestChatPhoto,
                    onGallery = {
                        attachmentError = null
                        runCatching { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                            .onFailure { attachmentError = photoError }
                    },
                    onFile = ::pickFiles,
                    onTextbook = if (smartToday != null) ({ bookPickerOpen = true }) else null,
                    textbookSelected = studyContext.textbook != null || studyContext.sources.any { it.kind == AiSourceKind.TEXTBOOK },
                    canSend = (draft.isNotBlank() || draftAttachments.isNotEmpty()) && (readyToSend || regularLocalAction || bookLookup),
                    onStop = when {
                        localBookJob != null -> ({ localBookJob?.cancel() })
                        isCurrentChatBusy -> ({ vm.cancelChatReply(chatId) })
                        else -> null
                    },
                    onSend = {
                        val question = draft.trim().ifBlank {
                            w.t("Help me study the attached material.",
                                "Помоги разобраться в приложенном материале.", "Ajută-mă să înțeleg materialul atașat.")
                        }
                        val quiz = quizRequestWords.containsMatchIn(question)
                        val cards = !quiz && flashcardRequestWords.containsMatchIn(question)
                        val visual = !quiz && !cards && (requestVisual || (isVisualQuestion(question) && !wantsBookImages(question)))
                        val selectedScene = attachedScene?.let { runCatching { VisualSpec.parse(org.json.JSONObject(it)) }.getOrNull() }
                        val prior = if (visual && asksForDiagonals(question)) previousScene
                            else previousSolid?.takeIf { visual && referencesSection(question) }
                        val visualContext = selectedScene?.takeIf { !asksToShowSection(question) || it.kind.solid } ?: prior
                        submit(ChatTurn(UUID.randomUUID().toString(), question, visualRequest = visual,
                            visualContext = visualContext, attachments = draftAttachments, quizRequest = quiz, flashcardRequest = cards),
                            allowLocalAction = regularLocalAction || bookLookup)
                    },
                )
            }
        }
    }
}

internal suspend fun copyStudyPhoto(context: Context, uri: Uri): Uri {
    val mime = context.contentResolver.getType(uri).orEmpty()
    val extension = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
        ?.takeIf { mime.startsWith("image/") && it.matches(Regex("[a-z0-9]{1,8}")) } ?: "jpg"
    return copyChatFile(context, uri, "chat-images", "photo-${UUID.randomUUID()}.$extension")
}

internal suspend fun retainChatDocument(context: Context, uri: Uri): Uri {
    try {
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return uri
    } catch (_: SecurityException) {
        // The immediate picker grant may still allow a private copy.
    } catch (_: UnsupportedOperationException) {
        // Some document providers only offer a temporary read grant.
    }
    val attachment = describeChatAttachment(context, uri)
    val extension = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(attachment.mimeType)
        ?: attachment.name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
    val suffix = extension.takeIf { it.matches(Regex("[a-z0-9]{1,8}")) }?.let { ".$it" }.orEmpty()
    return copyChatFile(context, uri, "chat-attachments", "${UUID.randomUUID()}$suffix", attachment.name)
}

private suspend fun copyChatFile(
    context: Context, uri: Uri, folderName: String, name: String, displayName: String? = null,
): Uri {
    val folder = File(context.filesDir, folderName).apply { mkdirs() }
    val target = File(folder, name)
    try {
        val source = context.contentResolver.openInputStream(uri) ?: error("Attachment unavailable")
        source.use { input ->
            target.outputStream().use { output ->
                val buffer = ByteArray(32 * 1024)
                var size = 0L
                while (true) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    size += count
                    require(size <= AiViewModel.MAX_CHAT_FILE_BYTES)
                    output.write(buffer, 0, count)
                }
                require(size > 0)
            }
        }
        val authority = "${context.packageName}.files"
        return if (displayName != null) FileProvider.getUriForFile(context, authority, target, displayName)
            else FileProvider.getUriForFile(context, authority, target)
    } catch (failure: Exception) {
        target.delete()
        throw failure
    }
}

internal val quizRequestWords = Regex(
    """(?iu)^(?:(?:please|пожалуйста|te rog)\s*,?\s*)?(?:quiz me|test me|(?:make|create|generate|build) (?:me )?(?:an? )?(?:interactive |practice )?quiz|проверь меня|протестируй меня|(?:сделай|создай|дай|сгенерируй)(?: мне)? (?:интерактивный |проверочный )?тест|testează-mă|fă-mi un test|creează (?:un )?test)\b"""
)
internal val flashcardRequestWords = Regex(
    """(?iu)^(?:(?:please|пожалуйста|te rog)\s*,?\s*)?(?:(?:create|make|prepare|generate) (?:me )?(?:some |\d+ )?(?:[a-z]+ )?flashcards|(?:создай|сделай|сгенерируй|подготовь)(?: мне)? (?:\d+ )?(?:учебные )?карточки|(?:creează|fă|generează) (?:\d+ )?fișe)\b"""
)

@Composable
private fun LessonChatFlashcards(cards: List<AiBlockContent.Card>) {
    val words = LocalWords.current
    cards.forEachIndexed { index, card ->
        key(index, card.front) {
            var revealed by rememberSaveable { mutableStateOf(false) }
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LessonMarkdown(card.front, style = MaterialTheme.typography.titleMedium)
                    if (revealed) LessonMarkdown(card.back)
                    LessonTextButton(onClick = { revealed = !revealed }) {
                        Text(if (revealed) words.t("Hide answer", "Скрыть ответ", "Ascunde răspunsul")
                        else words.t("Show answer", "Показать ответ", "Arată răspunsul"))
                    }
                }
            }
        }
    }
}

private fun ChatTurn.withQuizEvidence(): ChatTurn {
    val attempt = quiz ?: return this
    if (attempt.answers.isEmpty()) return this
    val selected = attempt.answers.zip(attempt.questions).joinToString("\n") { (option, item) ->
        "${item.question} Student selected: ${item.options[option]}"
    }
    val feedback = attempt.answers.zip(attempt.questions).joinToString("\n") { (option, item) ->
        if (option == item.correctIndex) "Correct: ${item.options[option]}"
        else "Correction: ${item.options[item.correctIndex]}. ${item.explanation}"
    }
    return copy(question = selected, answer = feedback)
}


private val visualWords = Regex(
    "(?iu)визуализ|визуальн|(?:построй|нарисуй|изобрази|покажи).{0,45}(?:куб|пирами|график|треугольник|ромб|трапеци|окружност|сечен|призм|параллелепипед|сфер|конус|цилиндр|отрезок|многоугольник|парабол|угол|точк|прямую)|" +
        "\\b(?:plot|visually|visuali[sz]e)\\b|(?:draw|build|construct|show|render|sketch).{0,35}(?:cube|pyramid|graph|triangle|rhombus|trapezoid|trapezium|circle|section|prism|sphere|cone|cylinder|polygon|segment|point|angle|plane|parabola)|" +
        "vizual\\b|(?:deseneaz|construie|arată|vizualiz).{0,35}(?:cub|piramid|grafic|cerc|triunghi|romb|trapez|secțiun|con|sfer|cilindr)"
)
private val rectangularCommand = Regex("(?iu)(?:построй|нарисуй|изобрази|покажи|\\b(?:draw|build|construct|show|render|sketch)\\b|deseneaz|construie|arată|vizualiz).{0,45}$")
private val rectangularDetails = Regex("(?iu)^\\s+(?:со?\\s+(?:сторон|диагонал)|with\\s+(?:(?:a|its)\\s+)?(?:side|diagonal)|cu\\s+(?:latur|diagonal))")
private val sectionWords = Regex("(?iu)сечени|\\b(?:cross[- ]?)?section\\b|secțiun")
private val sectionCommand = Regex("(?iu)покажи|show|arată")
internal fun isVisualQuestion(question: String) = visualWords.containsMatchIn(question) ||
    asksToShowSection(question) || asksForDiagonals(question) || isRectangularSceneQuestion(question.trim())

internal fun isSupportedSceneQuestion(question: String) = isVisualQuestion(question) &&
    (isRectangularSceneQuestion(question.trim()) || asksForDiagonals(question) || asksToShowSection(question) ||
        supportedSceneWords.containsMatchIn(question.substringBefore("\nSelected scene data:")))

private val supportedSceneWords = Regex(
    "(?iu)куб|пирамид|график|треугольник|ромб|трапеци|окружност|prism|pyramid|cube|graph|plot|triangle|rhombus|trapez|romb|circle|parabol|spher|cub|triunghi|grafic|prizm|призм|сфер|конус|cone|цилиндр|cylinder",
)

private val diagonalCommand = Regex(
    """(?iu)^(?:проведи|покажи|добавь|draw|show|add|trasează|arată)\s+(?:(?:the|both|обе|две)\s+)?(?:диагонал[ьи]|diagonals?|diagonalele)[.?!\s]*$""",
)
private fun asksForDiagonals(question: String) = diagonalCommand.matches(question.trim())

private fun isRectangularSceneQuestion(question: String): Boolean {
    val shape = rectangularVisualKinds.values.mapNotNull { it.find(question) }.minByOrNull { it.range.first }
        ?: return false
    val prefix = question.substring(0, shape.range.first)
    val suffix = question.substring(shape.range.last + 1)
    return rectangularCommand.containsMatchIn(prefix) || (prefix.isEmpty() && rectangularDetails.containsMatchIn(suffix))
}

private fun asksToShowSection(question: String) = isSectionQuestion(question) && sectionCommand.containsMatchIn(question)
private fun isSectionQuestion(question: String) = sectionWords.containsMatchIn(question)

private fun referencesSection(question: String) = isSectionQuestion(question) &&
    Regex("(?iu)его|её|этого|этой|\\Wits\\W|\\bof\\s+it\\b|\\Wacestui\\W|\\Wacestei\\W").containsMatchIn(" " + question + " ")


private fun originalMathPageMessage(w: Words): String = w.t(
    "Open the linked PDF page to see the original formulas. Send a photo of the exercise or type it here to work through it together.",
    "Открой страницу PDF по ссылке, чтобы увидеть формулы в оригинале. Чтобы разобрать упражнение, пришли его фото или напиши условие.",
    "Deschide pagina PDF din mesaj pentru formulele originale. Trimite o fotografie sau scrie enunțul ca să rezolvăm exercițiul împreună.",
)

private fun readableSavedTextbookReply(turn: ChatTurn, w: Words): String {
    val fallbackHeading = listOf("Found in the Lesson library", "Найдено в библиотеке Lesson", "Găsit în biblioteca Lesson")
    if (fallbackHeading.none { turn.answer.startsWith(it) } || turn.context.sources.none { it.kind == AiSourceKind.TEXTBOOK }) {
        return turn.answer
    }
    val math = turn.context.sources.any { ref ->
        ref.kind == AiSourceKind.TEXTBOOK && ref.page != null && isMathTextbook(turn.context.subject, ref.title)
    }
    return if (math) originalMathPageMessage(w) else LocalDocumentText.repairPdfText(turn.answer)
}
