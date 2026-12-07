package app.lesson.ai

import androidx.room.withTransaction
import app.lesson.data.HomeworkEntity
import app.lesson.data.HomeworkStep
import app.lesson.data.HomeworkSteps
import app.lesson.data.LessonDatabase
import app.lesson.data.MAX_HOMEWORK_DUE_DAY
import app.lesson.data.MIN_HOMEWORK_DUE_DAY
import app.lesson.data.NO_HOMEWORK_DEADLINE
import app.lesson.data.SubjectEntity
import app.lesson.data.hasDeadline
import app.lesson.lesscards.LessCardsCardEntity
import app.lesson.lesscards.LessCardsDeckEntity
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale

internal data class SmartHomeworkPreview(
    val action: AiHomeworkIntent,
    val subject: SubjectEntity,
    val before: HomeworkEntity?,
    val after: HomeworkEntity,
    val exercises: List<String>,
    val allStepsDone: Boolean,
    internal val proposal: AiBlockContent.HomeworkAction,
    internal val activeHomeworkId: Long?,
)

internal data class SmartHomeworkReceipt(
    val action: AiHomeworkIntent,
    val before: HomeworkEntity?,
    val after: HomeworkEntity,
    val exercises: List<String>,
)

internal data class SmartCardPreview(
    val deck: LessCardsDeckEntity?,
    val newDeck: String?,
    val drafts: List<StudyPackCardDraft>,
    val duplicateIndexes: Set<Int>,
    val invalidIndexes: Set<Int>,
) {
    val canSave get() = (deck != null || newDeck != null) && drafts.isNotEmpty() && invalidIndexes.isEmpty()
}

internal data class SmartCardsReceipt(val deckId: Long?, val insertedIds: List<Long>) {
    val count get() = insertedIds.size
}

internal class SmartTodayActions(private val database: LessonDatabase) {
    private val homeworkDao = database.dao()
    private val cardsDao = database.lessCardsDao()
    val decks = cardsDao.observeDecks()

    suspend fun homeworkInput(
        question: String, activeSubjectId: Long?, activeHomeworkId: Long?, compact: Boolean = false,
    ): String =
        database.withTransaction {
            val subjects = homeworkDao.allSubjects().sortedByDescending { it.id == activeSubjectId }.take(if (compact) 4 else 28)
            val assignments = homeworkDao.allHomework().asSequence()
                .filter { it.kind == "HOMEWORK" && (!it.completed || it.id == activeHomeworkId) }
                .sortedWith(compareByDescending<HomeworkEntity> { it.id == activeHomeworkId }
                    .thenByDescending { it.subjectId == activeSubjectId }.thenBy { it.dueEpochDay }.thenBy { it.id })
                .take(if (compact) 3 else 16)
                .map { item ->
                    val steps = runCatching { HomeworkSteps.decode(item.stepsJson) }.getOrDefault(emptyList())
                    JSONObject().put("id", item.id).put("subjectId", item.subjectId)
                        .put("text", item.text.take(if (compact) 95 else 260)).put("dueDate", item.dateOrNull())
                        .put("exerciseIds", JSONArray(SmartTodayActionRules.assignmentExercises(item).take(if (compact) 8 else 20)))
                        .put("completed", item.completed).apply {
                            if (!compact) put("steps", JSONArray(steps.take(6).map { step ->
                                JSONObject().put("text", step.text.take(65)).put("done", step.done)
                            }))
                        }
                }.toList()
            JSONObject().put("today", LocalDate.now().toString()).put("message", question.take(if (compact) 370 else 2_000))
                .put("activeSubjectId", activeSubjectId)
                .put("activeHomeworkId", activeHomeworkId).put("assignments", JSONArray(assignments))
                .put("subjects", JSONArray(subjects.map {
                    JSONObject().put("id", it.id).put("name", it.name.take(if (compact) 42 else 100))
                }))
                .toString()
        }

    suspend fun previewHomework(result: AiStructuredResult, activeHomeworkId: Long? = null): SmartHomeworkPreview? {
        if (result.proposals.isNotEmpty()) return null
        val proposal = result.blocks.singleOrNull()?.content as? AiBlockContent.HomeworkAction ?: return null
        return previewHomework(proposal, activeHomeworkId)
    }

    suspend fun previewHomework(
        proposal: AiBlockContent.HomeworkAction,
        activeHomeworkId: Long? = null,
    ): SmartHomeworkPreview? = database.withTransaction {
        SmartTodayActionRules.homework(proposal, activeHomeworkId, homeworkDao.allSubjects(), homeworkDao.allHomework())
    }

    suspend fun applyHomework(preview: SmartHomeworkPreview): SmartHomeworkReceipt? = database.withTransaction {
        val latest = SmartTodayActionRules.homework(
            preview.proposal, preview.activeHomeworkId, homeworkDao.allSubjects(), homeworkDao.allHomework(),
        )
        if (latest != preview) return@withTransaction null
        val result = homeworkDao.upsertHomework(preview.after)
        val id = preview.before?.id ?: result
        check(id > 0)
        val saved = preview.after.copy(id = id)
        check(homeworkDao.homeworkForContext(id) == saved)
        SmartHomeworkReceipt(preview.action, preview.before, saved, preview.exercises)
    }

    suspend fun undoHomework(receipt: SmartHomeworkReceipt): Boolean = database.withTransaction {
        val current = homeworkDao.homeworkForContext(receipt.after.id) ?: return@withTransaction false
        if (current != receipt.after) return@withTransaction false
        if (receipt.before == null) homeworkDao.deleteHomework(current)
        else homeworkDao.upsertHomework(receipt.before)
        check(homeworkDao.homeworkForContext(receipt.after.id) == receipt.before)
        true
    }

    suspend fun flashcardsInput(
        exchanges: List<ChatTurn>, language: String, compact: Boolean = false, request: String = "",
    ): String {
        val available = cardsDao.allDecks().take(if (compact) 4 else 20)
        val recent = exchanges.filter { it.quiz == null && it.answer.isNotBlank() }.takeLast(if (compact) 2 else 6)
        val mistakes = exchanges.mapNotNull(ChatTurn::quiz).filter(ChatQuiz::completed).flatMap { quiz ->
            quiz.answers.mapIndexedNotNull { index, choice ->
                val question = quiz.questions[index]
                if (choice == question.correctIndex) null else JSONObject()
                    .put("question", question.question.take(if (compact) 85 else 190))
                    .put("correct", question.options.getOrNull(question.correctIndex)?.take(if (compact) 70 else 170))
            }
        }.takeLast(if (compact) 2 else 6)
        return JSONObject().put("language", language.take(16))
            .put("request", request.trim().take(if (compact) 400 else 4_000).takeIf(String::isNotBlank))
            .put("learnedExchanges", JSONArray(recent.map { turn ->
                JSONObject().put("student", turn.question.take(if (compact) 140 else 500))
                    .put("tutor", turn.answer.take(if (compact) 230 else 750))
                    .put("subject", turn.context.subject).put("topic", turn.context.topic.take(if (compact) 70 else 160))
            })).put("verifiedMistakes", JSONArray(mistakes))
            .put("decks", JSONArray(available.map { JSONObject().put("id", it.id).put("name", it.name.take(60)) }))
            .toString()
    }

    fun cardDrafts(result: AiStructuredResult): List<StudyPackCardDraft> =
        result.blocks.mapNotNull { (it.content as? AiBlockContent.Card)?.let { card -> StudyPackCardDraft(card.front, card.back) } }

    fun suggestedDeckId(result: AiStructuredResult): Long? =
        result.blocks.mapNotNull { (it.content as? AiBlockContent.DeckSuggestion)?.deckId }.singleOrNull()

    suspend fun previewCards(drafts: List<StudyPackCardDraft>, deckId: Long?, newDeck: String): SmartCardPreview =
        database.withTransaction {
            SmartTodayActionRules.cards(drafts, deckId, newDeck, cardsDao.allDecks(), cardsDao.allCards())
        }

    suspend fun saveCards(drafts: List<StudyPackCardDraft>, deckId: Long?, newDeck: String): SmartCardsReceipt? =
        database.withTransaction {
            val preview = SmartTodayActionRules.cards(drafts, deckId, newDeck, cardsDao.allDecks(), cardsDao.allCards())
            if (preview.invalidIndexes.isNotEmpty() || (preview.deck == null && preview.newDeck == null)) {
                return@withTransaction null
            }
            if (preview.drafts.isEmpty()) return@withTransaction SmartCardsReceipt(preview.deck?.id, emptyList())
            val target = preview.deck?.id ?: cardsDao.upsertDeck(LessCardsDeckEntity(name = checkNotNull(preview.newDeck)))
            check(target > 0)
            val today = LocalDate.now().toEpochDay()
            val inserted = preview.drafts.map {
                cardsDao.upsertCard(LessCardsCardEntity(deckId = target, front = it.front, back = it.back, dueEpochDay = today))
                    .also { id -> check(id > 0) }
            }
            SmartCardsReceipt(target, inserted)
        }
}

private fun HomeworkEntity.dateOrNull(): String? = if (hasDeadline) LocalDate.ofEpochDay(dueEpochDay).toString() else null

internal object SmartTodayActionRules {
    private const val exerciseIdPattern = """\d{1,6}[a-zа-яёăâîșț]?"""
    private const val listSeparator = """(?:[,;]|[-–—]|(?<![\p{L}\p{N}])(?:and|и|[șşs]i)(?![\p{L}\p{N}]))"""
    private const val listPattern = """$exerciseIdPattern(?:\s*$listSeparator\s*$exerciseIdPattern)*"""
    private val exerciseId = Regex("(?iu)$exerciseIdPattern")
    private val bareExerciseList = Regex("(?iu)$listPattern")
    private val exerciseList = Regex(
        """(?iu)(?:№|#|(?<![\p{L}\p{N}])(?:numbers?|exercises?|problems?|nos?\.?|номера?|номеров|упражнени[еяй]|задач[аи]|(?:nr\.?|num[aă]r(?:ul|ele)?)|exerci[țţt]i(?:ul|ile|i|u))\s*)\s*""" +
            "($listPattern)" + """(?![\p{L}\p{N}])""",
    )
    private val rangeSeparator = Regex("[-–—]")

    fun homework(
        proposal: AiBlockContent.HomeworkAction,
        activeHomeworkId: Long?,
        subjects: List<SubjectEntity>,
        assignments: List<HomeworkEntity>,
    ): SmartHomeworkPreview? {
        val subject = subjects.singleOrNull { it.id == proposal.subjectId } ?: return null
        val text = proposal.text.trim()
        if (text.length > 20_000 || text.any { it.isISOControl() && it !in "\n\r\t" }) return null
        val date = proposal.dueDate?.let {
            runCatching { LocalDate.parse(it).toEpochDay() }.getOrNull()
                ?.takeIf { day -> day in MIN_HOMEWORK_DUE_DAY..MAX_HOMEWORK_DUE_DAY } ?: return null
        }
        if (proposal.exercises.size > HomeworkSteps.limit) return null
        val exercises = proposal.exercises.map { exerciseKeys(it).singleOrNull() ?: return null }.distinct()
        val sameSubject = assignments.filter { it.subjectId == subject.id && it.kind == "HOMEWORK" }
        val item = proposal.targetId?.let { id -> sameSubject.singleOrNull { it.id == id } }
        if (proposal.action == AiHomeworkIntent.ADD) {
            if (proposal.targetId != null || (text.isBlank() && exercises.isEmpty())) return null
            val title = appendContent("", text, exercises).takeIf { it.length in 1..20_000 } ?: return null
            val keys = exerciseKeys(title) + exercises
            val due = date ?: NO_HOMEWORK_DEADLINE
            if (sameSubject.any { duplicate(it, due, title, keys) }) return null
            val steps = keys.takeIf { it.size <= HomeworkSteps.limit }.orEmpty().map { HomeworkStep(exerciseLabel(it)) }
            val created = HomeworkEntity(
                subjectId = subject.id, text = title, dueEpochDay = due,
                stepsJson = HomeworkSteps.encode(steps),
            )
            return SmartHomeworkPreview(proposal.action, subject, null, created, exercises, false, proposal, activeHomeworkId)
        }
        if (item == null) return null
        if (proposal.action in setOf(AiHomeworkIntent.PARTIAL, AiHomeworkIntent.COMPLETE) &&
            date != null && date != item.dueEpochDay) return null
        val steps = runCatching { HomeworkSteps.decode(item.stepsJson) }.getOrNull() ?: return null
        val currentKeys = exerciseKeys(item.text) + steps.flatMap { exerciseKeys(it.text) }
        val ambiguous = sameSubject.any { other ->
            if (other.id == item.id || other.completed) return@any false
            val sameDescription = other.dueEpochDay == item.dueEpochDay &&
                StudyPackRules.cardKey(other.text) == StudyPackRules.cardKey(item.text)
            val couldMatchNumbers = proposal.action == AiHomeworkIntent.PARTIAL && exercises.isNotEmpty() &&
                (date == null || other.dueEpochDay == date) && assignmentExercises(other).containsAll(exercises)
            sameDescription || couldMatchNumbers
        }
        if (ambiguous && activeHomeworkId != item.id) return null
        val after = when (proposal.action) {
            AiHomeworkIntent.UPDATE -> {
                val fresh = exercises.filterNot(currentKeys::contains)
                val textKey = StudyPackRules.cardKey(text)
                val onlyKnownNumbers = isExerciseList(text) && exerciseKeys(text).all(currentKeys::contains)
                val note = text.takeUnless {
                    textKey == StudyPackRules.cardKey(item.text) || onlyKnownNumbers ||
                        item.text.lineSequence().any { line -> StudyPackRules.cardKey(line) == textKey }
                }.orEmpty()
                val title = appendContent(item.text, note, fresh).takeIf { it.length in 1..20_000 } ?: return null
                val due = date ?: item.dueEpochDay
                val added = (exerciseKeys(note) + fresh).filterNot(currentKeys::contains)
                if (sameSubject.any { other ->
                        other.id != item.id && duplicate(other, due, title, added.toSet())
                    }) return null
                val reopened = item.completed && title != item.text
                val revised = if (added.isEmpty() && !reopened) steps else {
                    val kept = if (reopened) steps.map { it.copy(done = true) } else steps
                    materialize(kept, currentKeys, defaultDone = reopened) + added.map { HomeworkStep(exerciseLabel(it)) }
                }
                if (revised.size > HomeworkSteps.limit) return null
                item.copy(text = title, dueEpochDay = due, completed = item.completed && !reopened,
                    stepsJson = if (revised == steps) item.stepsJson else HomeworkSteps.encode(revised))
            }
            AiHomeworkIntent.PARTIAL -> {
                if (item.completed || exercises.isEmpty() || !currentKeys.containsAll(exercises)) return null
                val rows = materialize(steps, currentKeys).takeIf { it.size <= HomeworkSteps.limit }
                    ?: materialize(steps, exercises.toSet())
                if (rows.size > HomeworkSteps.limit || exercises.any { key ->
                        rows.count { exerciseKeys(it.text).singleOrNull() == key } != 1
                    }) return null
                val markedNumbers = rows.map { row ->
                    val key = exerciseKeys(row.text).singleOrNull()
                    if (key != null && key in exercises) row.copy(done = true) else row
                }
                val doneNumbers = markedNumbers.filter(HomeworkStep::done)
                    .mapNotNull { exerciseKeys(it.text).singleOrNull() }.toSet()
                val marked = markedNumbers.map { row ->
                    val listed = exerciseKeys(row.text)
                    if (listed.size > 1 && isExerciseList(row.text) && doneNumbers.containsAll(listed)) {
                        row.copy(done = true)
                    } else row
                }
                if (marked == rows) return null
                item.copy(stepsJson = HomeworkSteps.encode(marked))
            }
            AiHomeworkIntent.COMPLETE -> {
                if (item.completed) return null
                item.copy(completed = true, stepsJson = HomeworkSteps.encode(steps.map { it.copy(done = true) }))
            }
            AiHomeworkIntent.ADD -> return null
        }
        if (after == item) return null
        val resultingSteps = HomeworkSteps.decode(after.stepsJson)
        val allStepsDone = proposal.action == AiHomeworkIntent.PARTIAL &&
            resultingSteps.isNotEmpty() && resultingSteps.all(HomeworkStep::done) &&
            assignmentExercises(after).all { key -> resultingSteps.any { key in exerciseKeys(it.text) } }
        return SmartHomeworkPreview(proposal.action, subject, item, after, exercises, allStepsDone, proposal, activeHomeworkId)
    }

    fun cards(
        drafts: List<StudyPackCardDraft>,
        deckId: Long?,
        newDeck: String,
        decks: List<LessCardsDeckEntity>,
        cards: List<LessCardsCardEntity>,
    ): SmartCardPreview {
        val named = newDeck.trim().takeIf { deckId == null && it.length in 1..200 && it.none(Char::isISOControl) }
        val matches = named?.let { name -> decks.filter { StudyPackRules.cardKey(it.name) == StudyPackRules.cardKey(name) } }.orEmpty()
        val deck = if (deckId == null) matches.singleOrNull() else decks.singleOrNull { it.id == deckId }
        val deckName = named?.takeIf { matches.isEmpty() }
        val seen = cards.asSequence().filter { it.deckId == deck?.id }
            .mapTo(mutableSetOf()) { StudyPackRules.cardKey(it.front) }
        val invalid = mutableSetOf<Int>()
        val duplicates = mutableSetOf<Int>()
        val unique = drafts.mapIndexedNotNull { index, raw ->
            val draft = StudyPackCardDraft(raw.front.trim(), raw.back.trim())
            when {
                index >= StudyPackCodec.MAX_BLOCKS || draft.front.length !in 1..4_000 ||
                    draft.back.length !in 1..4_000 || StudyPackRules.cardKey(draft.front).isBlank() -> {
                    invalid += index
                    null
                }
                !seen.add(StudyPackRules.cardKey(draft.front)) -> {
                    duplicates += index
                    null
                }
                else -> draft
            }
        }
        return SmartCardPreview(deck, deckName, unique, duplicates, invalid)
    }

    private fun appendContent(current: String, newText: String, exercises: Collection<String>): String {
        val known = exerciseKeys(current) + exerciseKeys(newText)
        val lines = listOf(current, newText) + exercises.filterNot(known::contains).map(::exerciseLabel)
        return lines.filter(String::isNotBlank).joinToString("\n")
    }

    private fun duplicate(item: HomeworkEntity, due: Long, text: String, keys: Set<String>): Boolean {
        if (item.dueEpochDay != due && (item.completed || item.hasDeadline && due != NO_HOMEWORK_DEADLINE)) return false
        return (text.isNotBlank() && StudyPackRules.cardKey(item.text) == StudyPackRules.cardKey(text)) ||
            keys.any { it in exerciseKeys(item.text) + storedExerciseKeys(item) }
    }

    private fun storedExerciseKeys(item: HomeworkEntity): Set<String> = runCatching {
        HomeworkSteps.decode(item.stepsJson).flatMapTo(mutableSetOf()) { exerciseKeys(it.text) }
    }.getOrDefault(emptySet())

    fun assignmentExercises(item: HomeworkEntity): Set<String> = exerciseKeys(item.text) + storedExerciseKeys(item)

    private fun materialize(steps: List<HomeworkStep>, keys: Set<String>, defaultDone: Boolean = false): List<HomeworkStep> {
        val represented = steps.mapNotNull { exerciseKeys(it.text).singleOrNull() }.toSet()
        val alreadyDone = steps.filter(HomeworkStep::done).flatMapTo(mutableSetOf()) { exerciseKeys(it.text) }
        return steps + keys.filterNot(represented::contains).map { HomeworkStep(exerciseLabel(it), defaultDone || it in alreadyDone) }
    }

    private fun exerciseLabel(value: String) = "№ $value"

    private fun isExerciseList(text: String): Boolean =
        bareExerciseList.matches(text.trim()) || exerciseList.matches(text.trim())

    private fun exerciseKeys(text: String): Set<String> = buildSet {
        fun addList(list: String) {
            var previous: MatchResult? = null
            for (match in exerciseId.findAll(list)) {
                val last = previous
                val from = last?.value?.toIntOrNull()
                val to = match.value.toIntOrNull()
                val between = if (last == null) "" else list.substring(last.range.last + 1, match.range.first).trim()
                if (from != null && to != null && rangeSeparator.matches(between) && to - from in 2..100) {
                    for (number in from + 1 until to) add(number.toString())
                }
                val digits = match.value.takeWhile(Char::isDigit)
                val suffix = match.value.drop(digits.length).lowercase(Locale.ROOT)
                add(digits.toInt().toString() + suffix)
                previous = match
            }
        }
        val trimmed = text.trim()
        if (bareExerciseList.matches(trimmed)) addList(trimmed)
        else exerciseList.findAll(trimmed).forEach { addList(it.groupValues[1]) }
    }
}
