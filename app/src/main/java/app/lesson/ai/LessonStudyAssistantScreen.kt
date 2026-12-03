package app.lesson.ai

import app.lesson.ui.LessonTextField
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
    val examPreparation = lessonContext.startsWith("EXAM_PREP:")
    val displayContext = if (examPreparation) lessonContext.removePrefix("EXAM_PREP:") else lessonContext
    var prompt by rememberSaveable(sessionKey) { mutableStateOf("") }
    var useTextbooks by rememberSaveable(sessionKey) { mutableStateOf(true) }
    var useRemote by rememberSaveable(sessionKey) { mutableStateOf(false) }
    var bookSuggestions by remember(sessionKey) { mutableStateOf(emptyList<BookTopicSuggestion>()) }

    LaunchedEffect(sessionKey, subjectId, lessonContext) {
        vm.beginStudySession(sessionKey, subjectId, lessonContext)
        prompt = vm.state.value.studySession?.takeIf { it.key == sessionKey }?.draft.orEmpty()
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
    LaunchedEffect(prompt, sessionKey) { vm.updateStudyDraft(prompt) }
    val latestPrompt by rememberUpdatedState(prompt)
    val latestBackground by rememberUpdatedState(onAppBackground)
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                vm.flushStudySession(latestPrompt)
                latestBackground()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val session = state.studySession?.takeIf { it.key == sessionKey }
    val chatState = rememberLazyListState()
    val canAnswerLocallyWithoutModel = !useRemote && LessonTutorFastAnswers.answer(prompt, lessonContext) != null
    val canGenerate = state.modelBytes > 0L || (state.remoteEnabled && useRemote) || canAnswerLocallyWithoutModel

    fun ask(question: String) {
        if (state.busy || question.isBlank()) return
        prompt = ""
        vm.generate(
            question,
            gpu = false,
            useTextbooks = useTextbooks,
            lessonContext = lessonContext,
            subjectId = subjectId,
            allowRemote = state.remoteEnabled && useRemote
        )
    }

    LaunchedEffect(session?.turns?.size, session?.partialAnswer?.length, state.busy, state.problem) {
        val last = chatState.layoutInfo.totalItemsCount - 1
        if (last >= 0 && (state.busy || session?.turns?.isNotEmpty() == true)) chatState.animateScrollToItem(last)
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
                            LessonTextButton(enabled = !state.busy, onClick = {
                                ask(words.t("Explain this passage and give me one test question: ", "Объясни этот отрывок и задай один вопрос для контрольной: ", "Explică fragmentul și pune o întrebare de test: ") + match.text.take(220))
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
            if (state.sources.isNotEmpty()) item { Text(words.t("Sources", "Источники", "Surse"), style = MaterialTheme.typography.labelLarge) }
            items(state.sources) { source ->
                val title = "${source.title}${source.pageNumber?.let { " · ${words.t("page", "стр.", "pag.")} $it" }.orEmpty()}"
                if (source.bookId != null && source.pageNumber != null) LessonTextButton(onClick = { onOpenBook(source.bookId, source.pageNumber) }) { Text(title) }
                else Text(title, style = MaterialTheme.typography.labelLarge)
            }
        }

        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHigh, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(words.t("Use this subject’s textbook", "Искать в учебнике предмета", "Caută în manualul disciplinei"), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                    LessonSwitch(useTextbooks, { useTextbooks = it })
                }
                if (state.remoteEnabled) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(useRemote, { useRemote = it })
                        Column(Modifier.weight(1f)) {
                            Text(words.t("Use connected AI API", "Использовать подключённый AI API", "Folosește API-ul AI conectat"), style = MaterialTheme.typography.labelLarge)
                            Text(words.t("Sends this question and lesson context to your provider.", "Вопрос и контекст урока отправятся твоему провайдеру.", "Întrebarea și contextul lecției vor fi trimise furnizorului ales."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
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
                        LessonButton(onClick = { ask(prompt.trim()) }, enabled = prompt.isNotBlank(), modifier = Modifier.heightIn(min = 52.dp)) {
                            Text(words.t("Send", "Отправить", "Trimite"))
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    LessonTextButton(enabled = !state.busy, onClick = { vm.clearStudySession(); prompt = "" }) { Text(words.t("Clear chat", "Очистить чат", "Șterge chatul")) }
                    Text(words.t("Check important facts in your textbook.", "Важные факты сверяй с учебником.", "Verifică informațiile importante în manual."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
