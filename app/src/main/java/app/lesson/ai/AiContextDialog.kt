package app.lesson.ai

import app.lesson.ui.LessonIconButton
import app.lesson.ui.LessonDialog
import app.lesson.ui.LessonCheckbox
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LessonTextField
import app.lesson.ui.LocalWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun AiContextButton(
    vm: AiViewModel, context: AiStudyContext, question: String, enabled: Boolean,
    subjectId: Long? = null, noteSearch: Boolean = true, bookSearch: Boolean = true,
    sourceLimit: Int = AiContextEngine.MAX_SELECTED,
    compact: Boolean = false,
    onSave: (AiStudyContext) -> Unit,
) {
    val words = LocalWords.current
    var open by remember { mutableStateOf(false) }
    val label = words.t("Study context", "Учебный контекст", "Context de studiu")
    if (compact) LessonIconButton(enabled = enabled, onClick = { open = true }) {
        Icon(Icons.Outlined.Tune, contentDescription = label)
    } else LessonTextButton(enabled = enabled, onClick = { open = true }) {
        Text(listOfNotNull(label, context.topic.take(60).takeIf(String::isNotBlank),
            context.sources.size.takeIf { it > 0 }?.toString()).joinToString(" · "),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (open) AiContextDialog(vm, context, question, subjectId, noteSearch, bookSearch, sourceLimit,
        onClose = { open = false }, onSave = onSave)
}

@Composable
internal fun AiContextDialog(
    vm: AiViewModel, context: AiStudyContext, question: String, subjectId: Long? = null,
    noteSearch: Boolean = true, bookSearch: Boolean = true, sourceLimit: Int = AiContextEngine.MAX_SELECTED,
    onClose: () -> Unit, onSave: (AiStudyContext) -> Unit,
) {
    val words = LocalWords.current
    var pending by remember { mutableStateOf(context) }
    var proposals by remember { mutableStateOf(emptyList<StudySnippet>()) }
    var searched by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var searchFailed by remember { mutableStateOf(false) }
    var includeNotes by remember { mutableStateOf(noteSearch) }
    var includeBooks by remember { mutableStateOf(bookSearch) }
    var includePractice by remember { mutableStateOf(false) }
    var showPreferences by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var exams by remember { mutableStateOf(emptyList<StudySnippet>()) }
    LaunchedEffect(subjectId) {
        try { exams = vm.upcomingContextExams(subjectId) }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { exams = emptyList() }
    }
    LessonDialog(
        scrollBody = false,
        onDismissRequest = onClose,
        title = { Text(words.t("Study context", "Учебный контекст", "Context de studiu")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LessonTextField(pending.topic, { pending = pending.copy(topic = it.take(240)) }, Modifier.fillMaxWidth(),
                    label = { Text(words.t("Topic", "Тема", "Temă")) })
                LessonTextField(pending.subject, { pending = pending.copy(subject = it.take(100)) }, Modifier.fillMaxWidth(),
                    label = { Text(words.t("Subject", "Предмет", "Disciplină")) })
                LessonTextField(pending.schoolClass, { pending = pending.copy(schoolClass = it.take(24)) }, Modifier.fillMaxWidth(),
                    label = { Text(words.t("Class (optional)", "Класс (необязательно)", "Clasă (opțional)")) })
                LessonTextField(pending.paragraph, { pending = pending.copy(paragraph = it.take(24)) }, Modifier.fillMaxWidth(),
                    label = { Text(words.t("Section number", "Номер параграфа", "Numărul secțiunii")) })
                LessonTextButton(onClick = { showPreferences = !showPreferences }) {
                    Text(words.t("Study preferences", "Параметры занятия", "Preferințe de studiu"))
                }
                if (showPreferences) {
                    LessonTextField(pending.language, { pending = pending.copy(language = it.take(16)) }, Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text(words.t("Answer language", "Язык ответа", "Limba răspunsului")) })
                    var minutes by remember { mutableStateOf(pending.minutes?.toString().orEmpty()) }
                    val time = minutes.toIntOrNull()
                    LessonTextField(minutes, { input ->
                        minutes = input.filter(Char::isDigit).take(3)
                        pending = pending.copy(minutes = minutes.toIntOrNull()?.takeIf { it in 1..180 })
                    }, Modifier.fillMaxWidth(), singleLine = true, isError = minutes.isNotBlank() && (time == null || time !in 1..180),
                        label = { Text(words.t("Study minutes (1–180)", "Минут на занятие (1–180)", "Minute de studiu (1–180)")) })
                    listOf(
                        AiDifficulty.FOUNDATION to words.t("Basics", "Основы", "Elementar"),
                        AiDifficulty.STANDARD to words.t("Standard", "Обычный уровень", "Standard"),
                        AiDifficulty.ADVANCED to words.t("Advanced", "Углублённо", "Avansat"),
                    ).forEach { (difficulty, label) ->
                        SourceToggle(label, pending.difficulty == difficulty) { checked ->
                            pending = pending.copy(difficulty = difficulty.takeIf { checked })
                        }
                    }
                }
                Text(words.t("Search stays on this device. Selected sources accompany the question to the chosen model.",
                    "Поиск работает на устройстве. Отмеченные источники отправляются выбранной модели вместе с вопросом.",
                    "Căutarea rămâne pe dispozitiv. Sursele bifate însoțesc întrebarea către modelul ales."),
                    style = MaterialTheme.typography.bodyMedium)
                SourceToggle(words.t("Search textbooks", "Искать в учебниках", "Caută în manuale"), includeBooks) { includeBooks = it }
                SourceToggle(words.t("Search notes", "Искать в заметках", "Caută în notițe"), includeNotes) { includeNotes = it }
                SourceToggle(words.t("Find assignments and LessCards by topic", "Искать задания и LessCards по теме",
                    "Caută teme și carduri LessCards după subiect"), includePractice) { includePractice = it }
                LessonTextButton(enabled = !loading && (includeBooks || includeNotes || includePractice), onClick = {
                    loading = true
                    searchFailed = false
                    val queryContext = pending
                    scope.launch {
                        try {
                            proposals = vm.suggestContext(question, queryContext, subjectId, includeNotes, includeBooks) +
                                if (includePractice) vm.suggestContextPractice(queryContext.topic, subjectId) else emptyList()
                            searched = true
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Exception) {
                            searchFailed = true
                        } finally { loading = false }
                    }
                }) { Text(words.t("Find matching sources", "Найти подходящие источники", "Găsește surse relevante")) }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    if (loading) Text(words.t("Searching…", "Ищу…", "Se caută…"))
                    else if (searchFailed) Text(words.t("Could not read the library.", "Не удалось прочитать библиотеку.", "Biblioteca nu a putut fi citită."))
                    else if (searched && proposals.isEmpty()) Text(words.t("No matching excerpts.", "Подходящих фрагментов нет.", "Nu există fragmente potrivite."))
                }
                val refs = (context.sources + pending.sources + (exams + proposals).mapNotNull { it.ref() }).distinctBy { it.id }
                refs.forEach { ref ->
                    val selected = pending.sources.any { it.id == ref.id }
                    val page = ref.page?.let {
                        val filePage = words.t("PDF page ${it.filePage}", "Страница PDF ${it.filePage}", "Pagina PDF ${it.filePage}")
                        it.printedLabel?.let { printed ->
                            "$filePage · " + words.t("Printed $printed", "Печатная $printed", "Tipărită $printed")
                        } ?: filePage
                    }
                    SourceToggle(listOfNotNull(ref.title, page).joinToString(" · "), selected,
                        enabled = selected || pending.sources.size < sourceLimit) {
                        pending = pending.copy(sources = if (selected) pending.sources.filterNot { it.id == ref.id } else pending.sources + ref)
                    }
                    proposals.firstOrNull { it.sourceId == ref.id }?.let {
                        Text(it.text, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            LessonTextButton(onClick = { onSave(pending); onClose() }) { Text(words.t("Save", "Сохранить", "Salvează")) }
        },
        dismissButton = { LessonTextButton(onClick = onClose) { Text(words.cancel) } },
    )
}

@Composable
private fun SourceToggle(label: String, checked: Boolean, enabled: Boolean = true, onToggle: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onToggle),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LessonCheckbox(checked, onCheckedChange = null, enabled = enabled)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
