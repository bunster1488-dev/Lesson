package app.lesson.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lesson.data.BookEntity
import app.lesson.ui.LessonOutlinedButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LessonTextField
import app.lesson.ui.LocalWords
import app.lesson.ui.Words
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import org.json.JSONArray
import org.json.JSONObject

internal data class SmartTodayTutorContext(
    val sessionStartedAt: Long,
    val stepIndex: Int,
    val subjectId: Long?,
    val subject: String,
    val assignment: String,
    val plannedMinutes: Int,
    val completedWork: List<String> = emptyList(),
    val homeworkId: Long? = null,
) {
    val chatId get() = smartTodayChatId(sessionStartedAt, stepIndex)

    fun studyContext(saved: AiStudyContext?, language: String): AiStudyContext =
        (saved ?: AiStudyContext()).let {
            it.copy(
                subject = subject,
                topic = it.topic.ifBlank { assignment.take(240) },
                language = it.language.ifBlank { language },
                minutes = plannedMinutes,
            )
        }
}

internal fun smartTodayChatId(sessionStartedAt: Long, stepIndex: Int) = "smart-today:$sessionStartedAt:$stepIndex"

internal data class SmartTodayTutorInput(
    val session: SmartTodayTutorContext,
    val opening: Boolean,
) {
    fun data(compact: Boolean = false): JSONObject = JSONObject()
        .put("subject", session.subject.take(100))
        .put("assignment", session.assignment.take(if (compact) 350 else 1000))
        .put("allocatedMinutes", session.plannedMinutes)
        .put("confirmedWork", JSONArray(session.completedWork.takeLast(if (compact) 4 else 12).map {
            it.take(if (compact) 70 else 140)
        }))
        .put("opening", opening)
}

internal data class SmartTodayTutorMessage(
    val session: SmartTodayTutorContext,
    val turnId: String,
    val question: String,
    val studyContext: AiStudyContext,
    val remote: Boolean,
    val remoteProfile: String?,
    val exchanges: List<ChatTurn>,
    val attachments: List<AiChatAttachment> = emptyList(),
)

internal data class SmartTodayTutorActions(
    val onMessage: suspend (SmartTodayTutorMessage) -> Boolean = { false },
    val onQuizCompleted: suspend (quizId: String, topic: String, correct: Int, total: Int) -> Unit = { _, _, _, _ -> },
    val onFlashcards: (suspend (SmartTodayTutorMessage) -> Unit)? = null,
)

@Composable
internal fun SmartTodayTextbookDialog(
    books: List<BookEntity>,
    selectedSources: List<AiSourceRef>,
    onClose: () -> Unit,
    onOpen: ((Long, Int) -> Unit)?,
    onSelect: (AiSourceRef) -> Unit,
    onRemove: (AiSourceRef) -> Unit,
) {
    val words = LocalWords.current
    val activePage = selectedSources.lastOrNull { it.kind == AiSourceKind.TEXTBOOK }
    var bookId by rememberSaveable { mutableStateOf(activePage?.objectId?.toLongOrNull()) }
    var menu by remember { mutableStateOf(false) }
    var pageText by rememberSaveable { mutableStateOf(activePage?.page?.filePage?.toString() ?: "1") }
    var section by rememberSaveable { mutableStateOf(activePage?.section.orEmpty()) }
    val book = books.firstOrNull { it.id == bookId } ?: books.firstOrNull { current ->
        selectedSources.any { it.kind == AiSourceKind.TEXTBOOK && it.objectId == current.id.toString() }
    } ?: books.singleOrNull()
    val isPdf = book?.let { it.mimeType.equals("application/pdf", true) || it.title.endsWith(".pdf", true) } == true
    val page = pageText.toIntOrNull()?.takeIf { it in 1..100_001 }
    val validSection = section.isBlank() || section.matches(Regex("[0-9]{1,3}(\\.[0-9]{1,3}){0,3}"))
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(words.t("Textbook", "Учебник", "Manual")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (books.isEmpty()) {
                    Text(words.t("Add a textbook for this subject in the Library.", "Добавь учебник для этого предмета в библиотеку.",
                        "Adaugă în bibliotecă un manual pentru această disciplină."))
                } else {
                    Box {
                        LessonOutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(book?.title ?: words.t("Choose a textbook", "Выбрать учебник", "Alege un manual"),
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            books.forEach { option ->
                                DropdownMenuItem(text = { Text(option.title, maxLines = 2) }, onClick = {
                                    bookId = option.id
                                    val selected = selectedSources.lastOrNull { it.objectId == option.id.toString() && it.page != null }
                                    pageText = selected?.page?.filePage?.toString() ?: "1"
                                    section = selected?.section.orEmpty()
                                    menu = false
                                })
                            }
                        }
                    }
                    selectedSources.filter { it.kind == AiSourceKind.TEXTBOOK }.forEach { source ->
                        LessonTextButton(onClick = { onRemove(source) }) {
                            val folio = requireNotNull(source.page).filePage
                            Text(words.t("Remove PDF page $folio", "Убрать страницу PDF $folio", "Elimină pagina PDF $folio"))
                        }
                    }
                    if (isPdf) {
                        LessonTextField(pageText, { pageText = it.filter(Char::isDigit).take(6) }, Modifier.fillMaxWidth(),
                            singleLine = true, isError = page == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            label = { Text(words.t("PDF file page", "Страница файла PDF", "Pagina fișierului PDF")) })
                        LessonTextField(section, { section = it.filter { char -> char.isDigit() || char == '.' }.take(15) },
                            Modifier.fillMaxWidth(), singleLine = true, isError = !validSection,
                            label = { Text(words.t("Section number (optional)", "Номер параграфа (необязательно)", "Numărul secțiunii (opțional)")) })
                    }
                }
            }
        },
        confirmButton = {
            if (book != null && isPdf) LessonTextButton(enabled = page != null && validSection, onClick = {
                onSelect(AiSourceRef(AiSourceKind.TEXTBOOK, book.id.toString(), book.title.take(160),
                    AiPage(requireNotNull(page) - 1), section.takeIf(String::isNotBlank)))
            }) { Text(words.t("Use this page", "Использовать страницу", "Folosește pagina")) }
        },
        dismissButton = {
            if (book != null && onOpen != null) LessonTextButton(enabled = !isPdf || page != null,
                onClick = { onOpen(book.id, page ?: 1) }) {
                Text(words.t("Open textbook", "Открыть учебник", "Deschide manualul"))
            } else LessonTextButton(onClick = onClose) { Text(words.t("Close", "Закрыть", "Închide")) }
        },
    )
}

@Composable
internal fun SmartTodayChatQuiz(quiz: ChatQuiz, onAnswer: (Int, Int) -> Unit) {
    val words = LocalWords.current
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            quiz.answers.forEachIndexed { index, option ->
                val question = quiz.questions[index]
                Text(question.question, style = MaterialTheme.typography.titleSmall)
                if (option == question.correctIndex) {
                    Text(words.t("Correct", "Верно", "Corect"), color = MaterialTheme.colorScheme.primary)
                } else {
                    Text(
                        words.t("Correct answer", "Правильный ответ", "Răspuns corect") + " · " + question.options[question.correctIndex],
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (question.explanation.isNotBlank()) Text(question.explanation, style = MaterialTheme.typography.bodySmall)
            }
            val index = quiz.answers.size
            val question = quiz.questions.getOrNull(index)
            if (question != null) {
                Text(question.question, style = MaterialTheme.typography.titleMedium)
                question.options.forEachIndexed { option, text ->
                    LessonOutlinedButton(onClick = { onAnswer(index, option) }, modifier = Modifier.fillMaxWidth()) {
                        Text(text)
                    }
                }
            } else if (quiz.completed) {
                Text(words.t("${quiz.score} of ${quiz.questions.size} correct", "Верно ${quiz.score} из ${quiz.questions.size}",
                    "Corecte ${quiz.score} din ${quiz.questions.size}"), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

private val bookCitation = Regex("""(?i)\[(?:book|textbook):(\d+):(\d+)(?::section:[0-9.]+)?]""")

internal fun readableBookCitations(answer: String, sources: List<AiSourceRef>, words: Words): String =
    bookCitation.replace(answer) { citation ->
        val (_, id, index) = citation.groupValues
        val source = sources.firstOrNull { it.kind == AiSourceKind.TEXTBOOK && it.objectId == id &&
            it.page?.pdfIndex?.toString() == index }
        val page = source?.page ?: return@replace ""
        val label = page.printedLabel?.let { words.t("p. $it", "стр. $it", "p. $it") }
            ?: "PDF ${page.filePage}"
        "(${source.title}, $label)"
    }

@Composable
internal fun SmartTodayCloudConsent(
    provider: String, allow: Boolean, includeHistory: Boolean, canShareHistory: Boolean,
    onClose: () -> Unit, onSave: (Boolean, Boolean) -> Unit,
) {
    val words = LocalWords.current
    var share by rememberSaveable(provider) { mutableStateOf(allow) }
    var history by rememberSaveable(provider) { mutableStateOf(includeHistory) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(words.t("Share with the cloud model", "Отправка в облако", "Trimitere către modelul cloud")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(provider, style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(share, { share = it })
                    Text(words.t("Send the assignment, question, selected PDF page images and attachments.",
                        "Передавать задание, вопрос, изображения выбранных страниц PDF и вложения.",
                        "Trimite tema, întrebarea, imaginile paginilor PDF selectate și atașamentele."))
                }
                if (canShareHistory) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(history, { history = it }, enabled = share)
                    Text(words.t("Also send up to three recent exchanges and their attachments.",
                        "Также передавать до трёх последних обменов и их вложения.",
                        "Trimite și până la trei schimburi recente, cu atașamentele lor."))
                }
            }
        },
        confirmButton = { LessonTextButton(onClick = { onSave(share, canShareHistory && history) }) { Text(words.save) } },
        dismissButton = { LessonTextButton(onClick = onClose) { Text(words.cancel) } },
    )
}
