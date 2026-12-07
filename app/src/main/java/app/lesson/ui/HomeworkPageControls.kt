package app.lesson.ui

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.lesson.ai.AiMode
import app.lesson.ai.AiSessionPhase
import app.lesson.ai.AiStudyContext
import app.lesson.ai.AiStructuredResult
import app.lesson.ai.AiViewModel
import app.lesson.ai.HomeworkPage
import app.lesson.ai.HomeworkPageLookup
import app.lesson.ai.RemoteAiConfigStore
import app.lesson.ai.RemoteAiPublicConfig
import app.lesson.ai.isHomeworkPdf
import app.lesson.ai.requestedPrintedPage
import app.lesson.ai.selectHomeworkPage
import app.lesson.data.BookEntity
import app.lesson.data.HomeworkEntity
import app.lesson.data.LessonDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicReference

internal data class HomeworkPageControls(
    val subjects: Set<Long>,
    val activeId: Long?,
    val searching: Boolean,
    val onTap: (HomeworkEntity) -> Unit,
)

private data class CloudPageRequest(val provider: RemoteAiPublicConfig, val candidates: List<HomeworkPage>)

@Composable
internal fun rememberHomeworkPageControls(
    database: LessonDatabase,
    books: List<BookEntity>,
    onOpen: (HomeworkPage) -> Unit,
    onMessage: (String) -> Unit,
): HomeworkPageControls {
    val context = LocalContext.current
    val words = LocalWords.current
    val scope = rememberCoroutineScope()
    val lookup = remember(database, context) { HomeworkPageLookup(context, database) }
    val ai: AiViewModel = viewModel(key = "homework-page-ai")
    val open by rememberUpdatedState(onOpen)
    val message by rememberUpdatedState(onMessage)
    val subjects = remember(books) { books.filter(BookEntity::isHomeworkPdf).mapNotNull(BookEntity::subjectId).toSet() }
    var task by remember { mutableStateOf<HomeworkEntity?>(null) }
    var choices by remember { mutableStateOf(emptyList<HomeworkPage>()) }
    var cloud by remember { mutableStateOf<CloudPageRequest?>(null) }
    val noMatch = words.t("Could not confirm the textbook page.", "Не удалось подтвердить страницу учебника.", "Pagina din manual nu a putut fi confirmată.")

    fun close() {
        task = null
        choices = emptyList()
        cloud = null
    }

    suspend fun openPage(assignment: HomeworkEntity, page: HomeworkPage) {
        if (lookup.canOpen(assignment, page)) {
            close()
            open(page)
        } else message(words.t("The homework or textbook changed. Try again.", "Задание или учебник изменились. Попробуйте ещё раз.", "Tema sau manualul s-a schimbat. Încearcă din nou."))
    }

    suspend fun askModel(assignment: HomeworkEntity, candidates: List<HomeworkPage>, useCloud: Boolean) {
        if (ai.state.value.busy) {
            message(words.t("AI is busy. Try again shortly.", "ИИ занят. Попробуйте чуть позже.", "AI este ocupat. Încearcă din nou în curând."))
            return
        }
        val reply = AtomicReference<AiStructuredResult?>()
        try {
            ai.generate(
                prompt = assignment.text.take(1000),
                gpu = false,
                allowRemote = useCloud,
                requireRemote = useCloud,
                subjectId = assignment.subjectId,
                context = AiStudyContext(sources = candidates.map(HomeworkPage::source)),
                mode = AiMode.FIND_HOMEWORK_PAGE,
                saveStructured = { reply.set(it) },
            )
            val result = withTimeoutOrNull(20_000) { ai.state.first { !it.busy } }
            if (result == null) ai.cancel()
            val page = reply.get()?.takeIf { result?.phase == AiSessionPhase.COMPLETED }
                ?.let { selectHomeworkPage(it, candidates) }
            if (page == null) message(noMatch) else openPage(assignment, page)
        } catch (cancelled: CancellationException) {
            if (ai.state.value.busy) ai.cancel()
            throw cancelled
        }
    }

    fun run(action: suspend () -> Unit) {
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                message(noMatch)
            } finally {
                if (choices.isEmpty() && cloud == null) task = null
            }
        }
    }

    fun find(assignment: HomeworkEntity) {
        if (task != null) return
        task = assignment
        run {
            val matches = withTimeoutOrNull(8_000) { lookup.find(assignment) }
            val printed = requestedPrintedPage(assignment.text)
            when {
                matches == null -> message(noMatch)
                matches.exact.size == 1 -> openPage(assignment, matches.exact.single())
                matches.exact.size > 1 -> choices = matches.exact
                printed != null -> message(words.t(
                    "Page $printed is unavailable in the PDFs for this subject.",
                    "Страница $printed недоступна в PDF этого предмета.",
                    "Pagina $printed nu este disponibilă în fișierele PDF ale disciplinei.",
                ))
                !matches.hasIndexedPdf -> message(words.t(
                    "Index a PDF textbook for this subject in the library.",
                    "Проиндексируйте PDF-учебник этого предмета в библиотеке.",
                    "Indexează în bibliotecă un manual PDF pentru această disciplină.",
                ))
                matches.candidates.isEmpty() -> message(noMatch)
                else -> {
                    ai.refreshChatProvider()
                    val state = ai.state.value
                    if (state.modelBytes > 0) askModel(assignment, matches.candidates, useCloud = false)
                    else {
                        val provider = RemoteAiConfigStore.loadPublic(context)
                            ?.takeIf { state.remoteEnabled && state.remoteConfigured }
                        if (provider != null) cloud = CloudPageRequest(provider, matches.candidates)
                        else message(words.t(
                            "Set up AI in Lesson to search the textbook by topic.",
                            "Настройте ИИ в Lesson, чтобы искать страницу по смыслу задания.",
                            "Configurează AI în Lesson pentru a căuta pagina după tema exercițiului.",
                        ))
                    }
                }
            }
        }
    }

    task?.let { assignment ->
        if (choices.isNotEmpty()) AlertDialog(
            onDismissRequest = ::close,
            title = { Text(words.t("Choose a textbook page", "Выберите страницу учебника", "Alege pagina din manual")) },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    choices.forEach { page ->
                        val position = requireNotNull(page.source.page)
                        val label = position.printedLabel?.let {
                            words.t("Page $it · PDF ${position.filePage}", "Страница $it · PDF ${position.filePage}", "Pagina $it · PDF ${position.filePage}")
                        }
                            ?: words.t("PDF page ${position.filePage}", "Страница PDF ${position.filePage}", "Pagina PDF ${position.filePage}")
                        LessonTextButton(onClick = {
                            choices = emptyList()
                            run { openPage(assignment, page) }
                        }) { Text("${page.book.title} · $label") }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { LessonTextButton(onClick = ::close) { Text(words.cancel) } },
        )
        cloud?.let { pending ->
            val host = Uri.parse(pending.provider.endpoint).host ?: pending.provider.model
            AlertDialog(
                onDismissRequest = ::close,
                title = { Text(words.t("Find the page with AI?", "Найти страницу с ИИ?", "Cauți pagina cu AI?")) },
                text = { Text(words.t(
                    "Lesson will send the homework text and selected textbook excerpts to $host.",
                    "Lesson отправит текст задания и выбранные выдержки из учебников провайдеру $host.",
                    "Lesson va trimite textul temei și fragmentele alese din manual către $host.",
                )) },
                confirmButton = {
                    LessonTextButton(onClick = {
                        cloud = null
                        run {
                            ai.refreshChatProvider()
                            if (!ai.state.value.remoteEnabled || RemoteAiConfigStore.loadPublic(context) != pending.provider)
                                message(words.t("The AI provider changed. Try again.", "Провайдер ИИ изменился. Попробуйте ещё раз.", "Furnizorul AI s-a schimbat. Încearcă din nou."))
                            else askModel(assignment, pending.candidates, useCloud = true)
                        }
                    }) { Text(words.t("Find page", "Найти страницу", "Caută pagina")) }
                },
                dismissButton = { LessonTextButton(onClick = ::close) { Text(words.cancel) } },
            )
        }
    }
    return HomeworkPageControls(subjects, task?.id, task != null && choices.isEmpty() && cloud == null, ::find)
}

@Composable
internal fun HomeworkPageIcon(task: HomeworkEntity, controls: HomeworkPageControls) {
    if (task.subjectId !in controls.subjects) return
    val words = LocalWords.current
    val loading = controls.searching && controls.activeId == task.id
    val description = if (loading) words.t("Finding the textbook page", "Ищем страницу учебника", "Căutăm pagina din manual")
        else words.t("Open the textbook page", "Открыть страницу учебника", "Deschide pagina din manual")
    IconButton(
        enabled = controls.activeId == null,
        onClick = { controls.onTap(task) },
        modifier = Modifier.size(48.dp).testTag("assignment-textbook-${task.id}"),
    ) {
        if (loading && !LocalLessonReducedMotion.current) CircularProgressIndicator(
            Modifier.size(18.dp).semantics { contentDescription = description }, strokeWidth = 2.dp,
        ) else Icon(
            if (loading) Icons.Outlined.HourglassEmpty else Icons.AutoMirrored.Outlined.MenuBook,
            contentDescription = description, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary,
        )
    }
}
