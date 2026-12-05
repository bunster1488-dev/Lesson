package app.lesson.ai

import app.lesson.ui.LessonTextField
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.PasswordVisualTransformation
import app.lesson.ui.LessonSwitch
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.lesson.data.BookTextMatch
import app.lesson.ui.LessonButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LocalWords
import app.lesson.ui.LessonViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class BookTopicSuggestion(val topic: String, val match: BookTextMatch)

@Composable
fun LessonStudyAssistantScreen(
    sessionKey: String,
    lessonContext: String,
    subjectId: Long,
    onManageModel: () -> Unit,
    onOpenBook: (Long, Int) -> Unit,
    onAppBackground: () -> Unit,
    subjectName: String = "",
    relatedTopics: List<String> = emptyList()
) {
    val vm: AiViewModel = viewModel()
    val lessonVm: LessonViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val words = LocalWords.current
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var webDialog by rememberSaveable(sessionKey) { mutableStateOf(false) }
    var searchKey by remember { mutableStateOf("") }
    var searchKeyError by remember { mutableStateOf(false) }
    var tavilyConfigured by remember(context) { mutableStateOf(RemoteAiConfigStore.hasSearchKey(context)) }

    val examPreparation = lessonContext.startsWith("EXAM_PREP:")
    val displayContext = if (examPreparation) lessonContext.removePrefix("EXAM_PREP:") else lessonContext
    var prompt by rememberSaveable(sessionKey) { mutableStateOf("") }
    var sessionReady by remember(sessionKey) { mutableStateOf(false) }
    var useRemote by rememberSaveable(sessionKey) { mutableStateOf(false) }
    var attachmentUris by rememberSaveable(sessionKey) { mutableStateOf(emptyList<String>()) }
    var pickingDocuments by rememberSaveable(sessionKey) { mutableStateOf(false) }
    var pickerError by remember { mutableStateOf(false) }
    val books by lessonVm.books.collectAsStateWithLifecycle()
    val subjectPdfs = books.filter { it.subjectId == subjectId && (it.mimeType.equals("application/pdf", true) || it.title.endsWith(".pdf", true)) }
    var pagePickerOpen by rememberSaveable(sessionKey) { mutableStateOf(false) }
    var selectedBookId by rememberSaveable(sessionKey) { mutableStateOf<Long?>(null) }
    var pdfPageInput by rememberSaveable(sessionKey) { mutableStateOf("") }
    var printedPageInput by rememberSaveable(sessionKey) { mutableStateOf("") }
    var attachedBookId by rememberSaveable(sessionKey) { mutableStateOf<Long?>(null) }
    var attachedPage by rememberSaveable(sessionKey) { mutableStateOf<Int?>(null) }
    val bookPageAttachment = subjectPdfs.firstOrNull { it.id == attachedBookId }?.let { book ->
        attachedPage?.let { page -> AiChatAttachment(book.uri, book.title, "application/pdf", page) }
    }
    val fileAttachments = remember(attachmentUris) { attachmentUris.map { describeChatAttachment(context, Uri.parse(it)) } }
    val attachments = listOfNotNull(bookPageAttachment) + fileAttachments.take(5 - listOfNotNull(bookPageAttachment).size)
    val pickDocuments = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        pickingDocuments = false
        val selected = uris.distinct().filter { it.toString() !in attachmentUris }.take((5 - attachments.size).coerceAtLeast(0))
        selected.forEach { uri ->
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        attachmentUris = attachmentUris + selected.map(Uri::toString)
    }
    var bookSuggestions by remember(sessionKey) { mutableStateOf(emptyList<BookTopicSuggestion>()) }

    LaunchedEffect(sessionKey, subjectId, lessonContext) {
        vm.beginStudySession(sessionKey, subjectId, lessonContext)
        prompt = vm.state.value.studySession?.takeIf { it.key == sessionKey }?.draft.orEmpty()
        sessionReady = true
    }
    LaunchedEffect(sessionKey, subjectId, subjectName, relatedTopics) {
        val topics = (relatedTopics.map { it.substringAfter(":").trim().take(80) } + subjectName)
            .filter { it.length >= 3 }.distinct().take(6)
        bookSuggestions = withContext(Dispatchers.IO) {
            topics.flatMap { topic ->
                lessonVm.repository.searchBookText(topic, subjectId = subjectId, limit = 2)
                    .map { BookTopicSuggestion(topic, it) }
            }.distinctBy { it.match.bookId to it.match.pageNumber }.take(6)
        }
    }
    LaunchedEffect(prompt, sessionKey, sessionReady) { if (sessionReady) vm.updateStudyDraft(sessionKey, prompt) }
    val latestPrompt by rememberUpdatedState(prompt)
    val latestBackground by rememberUpdatedState(onAppBackground)
    val readyToSave by rememberUpdatedState(sessionReady)
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, sessionKey) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                if (readyToSave) vm.flushStudySession(sessionKey, latestPrompt)
                if (!pickingDocuments) latestBackground()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val session = state.studySession?.takeIf { it.key == sessionKey }
    val studyContext = session?.aiContext?.takeUnless { it == AiStudyContext() }
        ?: AiStudyContext(subject = subjectName, topic = displayContext.take(240))
    val chatState = rememberLazyListState()
    val needsVision = attachments.any { it.mimeType.startsWith("image/", ignoreCase = true) || it.pdfPage != null }
    val canSendAttachments = !needsVision || (state.remoteEnabled && useRemote)
    val canAnswerLocallyWithoutModel = studyContext.sources.isEmpty() && attachments.isEmpty() && !useRemote &&
        LessonTutorFastAnswers.answer(prompt, lessonContext) != null
    val canGenerate = sessionReady && (state.modelBytes > 0L || (state.remoteEnabled && useRemote) || canAnswerLocallyWithoutModel)

    val webModelReady = state.modelBytes > 0 || (state.remoteEnabled && useRemote)

    fun ask(question: String, online: Boolean = false, requestContext: AiStudyContext = studyContext) {
        if (state.busy || !canGenerate || !canSendAttachments) return
        val request = question.ifBlank {
            if (attachments.isEmpty()) return
            words.t("Analyze the attached material for this lesson.", "Разбери приложенные материалы по этому уроку.", "Analizează materialul atașat pentru lecție.")
        }
        prompt = ""
        attachmentUris = emptyList()
        attachedBookId = null
        attachedPage = null
        vm.generate(
            request,
            gpu = false,
            lessonContext = lessonContext,
            subjectId = subjectId,
            allowRemote = state.remoteEnabled && useRemote,
            requireRemote = useRemote,
            attachments = attachments,
            webSearchLanguage = words.locale.language.takeIf { online },
            context = requestContext,
            studySessionKey = sessionKey,
        )
    }

    LaunchedEffect(session?.turns?.size, session?.partialAnswer?.length, state.busy, state.problem) {
        val last = chatState.layoutInfo.totalItemsCount - 1
        if (last >= 0 && (state.busy || session?.turns?.isNotEmpty() == true)) chatState.animateScrollToItem(last)
    }

    if (webDialog) AlertDialog(
        onDismissRequest = { webDialog = false; searchKey = "" },
        title = { Text(words.t("Search online", "Поиск в интернете", "Caută online")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (tavilyConfigured) words.t(
                    "Tavily searches the web. The search receives only up to 400 characters of the current question.",
                    "Tavily ищет по вебу. Для поиска отправляется только текущий вопрос, до 400 символов.",
                    "Tavily caută pe web. Căutarea primește doar întrebarea curentă, până la 400 de caractere.",
                ) else words.t(
                    "Search Wikipedia without a key, or add a Tavily key for broader web results. Only the current question is sent for search.",
                    "Без ключа поиск идёт по Википедии. Добавь ключ Tavily для поиска по вебу. Для поиска отправляется только текущий вопрос.",
                    "Fără cheie, căutarea folosește Wikipedia. Adaugă o cheie Tavily pentru căutare pe web. Se trimite doar întrebarea curentă.",
                ))
                LessonTextField(searchKey, { searchKey = it.take(256); searchKeyError = false },
                    modifier = Modifier.fillMaxWidth(), singleLine = true, isError = searchKeyError,
                    label = { Text("Tavily API key") }, visualTransformation = PasswordVisualTransformation())
                if (searchKeyError) Text(words.t("Could not save the key. Check the key and try again.",
                    "Не удалось сохранить ключ. Проверь ключ и попробуй ещё раз.",
                    "Cheia nu a putut fi salvată. Verific-o și încearcă din nou."))
                LessonTextButton(enabled = searchKey.isNotBlank(), onClick = {
                    if (runCatching { RemoteAiConfigStore.saveSearchKey(context, searchKey) }.isSuccess) {
                        searchKey = ""
                        tavilyConfigured = true
                    } else searchKeyError = true
                }) { Text(words.t("Save key", "Сохранить ключ", "Salvează cheia")) }
                if (tavilyConfigured) LessonTextButton(onClick = {
                    if (runCatching { RemoteAiConfigStore.clearSearchKey(context) }.isSuccess) {
                        tavilyConfigured = false
                        searchKeyError = false
                    } else searchKeyError = true
                }) { Text(words.t("Remove key", "Удалить ключ", "Șterge cheia")) }
            }
        },
        confirmButton = {
            LessonTextButton(enabled = webModelReady && prompt.isNotBlank() && canSendAttachments && !state.busy && searchKey.isBlank(),
                onClick = { webDialog = false; ask(prompt.trim(), online = true) }) {
                Text(words.t("Search and answer", "Найти и ответить", "Caută și răspunde"))
            }
        },
        dismissButton = { LessonTextButton(onClick = { webDialog = false; searchKey = "" }) { Text(words.cancel) } },
    )

    if (pagePickerOpen) {
        val page = pdfPageInput.toIntOrNull()?.takeIf { it in 1..100_001 }
        val book = subjectPdfs.firstOrNull { it.id == selectedBookId }
        AlertDialog(
            onDismissRequest = { pagePickerOpen = false },
            title = { Text(words.t("Attach a textbook page", "Прикрепить страницу учебника", "Atașează o pagină din manual")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LazyColumn(Modifier.heightIn(max = 180.dp)) {
                        items(subjectPdfs, key = { it.id }) { book ->
                            FilterChip(selectedBookId == book.id, { selectedBookId = book.id },
                                label = { Text(book.title, maxLines = 2) })
                        }
                    }
                    LessonTextField(pdfPageInput, { value -> pdfPageInput = value.filter(Char::isDigit).take(6) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(words.t("Page in the PDF", "Номер страницы в PDF", "Număr de pagină în PDF")) })
                    LessonTextField(printedPageInput, { printedPageInput = it.take(24) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(words.t("Printed page (optional)", "Печатный номер (необязательно)", "Pagină tipărită (opțional)")) })
                    Text(words.t("Use the page number in the PDF file, counting from its first page. Read text on this device or attach an image with cloud consent.",
                        "Укажи номер страницы в PDF, считая от первой страницы файла. Можно прочитать текст на устройстве или приложить изображение с согласием на облако.",
                        "Folosește numărul paginii din fișier, începând de la prima. Poți citi textul pe dispozitiv sau atașa o imagine cu acord pentru cloud."))
                    LessonTextButton(enabled = page != null && book != null && studyContext.sources.size < AiContextEngine.MAX_SELECTED,
                        onClick = {
                            if (page != null && book != null) {
                                val ref = AiSourceRef(AiSourceKind.TEXTBOOK, book.id.toString(), book.title.ifBlank { "PDF" }.take(160),
                                    AiPage(page - 1, printedPageInput.trim().takeIf(String::isNotBlank)))
                                vm.updateStudyContext(sessionKey, studyContext.copy(sources = studyContext.sources.filterNot { it.id == ref.id } + ref))
                                pagePickerOpen = false
                            }
                        }) { Text(words.t("Use page text (on-device OCR if needed)", "Использовать текст страницы (OCR на устройстве)", "Folosește textul paginii (OCR pe dispozitiv)")) }
                }
            },
            confirmButton = {
                LessonTextButton(enabled = page != null && book != null && useRemote && state.remoteEnabled, onClick = {
                    attachedBookId = selectedBookId
                    attachedPage = page
                    pagePickerOpen = false
                }) { Text(words.t("Attach page", "Прикрепить страницу", "Atașează pagina")) }
            },
            dismissButton = { LessonTextButton(onClick = { pagePickerOpen = false }) { Text(words.cancel) } },
        )
    }

    Column(Modifier.fillMaxSize()) {
        Surface(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(if (examPreparation) words.t("Exam preparation", "Подготовка к контрольной", "Pregătire pentru test") else displayContext, style = MaterialTheme.typography.titleSmall)
                    Text(words.t("LESSON STUDY CHAT", "ЧАТ ПО УРОКУ", "CHAT PENTRU LECȚIE"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    if (state.remoteEnabled && useRemote) "API" else words.t("ON DEVICE", "НА ТЕЛЕФОНЕ", "LOCAL"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            state = chatState,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (session?.turns.isNullOrEmpty() && session?.pendingQuestion.isNullOrBlank()) item {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Text(
                        words.t("Ask a question about this lesson. Your conversation stays saved with the lesson.", "Задай вопрос по уроку. Переписка сохранится вместе с занятием.", "Întreabă despre lecție. Conversația se salvează împreună cu lecția."),
                        Modifier.fillMaxWidth().padding(18.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (examPreparation) item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(displayContext, style = MaterialTheme.typography.bodyMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            AssistChip(
                                onClick = { ask(words.t(
                                    "Use the test topics in the context. Make a short revision plan, one worked example and three questions to check my understanding.",
                                    "Возьми темы контрольной из контекста. Составь краткий план повторения, разбери один пример и задай три вопроса для самопроверки.",
                                    "Folosește subiectele testului din context. Fă un plan scurt, rezolvă un exemplu și pune trei întrebări de verificare.",
                                )) },
                                label = { Text(words.t("Revision plan", "План повторения", "Plan de recapitulare")) },
                                enabled = !state.busy,
                            )
                        }
                        item {
                            AssistChip(
                                onClick = { ask(words.t(
                                    "Explain the test topics with a simple text diagram or a compact comparison table. Label the connections and give an example.",
                                    "Объясни темы контрольной простой текстовой схемой или короткой таблицей. Подпиши связи и приведи пример.",
                                    "Explică subiectele testului printr-o schemă textuală sau un tabel scurt. Etichetează legăturile și dă un exemplu.",
                                )) },
                                label = { Text(words.t("Diagram or table", "Схема или таблица", "Schemă sau tabel")) },
                                enabled = !state.busy,
                            )
                        }
                    }
                }
            }
            if (relatedTopics.isNotEmpty()) {
                item { Text(words.t(if (examPreparation) "Test topics" else "Suggested topics", if (examPreparation) "Темы контрольной" else "Темы для повторения", if (examPreparation) "Subiecte pentru test" else "Subiecte sugerate"), style = MaterialTheme.typography.labelLarge) }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(relatedTopics.take(6)) { topic ->
                            val plainTopic = topic.substringAfter(":").trim()
                            AssistChip(
                                onClick = { ask(words.t("Review this topic from my textbook: ", "Кратко повтори по учебнику тему: ", "Recapitulează din manual subiectul: ") + plainTopic) },
                                label = { Text(plainTopic, maxLines = 1) },
                                enabled = !state.busy
                            )
                        }
                    }
                }
            }
            if (bookSuggestions.isNotEmpty()) item { Text(words.t("From your textbook", "Из учебника", "Din manual"), style = MaterialTheme.typography.labelLarge) }
            items(bookSuggestions) { suggestion ->
                val match = suggestion.match
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${match.title} · ${words.t("page", "стр.", "pag.")} ${match.pageNumber}", style = MaterialTheme.typography.labelLarge)
                        Text(match.text.take(220), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LessonTextButton(onClick = { onOpenBook(match.bookId, match.pageNumber) }) { Text(words.t("Open", "Открыть", "Deschide")) }
                            LessonTextButton(enabled = !state.busy && studyContext.sources.size < AiContextEngine.MAX_SELECTED, onClick = {
                                val ref = AiSourceRef(AiSourceKind.TEXTBOOK, match.bookId.toString(), match.title.take(160), AiPage(match.pageNumber - 1))
                                val updated = studyContext.copy(sources = (studyContext.sources + ref).distinctBy { it.id })
                                vm.updateStudyContext(sessionKey, updated)
                                ask(words.t("Explain this passage and give me one test question.", "Объясни этот отрывок и задай один вопрос для контрольной.", "Explică fragmentul și pune o întrebare de test."), requestContext = updated)
                            }) { Text(words.t("Ask about page", "Спросить по странице", "Întreabă despre pagină")) }
                        }
                    }
                }
            }
            if (session?.turns?.isNotEmpty() == true) item {
                Text(words.t("${session.turns.size} saved replies", "Сохранено ответов: ${session.turns.size}", "Răspunsuri salvate: ${session.turns.size}"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(session?.turns.orEmpty()) { turn ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Surface(shape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.widthIn(max = 340.dp)) {
                            Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(words.t("YOU", "ВЫ", "TU"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                Text(turn.question, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                        Surface(shape = RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.widthIn(max = 360.dp)) {
                            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("LESSON AI", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                SelectionContainer { Text(turn.answer, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface) }
                            }
                        }
                    }
                }
            }
            if (session?.pendingQuestion?.isNotBlank() == true) item {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Surface(shape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                            Text(session.pendingQuestion, Modifier.widthIn(max = 340.dp).padding(14.dp), color = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                    Surface(shape = RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("LESSON AI", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            if (session.partialAnswer.isNotBlank()) SelectionContainer { Text(session.partialAnswer, style = MaterialTheme.typography.bodyLarge) }
                            else Text(words.t("Thinking about your question…", "Разбираю вопрос…", "Analizez întrebarea…"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            state.problem?.let {
                item {
                    Text(
                        if (useRemote) words.t("The connected AI provider could not answer. Check its connection or switch back to the local model.", "Подключённый AI-провайдер не ответил. Проверь подключение или переключись на локальную модель.", "Furnizorul AI conectat nu a răspuns. Verifică conexiunea sau revino la modelul local.")
                        else words.t("The local model could not answer. Try a smaller model or connect an AI provider.", "Локальная модель не смогла ответить. Попробуй модель поменьше или подключи AI API.", "Modelul local nu a putut răspunde. Încearcă un model mai mic sau conectează un furnizor AI."),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            if (state.errorDetail == "CONTEXT_SOURCE_UNAVAILABLE") item {
                Text(words.t("No matching excerpt was found in the indexed textbook for this subject. You can attach the page or check the textbook in Library.",
                    "В индексе учебника этого предмета не нашлось подходящего фрагмента. Приложи страницу или проверь учебник в библиотеке.",
                    "Nu a fost găsit un fragment potrivit în manualul indexat al disciplinei. Atașează pagina sau verifică manualul în Bibliotecă."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (state.webSearchStatus == WebSearchStatus.EMPTY || state.webSearchStatus == WebSearchStatus.FAILED) item {
                Text(if (state.webSearchStatus == WebSearchStatus.EMPTY) words.t(
                    "Online search found no matching sources.", "Поиск в интернете не нашёл подходящих источников.", "Căutarea online nu a găsit surse relevante.")
                else words.t("Online search failed. Check the connection or the Tavily key and quota.",
                    "Поиск в интернете не удался. Проверь соединение или ключ и лимит Tavily.",
                    "Căutarea online a eșuat. Verifică conexiunea sau cheia și limita Tavily."),
                    style = MaterialTheme.typography.bodySmall)
            }
            if (state.sources.isNotEmpty()) item { Text(words.t("Sources", "Источники", "Surse"), style = MaterialTheme.typography.labelLarge) }
            items(state.sources) { source ->
                val title = "${source.title}${source.pageNumber?.let { " · ${words.t("page", "стр.", "pag.")} $it" }.orEmpty()}"
                if (source.url != null) LessonTextButton(onClick = { runCatching { uriHandler.openUri(source.url) } }) {
                    Text(source.title, maxLines = 2)
                } else if (source.bookId != null && source.pageNumber != null) LessonTextButton(onClick = { onOpenBook(source.bookId, source.pageNumber) }) { Text(title) }
                else Text(title, style = MaterialTheme.typography.labelLarge)
            }
        }

        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHigh, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AiContextButton(vm, studyContext, prompt, enabled = sessionReady && !state.busy, subjectId = subjectId) {
                    vm.updateStudyContext(sessionKey, it)
                }
                if (state.remoteEnabled) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(useRemote, { useRemote = it })
                        Column(Modifier.weight(1f)) {
                            Text(words.t("Use connected AI API", "Использовать подключённый AI API", "Folosește API-ul AI conectat"), style = MaterialTheme.typography.labelLarge)
                            Text(words.t("Sends the question, selected context and attachments to your provider.", "Вопрос, выбранный контекст и вложения отправятся твоему провайдеру.", "Întrebarea, contextul selectat și fișierele atașate vor fi trimise furnizorului ales."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (!state.busy) {
                    LessonTextButton(enabled = attachments.size < 5, onClick = {
                        pickerError = false
                        pickingDocuments = true
                        try {
                            pickDocuments.launch(arrayOf("image/*", "application/pdf", "text/plain", "text/markdown", "text/csv", "application/json"))
                        } catch (_: android.content.ActivityNotFoundException) {
                            pickingDocuments = false
                            pickerError = true
                        }
                    }) { Text(words.t("Attach photo or file", "Прикрепить фото или файл", "Atașează o fotografie sau un fișier")) }
                    if (subjectPdfs.isNotEmpty()) LessonTextButton(
                        enabled = sessionReady && (bookPageAttachment != null || attachments.size < 5),
                        onClick = {
                            selectedBookId = attachedBookId ?: subjectPdfs.singleOrNull()?.id
                            pdfPageInput = attachedPage?.toString().orEmpty()
                            printedPageInput = ""
                            pagePickerOpen = true
                        }) { Text(words.t("Textbook page", "Страница учебника", "Pagină din manual")) }
                    if (pickerError) Text(words.t("Could not open the file picker.", "Не удалось открыть выбор файла.", "Selectorul de fișiere nu a putut fi deschis."))
                    if (attachments.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(attachments, key = { "${it.uri}|${it.pdfPage}" }) { file ->
                            InputChip(selected = false, onClick = {
                                if (file.pdfPage != null) { attachedBookId = null; attachedPage = null }
                                else attachmentUris = attachmentUris - file.uri
                            },
                                label = { Text(listOfNotNull(file.name, file.pdfPage?.let { "#$it" }).joinToString(" · "), Modifier.widthIn(max = 180.dp), maxLines = 1) },
                                trailingIcon = { Text(words.t("Remove", "Убрать", "Elimină"), style = MaterialTheme.typography.labelSmall) })
                        }
                    }
                    if (needsVision) Text(words.t("Images require a connected Vision model and consent above.",
                        "Для фото и страниц PDF нужна подключённая Vision-модель и согласие выше.",
                        "Imaginile necesită un model Vision conectat și acordul de mai sus."),
                        style = MaterialTheme.typography.bodySmall)
                }
                if (state.busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (state.retrying) words.t("Retrying AI provider…", "Повторяю запрос к AI…", "Se reîncearcă furnizorul AI…") else words.t("Preparing your answer…", "Готовлю ответ…", "Se pregătește răspunsul…"), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        LessonTextButton(enabled = !state.stopping, onClick = vm::cancel) { Text(words.t("Stop", "Стоп", "Oprește")) }
                    }
                } else if (!canGenerate) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(words.t("Connect a model to continue chatting.", "Подключи модель, чтобы продолжить чат.", "Conectează un model pentru a continua chatul."), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LessonTextButton(onClick = onManageModel) { Text(words.t("AI settings", "Настроить AI", "Setări AI")) }
                    }
                } else {
                    Row(verticalAlignment = Alignment.Bottom) {
                        LessonTextField(
                            value = prompt,
                            onValueChange = { if (it.length <= 4000) prompt = it },
                            modifier = Modifier.weight(1f),
                            label = { Text(words.t("Message", "Сообщение", "Mesaj")) },
                            placeholder = { Text(words.t("Ask anything about this lesson", "Спроси о чём угодно по уроку", "Întreabă orice despre lecție")) },
                            minLines = 1,
                            maxLines = 4,
                            enabled = !state.busy
                        )
                        Spacer(Modifier.width(8.dp))
                        LessonButton(onClick = { ask(prompt.trim()) }, enabled = canSendAttachments && (prompt.isNotBlank() || attachments.isNotEmpty()), modifier = Modifier.heightIn(min = 52.dp)) {
                            Text(words.t("Send", "Отправить", "Trimite"))
                        }
                    }
                }
                LessonTextButton(enabled = !state.busy, onClick = {
                    searchKey = ""
                    searchKeyError = false
                    webDialog = true
                }) { Text(words.t("Search online", "Поиск в интернете", "Caută online")) }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    LessonTextButton(enabled = !state.busy, onClick = { vm.clearStudySession(sessionKey); prompt = "" }) { Text(words.t("Clear chat", "Очистить чат", "Șterge chatul")) }
                    Text(words.t("Check important facts in your textbook.", "Важные факты сверяй с учебником.", "Verifică informațiile importante în manual."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
