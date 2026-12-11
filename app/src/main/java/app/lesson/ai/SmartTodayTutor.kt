package app.lesson.ai

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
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
import app.lesson.ui.LessonDialog
import app.lesson.ui.LessonDropdownMenu
import app.lesson.ui.LessonDropdownMenuItem
import app.lesson.ui.LessonOutlinedButton
import app.lesson.ui.LessonCheckbox
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LessonTextField
import app.lesson.ui.LocalWords
import app.lesson.ui.Words
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import org.json.JSONArray
import org.json.JSONObject

private val wholeBookRequest = Regex(
    """(?iu)(?:весь|целый|всей|всему|whole|entire|full|tot)\s+(?:учебник\p{L}*|книг\p{L}*|textbook|book|manual\p{L}*)|(?:учебник\p{L}*|книг\p{L}*|textbook|manual\p{L}*)\s+целиком""",
)

internal fun requestsWholeStudyBook(question: String): Boolean = wholeBookRequest.containsMatchIn(question)

private val textbookWords = Regex(
    """(?iu)(?<!\p{L})(?:учебник\p{L}*|книг\p{L}*|textbook|book|manual\p{L}*|carte\p{L}*|pdf)(?!\p{L})""",
)
private val textbookImageWords = Regex(
    """(?iu)(?<!\p{L})(?:фото\p{L}*|фотк\p{L}*|изображ\p{L}*|картин\p{L}*|рисун\p{L}*|иллюстрац\p{L}*|схем\p{L}*|диаграм\p{L}*|images?|photos?|figures?|diagrams?|illustrations?|imagin(?:e|ea|i|ii|ile|ilor)|desen\p{L}*|figur\p{L}*)(?!\p{L})""",
)

internal fun isTextbookImageRequest(question: String, hasTextbook: Boolean): Boolean =
    textbookImageWords.containsMatchIn(question) &&
        (textbookWords.containsMatchIn(question) || hasExplicitWholeBookTargets(question) || hasTextbook) &&
        !LessonWebSearch.explicitlyRequested(question)

internal fun isLibraryBookRequest(question: String, hasTextbook: Boolean): Boolean =
    !LessonWebSearch.explicitlyRequested(question) &&
        (textbookWords.containsMatchIn(question) || hasExplicitWholeBookTargets(question) ||
            (hasTextbook && textbookImageWords.containsMatchIn(question)))

private val standaloneChatReply = Regex(
    """(?iu)^(?:привет|здравствуй(?:те)?|спасибо|ок(?:ей)?|да|нет|hi|hello|thanks|thank you|ok(?:ay)?|yes|no|bună|salut|mulțumesc|da|nu)[\s.!?,]*$""",
)

internal fun shouldLookUpStudyMaterial(question: String, assignment: String, hasTextbook: Boolean): Boolean {
    val request = question.trim()
    if (request.isEmpty() || LessonWebSearch.explicitlyRequested(request) || isSmartHomeworkCommand(request)) return false
    if (isLibraryBookRequest(request, hasTextbook)) return true
    return (assignment.isNotBlank() || hasTextbook) && !standaloneChatReply.matches(request)
}

// Follow-ups can reuse the topic from the most recent answer that cited the library.
private val studyContinuation = Regex(
    """(?iu)^(?:а\s+)?(?:почему[?!.]*$|объясни\s+(?:это|проще|ещё|еще|подробнее)|продолжи|приведи\s+(?:ещё\s+|еще\s+)?пример|покажи\s+(?:ещё\s+|еще\s+)?пример|why[?!.]*$|explain\s+(?:this|that|it|again|more|in simpler)|go on|continue|(?:give|show)\s+(?:me\s+)?(?:an|another)\s+example|de ce[?!.]*$|explică\s+(?:asta|mai)|continuă|dă-mi\s+(?:încă\s+)?un exemplu)""",
)
private val standaloneStudyQuestion = Regex(
    """(?iu)(?<!\p{L})(?:объясн\p{L}*|подгот\p{L}*|разбер\p{L}*|повтор\p{L}*|закон\p{L}*|формул\p{L}*|параграф\p{L}*|упражнен\p{L}*|экзамен\p{L}*|что такое|чем отлич\p{L}*|почему происходит|как работает|what (?:is|are)|how (?:does|do)|why (?:does|do)|explain|compare|describe|define|review|revise|prepare|practice|homework|exam|test|explic\p{L}*|diferenț\p{L}*|definește|ce (?:este|înseamnă)|cum funcționează|pregăt\p{L}*|recapitul\p{L}*|temă|examen)(?!\p{L})""",
)
private val casualQuestion = Regex("""(?iu)^(?:как дела|как ты|how are you|how's it going|ce mai faci|cum ești)[\s.!?,]*$""")

internal fun studyFollowUp(question: String): Boolean = studyContinuation.containsMatchIn(question.trim())

internal fun shouldLookUpChatMaterial(question: String, topic: String, hasTextbook: Boolean): Boolean {
    val request = question.trim()
    if (shouldLookUpStudyMaterial(request, topic, hasTextbook)) return true
    return request.isNotEmpty() && !standaloneChatReply.matches(request) && !casualQuestion.matches(request) &&
        !LessonWebSearch.explicitlyRequested(request) && !isSmartHomeworkCommand(request) &&
        standaloneStudyQuestion.containsMatchIn(request)
}

internal fun AiStudyContext.withAutomaticStudyTextbook(
    books: List<BookEntity>, subjectId: Long?, question: String = "",
): AiStudyContext {
    if (textbook != null || !searchLibrary) return this
    val pdfs = books.filter(BookEntity::isHomeworkPdf)
    val named = pdfs.singleOrNull { book ->
        val title = book.title.replace(Regex("(?i)[.]pdf$"), "").trim()
        title.length >= 4 && question.contains(title, ignoreCase = true)
    }
    val selectedIds = sources.filter { it.kind == AiSourceKind.TEXTBOOK }.mapNotNull { it.objectId.toLongOrNull() }
    val attached = selectedIds.firstNotNullOfOrNull { id -> pdfs.firstOrNull { it.id == id } }
    val bySubject = pdfs.singleOrNull { subjectId != null && it.subjectId == subjectId }
    val onlyAvailable = pdfs.singleOrNull()?.takeIf { subjectId == null || it.subjectId == null }
    val book = named ?: attached ?: bySubject ?: onlyAvailable ?: return this
    return copy(textbook = ChatTextbook(book.id, fullScan = false))
}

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
                searchLibrary = true,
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

internal data class ChatCloudAccess(val provider: String, val history: Boolean) : java.io.Serializable

internal data class SmartTodayTutorActions(
    val cloudAccess: ChatCloudAccess? = null,
    val onCloudAccess: (ChatCloudAccess?) -> Unit = {},
    val chatModelId: String? = null,
    val onChatModel: (String) -> Unit = {},
    val webResearch: Boolean = false,
    val onWebResearch: (Boolean) -> Unit = {},
    val onMessage: suspend (SmartTodayTutorMessage) -> Boolean = { false },
    val onQuizCompleted: suspend (quizId: String, topic: String, correct: Int, total: Int) -> Unit = { _, _, _, _ -> },
    val onFlashcards: (suspend (SmartTodayTutorMessage) -> Unit)? = null,
    val isCurrentStep: () -> Boolean = { true },
)

@Composable
internal fun SmartTodayTextbookDialog(
    books: List<BookEntity>,
    selectedSources: List<AiSourceRef>,
    textbook: ChatTextbook?,
    supportsWholePdf: Boolean,
    onSelectTextbook: (ChatTextbook?) -> Unit,
    onClose: () -> Unit,
    onOpen: ((Long, Int) -> Unit)?,
    onSelect: (AiSourceRef) -> Unit,
    onRemove: (AiSourceRef) -> Unit,
) {
    val words = LocalWords.current
    val activePage = selectedSources.lastOrNull { it.kind == AiSourceKind.TEXTBOOK }
    var bookId by rememberSaveable { mutableStateOf(textbook?.id ?: activePage?.objectId?.toLongOrNull()) }
    var menu by remember { mutableStateOf(false) }
    var pageText by rememberSaveable { mutableStateOf(activePage?.page?.filePage?.toString() ?: "1") }
    var section by rememberSaveable { mutableStateOf(activePage?.section.orEmpty()) }
    val book = books.firstOrNull { it.id == bookId } ?: books.firstOrNull { current ->
        selectedSources.any { it.kind == AiSourceKind.TEXTBOOK && it.objectId == current.id.toString() }
    } ?: books.singleOrNull()
    val isPdf = book?.let { it.mimeType.equals("application/pdf", true) || it.title.endsWith(".pdf", true) } == true
    val page = pageText.toIntOrNull()?.takeIf { it in 1..100_001 }
    val validSection = section.isBlank() || section.matches(Regex("[0-9]{1,3}(\\.[0-9]{1,3}){0,3}"))
    LessonDialog(
        scrollBody = false,
        onDismissRequest = onClose,
        title = { Text(words.t("Textbook", "Учебник", "Manual")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (books.isEmpty()) {
                    Text(words.t("Add a textbook for this subject in the Library.", "Добавь учебник для этого предмета в библиотеку.",
                        "Adaugă în bibliotecă un manual pentru această disciplină."))
                } else {
                    Box {
                        LessonOutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(book?.title ?: words.t("Choose a textbook", "Выбрать учебник", "Alege un manual"),
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        LessonDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            books.forEach { option ->
                                LessonDropdownMenuItem(text = { Text(option.title, maxLines = 2) }, onClick = {
                                    bookId = option.id
                                    val selected = selectedSources.lastOrNull { it.objectId == option.id.toString() && it.page != null }
                                    pageText = selected?.page?.filePage?.toString() ?: "1"
                                    section = selected?.section.orEmpty()
                                    menu = false
                                })
                            }
                        }
                    }
                    if (book != null) {
                        val canSearch = isPdf || book.mimeType.equals("text/plain", true) || book.title.endsWith(".txt", true)
                        if (canSearch) {
                            val searchesBook = textbook?.id == book.id
                            Row(
                                Modifier.fillMaxWidth().toggleable(searchesBook, role = Role.Checkbox) {
                                    onSelectTextbook(if (it) ChatTextbook(book.id) else null)
                                }.padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                LessonCheckbox(searchesBook, onCheckedChange = null)
                                Column {
                                    Text(words.t("Prioritize this textbook", "Искать сначала в этом учебнике", "Caută mai întâi în acest manual"))
                                    Text(if (searchesBook) words.t("On", "Включено", "Activat") else words.t("Off", "Выключено", "Dezactivat"),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Text(words.t("PDFs from your library are available for on-device search.",
                                "PDF из библиотеки доступны для поиска на устройстве.",
                                "PDF-urile din bibliotecă sunt disponibile pentru căutare pe dispozitiv."),
                                style = MaterialTheme.typography.bodySmall)
                        }
                        if (supportsWholePdf && isPdf) {
                            val sendsPdf = textbook?.id == book.id && textbook.sendFullPdf
                            Row(
                                Modifier.fillMaxWidth().toggleable(sendsPdf, role = Role.Checkbox) {
                                    onSelectTextbook(ChatTextbook(book.id, sendFullPdf = it))
                                }.padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                LessonCheckbox(sendsPdf, onCheckedChange = null)
                                Text(words.t("Send the full PDF via OpenRouter", "Отправлять весь PDF через OpenRouter", "Trimite PDF-ul întreg prin OpenRouter"))
                            }
                        }
                    }
                    selectedSources.filter { it.kind == AiSourceKind.TEXTBOOK }.forEach { source ->
                        LessonTextButton(onClick = { onRemove(source) }) {
                            val folio = requireNotNull(source.page).filePage
                            Text(words.t("Remove PDF page $folio", "Убрать страницу PDF $folio", "Elimină pagina PDF $folio"))
                        }
                    }
                    if (book != null && onOpen != null) LessonTextButton(enabled = !isPdf || page != null,
                        onClick = { onOpen(book.id, page ?: 1) }) {
                        Text(words.t("Open textbook", "Открыть учебник", "Deschide manualul"))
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
            LessonTextButton(onClick = onClose) { Text(words.t("Done", "Готово", "Gata")) }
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
internal fun ChatCloudConsent(
    provider: String, allowed: Boolean, includeHistory: Boolean, canShareHistory: Boolean,
    inSession: Boolean, fullPdf: Boolean, onClose: () -> Unit, onSave: (Boolean, Boolean) -> Unit,
) {
    val words = LocalWords.current
    var history by rememberSaveable(provider) { mutableStateOf(includeHistory) }
    LessonDialog(
        scrollBody = false,
        onDismissRequest = onClose,
        title = { Text(words.t("Share with the cloud model", "Отправка в облако", "Trimitere către modelul cloud")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(provider, style = MaterialTheme.typography.titleSmall)
                if (inSession) Text(words.t(
                    "For this study session, the provider can receive your assignment, messages, relevant library excerpts and attachments.",
                    "На время этой подготовки провайдер сможет получать задание, сообщения, подходящие фрагменты библиотеки и вложения.",
                    "În această sesiune, furnizorul poate primi tema, mesajele, fragmente relevante din bibliotecă și atașamentele.",
                )) else Text(words.t(
                    "For this chat, the provider can receive your messages, relevant library excerpts, selected sources and attachments.",
                    "В этом чате провайдер сможет получать сообщения, подходящие фрагменты библиотеки, выбранные источники и вложения.",
                    "În acest chat, furnizorul poate primi mesajele, fragmente relevante din bibliotecă, sursele selectate și atașamentele.",
                ))
                if (fullPdf) Text(words.t(
                    "Messages with this textbook selected include its full PDF.",
                    "К сообщениям с этим учебником будет прилагаться полный PDF.",
                    "Mesajele cu acest manual selectat vor include PDF-ul întreg.",
                ))
                if (allowed && canShareHistory) Row(verticalAlignment = Alignment.CenterVertically) {
                    LessonCheckbox(history, { history = it })
                    Text(words.t("Also send up to three recent exchanges and their attachments.",
                        "Также передавать до трёх последних обменов и их вложения.",
                        "Trimite și până la trei schimburi recente, cu atașamentele lor."))
                }
            }
        },
        confirmButton = {
            LessonTextButton(onClick = { onSave(true, allowed && canShareHistory && history) }) {
                Text(if (allowed) words.save else words.t("Allow", "Разрешить", "Permite"))
            }
        },
        dismissButton = {
            if (allowed) LessonTextButton(onClick = { onSave(false, false) }) {
                Text(words.t("Turn off sharing", "Отключить отправку", "Oprește trimiterea"))
            } else LessonTextButton(onClick = onClose) { Text(words.cancel) }
        },
    )
}
