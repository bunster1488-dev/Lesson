package app.lesson.ai

import android.content.Context
import androidx.room.withTransaction
import app.lesson.data.HomeworkEntity
import app.lesson.data.LessonDatabase
import app.lesson.data.SubjectEntity
import app.lesson.data.hasDeadline
import app.lesson.lesscards.LessCardsCardEntity
import app.lesson.lesscards.LessCardsDeckEntity
import app.lesson.lesscards.LessCardsRating
import app.lesson.lesscards.LessCardsSchedule
import app.lesson.ui.Words
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn

internal class SmartTodayData(context: Context, private val database: LessonDatabase) {
    private val dao = database.dao()
    private val cardsDao = database.lessCardsDao()
    private val packStore = StudyPackStore(context)
    val subjects: Flow<List<SubjectEntity>> = dao.observeSubjects()

    fun candidates(
        subjectId: Long?,
        date: LocalDate,
        language: String = Locale.getDefault().language,
        limit: Int = MAX_CANDIDATES,
    ): Flow<List<SmartCandidate>> =
        combine(subjects, dao.observeHomework(), cardsDao.observeDecks(), cardsDao.observeCards(), packStore.packs) {
                subjects, assignments, decks, cards, packs ->
            val names = subjects.associate { it.id to it.name }
            val idsByName = subjects.groupBy { StudyPackRules.cardKey(it.name) }
            val assignmentSubjects = assignments.associate { it.id to it.subjectId }
            val today = date.toEpochDay()
            val through = today + 14
            val words = Words(language)
            val assignmentCandidates = assignments.asSequence()
                .filter { !it.completed && (subjectId == null || it.subjectId == subjectId) }
                .filter {
                    when (it.kind) {
                        "EXAM" -> it.hasDeadline && it.dueEpochDay in today..through
                        else -> !it.hasDeadline || it.dueEpochDay <= through
                    }
                }
                .sortedWith(compareBy<HomeworkEntity> { if (it.hasDeadline) it.dueEpochDay else Long.MAX_VALUE }
                    .thenByDescending { it.importance }.thenBy { it.id })
                .groupBy { it.kind }
                .values.flatMap { kind -> kind.take(limit).map { assignmentCandidate(it, names) } }
            val cardCandidates = cardCandidates(cards, decks, idsByName, subjectId, today, words, limit)
            val packCandidates = packs.asSequence()
                .filterNot { it.run?.let { run -> run.mode == StudyPackMode.EXAM && !run.finished } == true }
                .sortedWith(compareBy<StudyPack> { it.run == null || it.run.finished }
                    .thenBy { packDate(it) ?: LocalDate.MAX }
                    .thenBy { it.id })
                .flatMap { pack ->
                    val linkedSubjects = pack.context.sources.asSequence()
                        .filter { it.kind == AiSourceKind.ASSIGNMENT || it.kind == AiSourceKind.EXAM }
                        .mapNotNull { it.objectId.toLongOrNull()?.let(assignmentSubjects::get) }
                        .distinct().toList()
                    val linkedId = if (linkedSubjects.isEmpty()) {
                        idsByName[StudyPackRules.cardKey(pack.context.subject)]?.singleOrNull()?.id
                    } else linkedSubjects.singleOrNull()
                    if (subjectId == null || subjectId == linkedId) packCandidates(pack, linkedId, words).asSequence()
                    else emptySequence()
                }.toList()
            val groups = (assignmentCandidates + cardCandidates + packCandidates).groupBy { it.kind }
            (0 until limit).asSequence()
                .flatMap { index -> SmartKind.entries.asSequence().mapNotNull { groups[it]?.getOrNull(index) } }
                .take(limit)
                .map { it.copy(subjectName = names[it.subjectId]) }
                .toList()
        }.distinctUntilChanged().flowOn(Dispatchers.Default)

    suspend fun complete(
        candidate: SmartCandidate,
        answer: List<String>?,
        rating: LessCardsRating?,
        markHomework: Boolean = false,
    ): SmartOutcome = when (candidate.kind) {
        SmartKind.HOMEWORK, SmartKind.EXAM -> completeAssignment(candidate, markHomework)
        SmartKind.CARDS -> completeCard(candidate, rating)
        SmartKind.MISTAKES, SmartKind.PRACTICE, SmartKind.EXPLAIN -> completePack(candidate, answer)
        SmartKind.MANUAL, SmartKind.BREAK -> SmartOutcome.DONE
    }

    private suspend fun completeAssignment(candidate: SmartCandidate, markHomework: Boolean): SmartOutcome {
        val kind = candidate.kind
        val prefix = if (kind == SmartKind.HOMEWORK) "homework:" else "exam:"
        val id = candidate.id.takeIf { it.startsWith(prefix) }?.removePrefix(prefix)?.toLongOrNull()
            ?: return SmartOutcome.UNAVAILABLE
        return database.withTransaction {
            val item = dao.homeworkForContext(id)
            if (item == null || item.kind != kind.name || item.completed || item.hashCode() != candidate.revision) {
                return@withTransaction SmartOutcome.UNAVAILABLE
            }
            if (kind != SmartKind.HOMEWORK) return@withTransaction SmartOutcome.DONE
            if (!markHomework) return@withTransaction SmartOutcome.PENDING
            dao.setHomeworkCompleted(id, true)
            if (dao.homeworkForContext(id)?.completed == true) SmartOutcome.DONE else SmartOutcome.UNAVAILABLE
        }
    }

    private suspend fun completeCard(candidate: SmartCandidate, rating: LessCardsRating?): SmartOutcome {
        val shownCard = candidate.card ?: return SmartOutcome.UNAVAILABLE
        if (candidate.id != "card:${shownCard.id}") return SmartOutcome.UNAVAILABLE
        requireNotNull(rating)
        val date = LocalDate.now().toEpochDay()
        return database.withTransaction {
            val card = cardsDao.cardForContext(shownCard.id)
            if (card == null || card != shownCard || card.dueEpochDay > date ||
                (rating == LessCardsRating.AGAIN && card.lapseCount == Long.MAX_VALUE)
            ) return@withTransaction SmartOutcome.UNAVAILABLE
            val state = LessCardsSchedule.review(card, date, rating)
            val rows = cardsDao.recordReview(
                card.id, date, state.nextDay(date, rating), state.interval, state.stability,
                state.difficulty, state.lapseCount, card.reviewCount,
            )
            if (rows == 1) SmartOutcome.DONE else SmartOutcome.UNAVAILABLE
        }
    }

    private suspend fun completePack(candidate: SmartCandidate, answer: List<String>?): SmartOutcome {
        val parts = candidate.id.split(':')
        if (parts.size != 3 || parts[0] != "pack") return SmartOutcome.UNAVAILABLE
        val index = parts[2].toIntOrNull() ?: return SmartOutcome.UNAVAILABLE
        if (candidate.kind == SmartKind.EXPLAIN) {
            val pack = packStore.packs.first().firstOrNull { it.id == parts[1] }
            val block = pack?.blocks?.getOrNull(index)
            val activeExam = pack?.run?.let { it.mode == StudyPackMode.EXAM && !it.finished } == true
            return if (block != null && block == candidate.block && isExplanation(block) && !activeExam)
                SmartOutcome.DONE else SmartOutcome.UNAVAILABLE
        }
        var outcome = SmartOutcome.UNAVAILABLE
        packStore.update(parts[1]) { pack ->
            val run = pack.run?.takeUnless { it.finished }
            val block = pack.blocks.getOrNull(index)
            if (block == null || block != candidate.block || run?.mode == StudyPackMode.EXAM) return@update pack
            if (!StudyPackRules.isQuestion(block) ||
                (run != null && run.indices.getOrNull(run.position) != index) ||
                candidate.revision != packRevision(pack, index)
            ) return@update pack
            requireNotNull(answer)
            val response = if (block.content is AiBlockContent.Match) answer else answer.map(String::trim)
            if (block.content is AiBlockContent.Open) require(response.size == 1)
            // A one-question run uses the same validation and grading as the Study Pack screen.
            val updated = if (run != null) StudyPackRules.submit(pack, response)
            else {
                val assessment = pack.copy(run = StudyPackRun(StudyPackMode.PRACTICE, listOf(index),
                    attemptStart = pack.attempts.size))
                val graded = StudyPackRules.submit(assessment, response)
                val dropped = pack.attempts.size + 1 - graded.attempts.size
                graded.copy(run = pack.run?.let { previous ->
                    (previous.attemptStart - dropped).takeIf { it >= 0 }?.let { previous.copy(attemptStart = it) }
                })
            }
            outcome = when (updated.attempts.last().verdict) {
                StudyPackVerdict.CORRECT -> SmartOutcome.CORRECT
                StudyPackVerdict.INCORRECT -> SmartOutcome.INCORRECT
                StudyPackVerdict.PARTIAL -> SmartOutcome.PARTIAL
                StudyPackVerdict.PENDING, StudyPackVerdict.UNCERTAIN -> SmartOutcome.PENDING
            }
            updated
        }
        return outcome
    }

    private fun assignmentCandidate(item: HomeworkEntity, subjects: Map<Long, String>): SmartCandidate {
        val kind = if (item.kind == "EXAM") SmartKind.EXAM else SmartKind.HOMEWORK
        return SmartCandidate(
            id = "${item.kind.lowercase(Locale.ROOT)}:${item.id}",
            kind = kind,
            title = bounded(item.text, 180),
            detail = detail(subjects[item.subjectId], item.dueEpochDay.takeIf { item.hasDeadline }
                ?.let { LocalDate.ofEpochDay(it).toString() }),
            subjectId = item.subjectId,
            minMinutes = if (kind == SmartKind.EXAM) 3 else 5,
            revision = item.hashCode(),
            instructions = item.text,
            dueEpochDay = item.dueEpochDay.takeIf { item.hasDeadline },
            importance = item.importance,
        )
    }

    private fun cardCandidates(
        cards: List<LessCardsCardEntity>,
        decks: List<LessCardsDeckEntity>,
        idsByName: Map<String, List<SubjectEntity>>,
        subjectId: Long?,
        today: Long,
        words: Words,
        limit: Int,
    ): List<SmartCandidate> {
        val deckById = decks.associateBy { it.id }
        val deckSubjects = decks.associate { it.id to idsByName[StudyPackRules.cardKey(it.name)]?.singleOrNull()?.id }
        val due = cards.filter { it.deckId in deckById && it.dueEpochDay <= today && it.reviewCount < Long.MAX_VALUE }
        val dueCounts = due.groupingBy { it.deckId }.eachCount()
        return due.asSequence()
            .filter { subjectId == null || deckSubjects[it.deckId] == subjectId }
            .sortedWith(compareBy<LessCardsCardEntity> { it.dueEpochDay }.thenBy { it.id })
            .take(limit)
            .map { card ->
                val count = dueCounts.getValue(card.deckId)
                SmartCandidate(
                    id = "card:${card.id}", kind = SmartKind.CARDS, title = bounded(card.front, 180),
                    detail = detail(deckById.getValue(card.deckId).name,
                        words.t("$count due", "К повторению: $count", "De repetat: $count")),
                    subjectId = deckSubjects[card.deckId], card = card,
                )
            }.toList()
    }

    private fun packCandidates(pack: StudyPack, subjectId: Long?, words: Words): List<SmartCandidate> {
        val active = pack.run?.takeUnless { it.finished }
        val history = pack.attempts.filter { it.verdict in assessedVerdicts }
        val attempts = pack.attempts.groupBy { it.questionIndex }
        val weak = StudyPackRules.weakTopics(pack)
        val score = if (history.isEmpty()) null else {
            val correct = history.count { it.verdict == StudyPackVerdict.CORRECT }
            words.t("Correct: $correct/${history.size}", "Верно: $correct/${history.size}",
                "Corecte: $correct/${history.size}")
        }
        val date = packDate(pack)?.toString()
        val indices = if (active == null) pack.questions else listOfNotNull(active.indices.getOrNull(active.position))
        return buildList {
            for (index in indices) {
                val attemptsForQuestion = attempts[index].orEmpty()
                val latest = attemptsForQuestion.lastOrNull()
                val topic = StudyPackRules.topic(pack, index)
                val kind = when {
                    latest != null && latest.verdict in retryVerdicts && topic in weak -> SmartKind.MISTAKES
                    active != null || latest == null -> SmartKind.PRACTICE
                    else -> continue
                }
                add(SmartCandidate(
                    id = "pack:${pack.id}:$index", kind = kind, title = bounded(pack.title, 180),
                    detail = detail(pack.context.subject, topic.takeUnless { it == pack.title }, date, score),
                    minMinutes = 2, subjectId = subjectId, block = pack.blocks[index],
                    revision = packRevision(pack, index),
                ))
            }
            val explanation = pack.blocks.indexOfFirst { it.content is AiBlockContent.Text && isExplanation(it) }
            val visual = pack.blocks.indexOfFirst { it.content is AiBlockContent.Visual }
            for (index in listOf(explanation, visual).filter { it >= 0 }) add(SmartCandidate(
                id = "pack:${pack.id}:$index", kind = SmartKind.EXPLAIN, title = bounded(pack.title, 180),
                detail = detail(pack.context.subject, date), minMinutes = 2, subjectId = subjectId,
                block = pack.blocks[index],
            ))
        }
    }

    private fun packRevision(pack: StudyPack, index: Int): Int =
        31 * pack.attempts.filter { it.questionIndex == index }.hashCode() +
            (pack.run?.takeUnless { it.finished }?.hashCode() ?: 0)

    private fun packDate(pack: StudyPack): LocalDate? =
        if (pack.deadline.isBlank()) null else runCatching { LocalDate.parse(pack.deadline) }.getOrNull()

    private fun isExplanation(block: AiBlock): Boolean = block.content is AiBlockContent.Visual || block.content is AiBlockContent.Text &&
        block.kind in setOf(AiBlockKind.PARAGRAPH, AiBlockKind.DEFINITION, AiBlockKind.FORMULA)

    private fun detail(vararg parts: String?): String =
        parts.mapNotNull { it?.takeIf(String::isNotBlank) }.distinct()
            .joinToString(" · ") { bounded(it, 100) }

    private fun bounded(value: String, limit: Int): String {
        val clean = value.trim()
        if (clean.length <= limit) return clean
        val end = if (clean[limit - 1].isHighSurrogate()) limit - 1 else limit
        return clean.take(end)
    }

    companion object {
        const val MAX_CANDIDATES = 12
        private val retryVerdicts = setOf(StudyPackVerdict.INCORRECT, StudyPackVerdict.PARTIAL)
        private val assessedVerdicts = retryVerdicts + StudyPackVerdict.CORRECT
    }
}
