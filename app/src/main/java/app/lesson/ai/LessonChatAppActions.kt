package app.lesson.ai

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import app.lesson.data.HomeworkEntity
import app.lesson.data.LessonDatabase
import app.lesson.data.MAX_HOMEWORK_DUE_DAY
import app.lesson.data.NO_HOMEWORK_DEADLINE
import app.lesson.data.SubjectEntity
import app.lesson.ui.LessonButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LocalWords
import app.lesson.ui.PreferencesStore
import app.lesson.ui.Words
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal object LessonChatAppActions {
    const val MODULE = "LESSON_APP"
    private const val MAX_HOMEWORK_TEXT = 800

    sealed interface Intent {
        data class Homework(val request: String) : Intent
        data class Theme(val id: String) : Intent
        data class Accent(val index: Int) : Intent
    }

    sealed interface Proposal {
        data class Homework(val subjectId: Long, val subject: String, val text: String, val dueDay: Long) : Proposal
        data class Theme(val id: String) : Proposal
        data class Accent(val index: Int) : Proposal
    }

    data class Result(val answer: String, val proposal: String? = null)

    private val homeworkCommand = Regex(
        """^(?:(?:please,?\s+)?(?:add|create|save|record)\s+(?:(?:a|my)\s+)?(?:homework(?:\s+assignment)?|assignment)|""" +
            """(?:пожалуйста,?\s+)?(?:добавь(?:те)?|создай(?:те)?|запиши(?:те)?|сохрани(?:те)?)\s+(?:мне\s+)?(?:домашн(?:ее|юю)\s+(?:задание|работу)|домашку|дз)|""" +
            """(?:te rog,?\s+)?(?:adauga|creeaza|salveaza|inregistreaza)\s+(?:(?:o|noua)\s+)?(?:tema(?:\s+pentru\s+acasa)?))(?=\s|$)""",
    )
    private val subjectPrefix = Regex("""^(?:for|on|in|по(?:\s+предмету)?|для|de la|pentru|la)\s+""")
    private val dateSeparator = Regex("""\s+(?:due(?:\s+on)?|by|до|на|к|pana(?:\s+pe|\s+la)?|pentru|pe)(?:\s+|$)""")
    private val dateSuffix = Regex(
        """\s+((?:the day after tomorrow|day after tomorrow|today|tomorrow|сегодня|завтра|послезавтра|azi|astazi|maine|poimaine|no deadline|без срока|без даты|fara termen|fara data)|(?:\d{4}-\d{2}-\d{2}|\d{1,2}[./]\d{1,2}[./]\d{4}))$""",
    )
    private val numericDate = Regex("""(\d{1,2})([./])(\d{1,2})\2(\d{4})""")
    private val politePrefix = Regex("""^(?:please,?|пожалуйста,?|te rog,?)\s+""")
    private val rejectedHomeworkRequest = Regex(
        """(?:^|\s)(?:not|never|don't|do not|не|никогда|nu|niciodata)(?=\s|$)|[?]""",
    )
    private val themeCommand = Regex(
        """^(?:(?:set|change|switch) (?:the |app |lesson )?theme (?:to )?|(?:switch to|enable|use|turn on) (?:the )?|""" +
            """(?:смени|поменяй|измени|установи) тему (?:на )?|(?:включи|выбери|установи) |""" +
            """(?:schimba|seteaza) tema (?:la |pe )?|(?:activeaza|foloseste|alege) )(.+?)(?: (?:theme|mode|тему))?$""",
    )
    private val directTheme = Regex(
        """^(?:make (?:the app|lesson) |сделай (?:приложение|lesson) |fa (?:aplicatia|lesson) )(.+)$""",
    )
    private val accentCommand = Regex(
        """^(?:(?:set|change|switch) (?:the |app )?accent(?: colou?r)? (?:to )?|(?:use|enable) (?:a |the )?|""" +
            """(?:смени|поменяй|измени|установи|сделай) (?:цвет акцента|акцент(?:ный цвет)?) (?:на )?|""" +
            """(?:измени|выбери|установи|сделай) |""" +
            """(?:schimba|seteaza) (?:culoarea de accent|accentul) (?:la |pe )?)(.+?)(?: (?:accent(?: colou?r)?|акцент))?$""",
    )
    private val colourCommand = Regex(
        """^(?:(?:set|change|switch) (?:the )?colou?r to|(?:смени|поменяй|измени|установи) цвет на|""" +
            """(?:schimba|seteaza) culoarea (?:in|la|pe)) (.+)$""",
    )
    private val accentWord = Regex("""accent|акцент""")
    private val themeNames = mapOf(
        "system" to setOf("system", "system default", "системную", "системная", "системный", "sistem", "tema sistemului"),
        "light" to setOf("light", "светлую", "светлая", "светлый", "светлым", "luminoasa", "tema luminoasa"),
        "amoled" to setOf("dark", "amoled", "black", "amoled dark", "темную", "темная", "темный", "темным", "черную",
            "intunecata", "tema intunecata", "neagra", "tema amoled"),
    )
    private val accentNames = listOf(
        setOf("auto", "system", "system default", "авто", "системный", "culorile sistemului", "automat"),
        setOf("green", "зеленый", "зеленым", "зеленого", "verde"),
        setOf("blue", "синий", "синим", "синего", "голубой", "голубым", "голубого", "albastru"),
        setOf("orange", "оранжевый", "оранжевым", "оранжевого", "portocaliu"),
        setOf("purple", "violet", "фиолетовый", "фиолетовым", "фиолетового", "mov"),
        setOf("pink", "розовый", "розовым", "розового", "roz"),
        setOf("teal", "turquoise", "бирюзовый", "бирюзовым", "бирюзового", "turcoaz"),
    )
    private val subjectCases = mapOf(
        "математике" to "математика",
        "алгебре" to "алгебра",
        "геометрии" to "геометрия",
        "физике" to "физика",
        "химии" to "химия",
        "биологии" to "биология",
        "географии" to "география",
        "истории" to "история",
        "информатике" to "информатика",
        "русскому языку" to "русский язык",
        "английскому языку" to "английский язык",
    )

    fun intent(question: String): Intent? {
        if (question.length > 1600) return null
        val trimmed = question.trim()
        val command = normalize(trimmed.substringBefore(':'))
        val homeworkMatch = homeworkCommand.find(command)
        if (homeworkMatch != null && !rejectedHomeworkRequest.containsMatchIn(command)) {
            // Slice the original text at the match boundary so the assignment keeps its spelling.
            val wordsInPrefix = homeworkMatch.value.split(' ').size
            val wordEnd = originalWords.findAll(trimmed).take(wordsInPrefix).lastOrNull()?.range?.last ?: return null
            return Intent.Homework(trimmed.substring(wordEnd + 1).trim())
        }
        val appearance = normalize(trimmed).replaceFirst(politePrefix, "").trimEnd('.', '!')
        val accentValue = (if (accentWord.containsMatchIn(appearance)) accentCommand else colourCommand)
            .matchEntire(appearance)?.groupValues?.get(1)
        if (accentValue != null) {
            val index = accentNames.indexOfFirst { accentValue in it }
            return index.takeIf { it >= 0 }?.let { Intent.Accent(it) }
        }
        val value = (themeCommand.matchEntire(appearance) ?: directTheme.matchEntire(appearance))?.groupValues?.get(1)
            ?: return null
        return themeNames.entries.firstOrNull { value in it.value }?.let { Intent.Theme(it.key) }
    }

    suspend fun propose(context: Context, intent: Intent, w: Words): Result {
        val subjects = if (intent is Intent.Homework) LessonDatabase.get(context).dao().allSubjects() else emptyList()
        return propose(intent, subjects, LocalDate.now(), w)
    }

    fun propose(intent: Intent, subjects: List<SubjectEntity>, today: LocalDate, w: Words): Result {
        val action = when (intent) {
            is Intent.Homework -> {
                val header = normalize(intent.request.substringBefore(':')).replaceFirst(subjectPrefix, "")
                val text = intent.request.substringAfter(':', "").trim()
                if (header.isBlank() || text.isBlank()) return Result(homeworkFormat(w))
                val completeSubject = subjects.any { normalize(it.name) == header }
                val separator = if (completeSubject) null else dateSeparator.findAll(header).lastOrNull()
                val suffix = if (!completeSubject && separator == null) dateSuffix.find(header) else null
                val subject = header.substring(0, separator?.range?.first ?: suffix?.range?.first ?: header.length).trim()
                val matching = subjects.filter { normalize(it.name) == subject }
                    .ifEmpty { subjects.filter { normalize(it.name) == subjectCases[subject] } }
                val storedSubject = matching.singleOrNull() ?: return Result(subjectQuestion(w))
                val date = when {
                    separator != null -> header.substring(separator.range.last + 1)
                    suffix != null -> suffix.groupValues[1]
                    else -> null
                }?.trim()?.trimEnd('.', '!')
                val dueDay = if (date == null) NO_HOMEWORK_DEADLINE else dueDay(date, today) ?: return Result(dateQuestion(w))
                if (text.length > MAX_HOMEWORK_TEXT) return Result(w.t(
                    "Use up to $MAX_HOMEWORK_TEXT characters for the homework text.",
                    "Сократи текст задания до $MAX_HOMEWORK_TEXT символов.",
                    "Folosește cel mult $MAX_HOMEWORK_TEXT de caractere pentru textul temei.",
                ))
                Proposal.Homework(storedSubject.id, storedSubject.name, text, dueDay)
            }
            is Intent.Theme -> Proposal.Theme(intent.id)
            is Intent.Accent -> Proposal.Accent(intent.index)
        }
        return Result(w.t(
            "Review the details and confirm below.",
            "Проверь данные и подтверди действие ниже.",
            "Verifică detaliile și confirmă mai jos.",
        ), encode(action))
    }

    private fun dueDay(value: String, today: LocalDate): Long? = when (value) {
        "no deadline", "без срока", "без даты", "fara termen", "fara data" -> NO_HOMEWORK_DEADLINE
        "today", "сегодня", "azi", "astazi" -> today.toEpochDay()
        "tomorrow", "завтра", "maine" -> today.plusDays(1).toEpochDay()
        "day after tomorrow", "the day after tomorrow", "послезавтра", "poimaine" -> today.plusDays(2).toEpochDay()
        else -> runCatching {
            val date = numericDate.matchEntire(value)?.destructured?.let { (day, _, month, year) ->
                LocalDate.of(year.toInt(), month.toInt(), day.toInt())
            } ?: LocalDate.parse(value)
            date.takeIf { it >= today && it.toEpochDay() <= MAX_HOMEWORK_DUE_DAY }?.toEpochDay()
        }.getOrNull()
    }

    private fun homeworkFormat(w: Words) = w.t(
        "Include a subject and the homework text. Try “Add homework for Math: Exercise 5”.",
        "Укажи предмет и текст задания. Например, «Добавь домашку по математике: упражнение 5».",
        "Scrie disciplina și textul temei. Încearcă „Adaugă o temă la Matematică: exercițiul 5”.",
    )

    private fun subjectQuestion(w: Words) = w.t(
        "Which subject is this for? Repeat the request with the exact subject name from your planner.",
        "Для какого предмета это задание? Повтори запрос с точным названием предмета из плана.",
        "Pentru ce disciplină este tema? Repetă cererea cu numele exact al disciplinei din orar.",
    )

    private fun dateQuestion(w: Words) = w.t(
        "When is the homework due? Repeat the request with “due tomorrow”, a date in YYYY-MM-DD format, or “no deadline”.",
        "Когда нужно сдать задание? Повтори запрос со словами «на завтра», датой в формате ДД.ММ.ГГГГ или словами «без срока».",
        "Când trebuie predată tema? Repetă cererea cu „pe mâine”, o dată în format ZZ.LL.AAAA sau „fără termen”.",
    )

    private fun encode(action: Proposal): String = JSONObject().put("module", MODULE).apply {
        when (action) {
            is Proposal.Homework -> put("op", "HOMEWORK").put("subjectId", action.subjectId)
                .put("subject", action.subject).put("text", action.text).put("dueDay", action.dueDay)
            is Proposal.Theme -> put("op", "THEME").put("theme", action.id)
            is Proposal.Accent -> put("op", "ACCENT").put("accent", action.index)
        }
    }.toString()

    fun decode(raw: JSONObject): Proposal? {
        if (raw.optString("module") != MODULE) return null
        return when (raw.optString("op")) {
            "HOMEWORK" -> {
                val id = raw.optLong("subjectId", 0)
                val subject = raw.opt("subject") as? String ?: return null
                val text = raw.opt("text") as? String ?: return null
                val dueDay = raw.optLong("dueDay", Long.MIN_VALUE)
                if (id <= 0 || subject.isBlank() || subject.length > 200 || text.isBlank() || text.length > MAX_HOMEWORK_TEXT ||
                    (dueDay != NO_HOMEWORK_DEADLINE && dueDay !in 0..MAX_HOMEWORK_DUE_DAY)
                ) return null
                Proposal.Homework(id, subject, text, dueDay)
            }
            "THEME" -> raw.optString("theme").takeIf { it in themeNames }?.let { Proposal.Theme(it) }
            "ACCENT" -> raw.optInt("accent", -1).takeIf { it in accentNames.indices }?.let { Proposal.Accent(it) }
            else -> null
        }
    }

    // Match the editor's stable, JSON-safe record IDs without reusing an ID across chat turns.
    fun homeworkId(chatId: String, turnId: String): Long =
        (UUID.nameUUIDFromBytes("lesson-chat-homework:$chatId:$turnId".toByteArray(Charsets.UTF_8))
            .mostSignificantBits and 0x1FFFFFFFFFFFFFL).coerceAtLeast(1)

    suspend fun confirm(context: Context, action: Proposal, chatId: String, turnId: String): String = when (action) {
        is Proposal.Homework -> {
            val database = LessonDatabase.get(context)
            database.withTransaction {
                val dao = database.dao()
                val id = homeworkId(chatId, turnId)
                val existing = dao.homeworkForContext(id)
                if (existing != null) {
                    return@withTransaction if (existing.subjectId == action.subjectId && existing.text == action.text &&
                        existing.dueEpochDay == action.dueDay && existing.kind == "HOMEWORK"
                    ) "app_homework_saved" else "app_homework_changed"
                }
                if (dao.allSubjects().none { it.id == action.subjectId && it.name == action.subject }) {
                    return@withTransaction "app_subject_changed"
                }
                dao.upsertHomework(HomeworkEntity(id = id, subjectId = action.subjectId, text = action.text, dueEpochDay = action.dueDay))
                "app_homework_saved"
            }
        }
        is Proposal.Theme -> {
            PreferencesStore(context).saveAppearance(themeId = action.id)
            "app_theme_saved"
        }
        is Proposal.Accent -> {
            PreferencesStore(context).saveAppearance(accentIndex = action.index)
            "app_accent_saved"
        }
    }

    fun themeLabel(id: String, w: Words): String = when (id) {
        "system" -> w.t("System", "Системная", "Sistem")
        "light" -> w.t("Light", "Светлая", "Luminoasă")
        else -> "AMOLED"
    }

    fun accentLabel(index: Int, w: Words): String = when (index) {
        0 -> w.t("Auto · system", "Авто · цвета системы", "Auto · culorile sistemului")
        1 -> w.t("Green", "Зелёный", "Verde")
        2 -> w.t("Blue", "Голубой", "Albastru")
        3 -> w.t("Orange", "Оранжевый", "Portocaliu")
        4 -> w.t("Purple", "Фиолетовый", "Violet")
        5 -> w.t("Pink", "Розовый", "Roz")
        else -> w.t("Teal", "Бирюзовый", "Turcoaz")
    }

    private val whitespace = Regex("""\s+""")
    private val originalWords = Regex("""[^\s:]+""")
    private val accents = mapOf('ă' to 'a', 'â' to 'a', 'î' to 'i', 'ș' to 's', 'ş' to 's', 'ț' to 't', 'ţ' to 't', 'ё' to 'е')

    private fun normalize(value: String): String = value.lowercase(Locale.ROOT)
        .map { accents[it] ?: it }.joinToString("").trim().replace(whitespace, " ")
}

@Composable
internal fun LessonChatAppActionCard(chatId: String, turn: ChatTurn, store: LessonChatStore, raw: JSONObject) {
    val action = remember(raw) { LessonChatAppActions.decode(raw) } ?: return
    val context = LocalContext.current
    val w = LocalWords.current
    val scope = rememberCoroutineScope()
    var status by remember(chatId, turn.id, turn.scheduleOutcome) { mutableStateOf(turn.scheduleOutcome) }
    var busy by remember(chatId, turn.id) { mutableStateOf(false) }
    var failed by remember(chatId, turn.id) { mutableStateOf(false) }

    fun resolve(confirm: Boolean) {
        if (busy || status != null) return
        busy = true
        failed = false
        scope.launch {
            try {
                withContext(NonCancellable) {
                    val result = if (confirm) LessonChatAppActions.confirm(context, action, chatId, turn.id) else "cancelled"
                    store.saveScheduleOutcome(chatId, turn.id, result)
                    status = result
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
            }
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val title = when (action) {
                is LessonChatAppActions.Proposal.Homework -> w.t("Add homework", "Добавить домашнее задание", "Adaugă o temă")
                is LessonChatAppActions.Proposal.Theme -> w.t("Change theme", "Изменить тему", "Schimbă tema")
                is LessonChatAppActions.Proposal.Accent -> w.t("Change accent colour", "Изменить цвет акцента", "Schimbă culoarea de accent")
            }
            Text(title, style = MaterialTheme.typography.titleMedium)
            when (action) {
                is LessonChatAppActions.Proposal.Homework -> {
                    Text(action.subject)
                    Text(action.text)
                    Text(if (action.dueDay == NO_HOMEWORK_DEADLINE) w.t("No deadline", "Без срока", "Fără termen")
                    else LocalDate.ofEpochDay(action.dueDay)
                        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(w.locale)))
                }
                is LessonChatAppActions.Proposal.Theme -> Text(LessonChatAppActions.themeLabel(action.id, w))
                is LessonChatAppActions.Proposal.Accent -> Text(LessonChatAppActions.accentLabel(action.index, w))
            }
            if (failed) Text(w.error, color = MaterialTheme.colorScheme.error)
            val outcome = when (status) {
                "cancelled" -> w.t("Proposal cancelled", "Предложение отменено", "Propunere anulată")
                "app_homework_saved" -> w.t("Homework saved to Planner", "Задание сохранено в план", "Tema a fost salvată în orar")
                "app_homework_changed" -> w.t(
                    "A homework entry was changed. Repeat the request to create a new entry.",
                    "Запись задания изменилась. Повтори запрос, чтобы создать новое задание.",
                    "O temă a fost modificată. Repetă cererea pentru a crea o temă nouă.",
                )
                "app_subject_changed" -> w.t(
                    "The subject changed. Repeat your request with its current name.",
                    "Предмет изменился. Повтори запрос с его актуальным названием.",
                    "Disciplina s-a schimbat. Repetă cererea cu numele ei actual.",
                )
                "app_theme_saved" -> w.t("Theme applied", "Тема изменена", "Tema a fost aplicată")
                "app_accent_saved" -> w.t("Accent colour applied", "Цвет акцента изменён", "Culoarea de accent a fost aplicată")
                else -> null
            }
            if (outcome != null) {
                Text(outcome, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LessonButton(onClick = { resolve(true) }, enabled = !busy) {
                        Text(if (action is LessonChatAppActions.Proposal.Homework) w.save else w.t("Apply", "Применить", "Aplică"))
                    }
                    LessonTextButton(onClick = { resolve(false) }, enabled = !busy) { Text(w.cancel) }
                }
            }
        }
    }
}
