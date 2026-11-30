package app.lesson.ai

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.lesson.ui.LessonButton
import app.lesson.ui.LessonOutlinedButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LocalWords
import app.lesson.ui.LessonViewModel
import app.lesson.data.BookTextMatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class BookTopicSuggestion(val topic: String, val match: BookTextMatch)

@Composable
fun LessonQuickAccessScreen(sessionKey: String, context: String, onStart: () -> Unit) {
    val w = LocalWords.current
    val vm: AiViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val canContinue = state.studyHistory.any { it.key == sessionKey && it.turns.isNotEmpty() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Text(w.t("Lesson quick access", "Быстрый доступ к уроку", "Acces rapid la lecție"), style = MaterialTheme.typography.headlineMedium)
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(w.t("CURRENT LESSON", "ТЕКУЩИЙ УРОК", "LECȚIA CURENTĂ"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(context, style = MaterialTheme.typography.titleLarge)
            }
        }
        Text(w.t("Open a focused study helper for this subject. Your lesson and conversation context are saved on this device.", "Откройте учебного помощника по этому предмету. Контекст урока и беседа сохраняются на устройстве.", "Deschide asistentul de studiu pentru această disciplină. Contextul lecției și conversația se salvează pe dispozitiv."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LessonButton(onClick = onStart, modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
            Text(
                if (canContinue) w.t("Continue session", "Продолжить сессию", "Continuă sesiunea")
                else w.t("I’m taking a test now", "Сейчас контрольная", "Am un test acum"),
                style = MaterialTheme.typography.titleMedium
            )
        }
        Text(w.t("This is a normal Lesson screen; the regular AI chat remains available separately.", "Это обычный экран Lesson; обычный AI-чат доступен отдельно.", "Acesta este un ecran obișnuit Lesson; chatul AI normal rămâne disponibil separat."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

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
    val w = LocalWords.current
    val examPreparation = lessonContext.startsWith("EXAM_PREP:")
    val displayContext = if (examPreparation) lessonContext.removePrefix("EXAM_PREP:") else lessonContext
    var prompt by rememberSaveable(sessionKey) { mutableStateOf("") }
    var useTextbooks by rememberSaveable(sessionKey) { mutableStateOf(true) }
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
    val askNow: (String) -> Unit = { question ->
        if (!state.busy && question.isNotBlank()) {
            prompt = ""
            vm.generate(question, gpu = false, useTextbooks = useTextbooks, lessonContext = lessonContext, subjectId = subjectId)
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (examPreparation) w.t("Exam preparation", "Подготовка к контрольной", "Pregătire pentru test") else displayContext, style = MaterialTheme.typography.titleMedium)
                    Text(displayContext.takeIf { examPreparation } ?: w.t("Focused local study helper", "Учебный помощник по уроку", "Asistent local pentru lecție"), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (relatedTopics.isNotEmpty()) item {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(w.t(if (examPreparation) "Test topics from your tasks" else "Topics from your study tasks", if (examPreparation) "Темы контрольной из заданий" else "Темы из ваших заданий", if (examPreparation) "Subiecte pentru test din teme" else "Subiecte din temele tale"), style = MaterialTheme.typography.titleSmall)
                    relatedTopics.take(4).forEach { topic ->
                        Text(topic, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val plainTopic = topic.substringAfter(":").trim()
                        AssistChip(
                            onClick = { askNow(w.t("Give me a concise textbook-based review of: ", "Кратко повтори по учебнику тему: ", "Recapitulează concis din manual: ") + plainTopic + w.t(". Then ask one exam-style question.", ". Затем задай один вопрос в формате контрольной.", ". Apoi pune o întrebare de tip test.")) },
                            label = { Text(w.t("Quick review", "Повторить", "Recapitulare")) },
                            enabled = !state.busy
                        )
                    }
                }
            }
        }
        if (bookSuggestions.isNotEmpty()) item {
            Text(w.t("Relevant pages from your textbook", "Подходящие страницы учебника", "Pagini relevante din manual"), style = MaterialTheme.typography.titleSmall)
        }
        items(bookSuggestions) { suggestion ->
            val match = suggestion.match
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${match.title} · ${w.t("page", "стр.", "pag.")} ${match.pageNumber}", style = MaterialTheme.typography.labelLarge)
                    Text(match.text.take(240), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LessonTextButton(onClick = { onOpenBook(match.bookId, match.pageNumber) }) { Text(w.t("Open page", "Открыть страницу", "Deschide pagina")) }
                        LessonOutlinedButton(enabled = !state.busy, onClick = { askNow(w.t("Explain the passage about ", "Объясни отрывок о теме ", "Explică fragmentul despre ") + suggestion.topic + w.t(" using page ", " по странице ", " folosind pagina ") + match.pageNumber + ". " + w.t("Give me one test question.", "Задай один вопрос для контрольной.", "Pune-mi o întrebare pentru test.")) }) {
                            Text(w.t("Ask from this page", "Спросить по странице", "Întreabă despre pagină"))
                        }
                    }
                }
            }
        }
        if (session?.turns?.isNotEmpty() == true) item {
            Text(w.t("Restored session · ${session.turns.size} exchanges", "Продолжена сессия · обменов: ${session.turns.size}", "Sesiune reluată · ${session.turns.size} schimburi"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        items(session?.turns.orEmpty()) { turn ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(turn.question, style = MaterialTheme.typography.titleSmall)
                SelectionContainer { Text(turn.answer, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        if (session?.pendingQuestion?.isNotBlank() == true) item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(session.pendingQuestion, style = MaterialTheme.typography.titleSmall)
                if (session.partialAnswer.isNotBlank()) SelectionContainer { Text(session.partialAnswer) }
                Text(w.t("This answer was still in progress and is saved with the session.", "Ответ ещё генерировался и сохранён вместе с сессией.", "Răspunsul era în curs și a fost salvat în sesiune."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(w.t("Use this subject’s indexed textbook", "Искать в учебнике этого предмета", "Caută în manualul indexat al disciplinei"))
                    Text(w.t("Only locally imported pages are searched; matching page citations appear below.", "Поиск выполняется только по импортированным страницам на устройстве; ссылки на страницы появятся ниже.", "Sunt căutate doar paginile importate local; citările cu pagini apar mai jos."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(useTextbooks, { useTextbooks = it })
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                (if (examPreparation) listOf(w.t("Make a revision plan", "Составь план повторения", "Fă un plan de recapitulare"), w.t("Quiz me one question at a time", "Проверь меня вопросами по одному", "Testează-mă cu câte o întrebare"), w.t("Explain the hardest topic", "Объясни самую сложную тему", "Explică subiectul cel mai dificil")) else listOf(w.t("Explain the main idea", "Объясни главное", "Explică ideea principală"), w.t("Give me a hint", "Дай подсказку", "Dă-mi un indiciu"), w.t("Check my reasoning", "Проверь ход решения", "Verifică raționamentul"))).forEach { seed ->
                    AssistChip(onClick = { askNow(seed) }, enabled = !state.busy, label = { Text(seed) })
                }
            }
        }
        item {
            OutlinedTextField(value = prompt, onValueChange = { if (it.length <= 4000) prompt = it }, modifier = Modifier.fillMaxWidth(), label = { Text(w.t("Ask about this lesson", "Вопрос по уроку", "Întreabă despre lecție")) }, minLines = 2, enabled = !state.busy)
        }
        item {
            if (state.modelBytes == 0L) {
                Text(w.t("Import a compatible on-device model to start the assistant.", "Импортируйте совместимую локальную модель, чтобы запустить помощника.", "Importă un model local compatibil pentru a porni asistentul."))
                LessonOutlinedButton(onClick = onManageModel, modifier = Modifier.fillMaxWidth()) { Text(w.t("Open AI Engine", "Настроить AI Engine", "Deschide AI Engine")) }
            } else if (state.busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(w.t("Preparing study context…", "Подготавливаем учебный контекст…", "Se pregătește contextul de studiu…"))
                LessonTextButton(enabled = !state.stopping, onClick = vm::cancel) { Text(w.t("Stop", "Остановить", "Oprește")) }
            } else {
                LessonButton(onClick = {
                    vm.generate(prompt, gpu = false, useTextbooks = useTextbooks, lessonContext = lessonContext, subjectId = subjectId)
                    prompt = ""
                }, enabled = prompt.isNotBlank(), modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text(w.t("Ask study assistant", "Спросить помощника", "Întreabă asistentul"))
                }
            }
        }
        state.problem?.let { item { Text(w.t("The local model could not answer. Check the model in AI Engine and try again.", "Локальная модель не смогла ответить. Проверьте её в AI Engine и повторите.", "Modelul local nu a putut răspunde. Verifică modelul în AI Engine și încearcă din nou."), color = MaterialTheme.colorScheme.error) } }
        if (state.phase == AiSessionPhase.CANCELLED) item { Text(w.t("Generation stopped. The saved session is unchanged.", "Генерация остановлена. Сохранённая сессия не изменилась.", "Generarea s-a oprit. Sesiunea salvată nu s-a modificat."), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (state.sources.isNotEmpty()) item { Text(w.t("Study sources", "Источники", "Surse de studiu"), style = MaterialTheme.typography.titleSmall) }
        items(state.sources) { source ->
            val title = "${source.title}${source.pageNumber?.let { " · ${w.t("page", "стр.", "pag.")} $it" }.orEmpty()}"
            if (source.bookId != null && source.pageNumber != null) LessonTextButton(onClick = { onOpenBook(source.bookId, source.pageNumber) }) { Text(title) }
            else Text(title, style = MaterialTheme.typography.labelLarge)
        }
        item { LessonTextButton(onClick = { vm.clearStudySession(); prompt = "" }, enabled = !state.busy) { Text(w.t("Clear saved session", "Очистить сохранённую сессию", "Șterge sesiunea salvată")) } }
        item { Text(w.t("AI answers can be wrong. Check facts and calculations against the textbook.", "AI может ошибаться. Сверяйте факты и вычисления с учебником.", "AI poate greși. Verifică faptele și calculele în manual."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
