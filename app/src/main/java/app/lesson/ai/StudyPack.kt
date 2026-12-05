package app.lesson.ai

import java.text.Normalizer
import java.util.Locale

internal data class StudyPackSeed(
    val subject: String = "", val subjectId: Long? = null, val topic: String = "", val deadline: String = "",
    val sources: List<AiSourceRef> = emptyList(), val bookId: Long? = null,
) : java.io.Serializable

internal enum class StudyPackMode { PRACTICE, EXAM, WEAK }
internal enum class StudyPackVerdict { CORRECT, INCORRECT, PARTIAL, UNCERTAIN, PENDING }

internal data class StudyPackAttempt(
    val questionIndex: Int, val answer: List<String>, val verdict: StudyPackVerdict, val feedback: String = "",
)

internal data class StudyPackRun(
    val mode: StudyPackMode, val indices: List<Int>, val position: Int = 0, val attemptStart: Int = 0,
) {
    val finished get() = position >= indices.size
}

internal data class StudyPackCardDraft(val front: String, val back: String)

internal data class StudyPack(
    val id: String, val title: String, val context: AiStudyContext, val deadline: String, val blocks: List<AiBlock>,
    val attempts: List<StudyPackAttempt> = emptyList(), val run: StudyPackRun? = null,
    val attachments: List<AiChatAttachment> = emptyList(),
) {
    val questions get() = blocks.indices.filter { StudyPackRules.isQuestion(blocks[it]) }
}

internal object StudyPackRules {
    private val whitespace = Regex("\\s+")
    fun cardKey(text: String) = Normalizer.normalize(text, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).trim().replace(whitespace, " ")

    fun isQuestion(block: AiBlock) = block.kind in setOf(AiBlockKind.QUIZ, AiBlockKind.OPEN, AiBlockKind.MATCH)

    private fun comparable(text: String) = cardKey(text).replace('−', '-')
    fun topic(pack: StudyPack, index: Int) = pack.blocks[index].topicId.ifBlank { pack.title }

    fun weakTopics(pack: StudyPack): Set<String> = pack.attempts
        .filter { it.verdict in setOf(StudyPackVerdict.CORRECT, StudyPackVerdict.INCORRECT, StudyPackVerdict.PARTIAL) }
        .groupBy { topic(pack, it.questionIndex) }
        .filterValues { it.last().verdict != StudyPackVerdict.CORRECT }
        .keys

    fun questionsFor(pack: StudyPack, mode: StudyPackMode): List<Int> = when (mode) {
        StudyPackMode.PRACTICE -> pack.questions
        StudyPackMode.EXAM -> pack.questions.shuffled()
        StudyPackMode.WEAK -> {
            val weak = weakTopics(pack)
            pack.questions.filter { topic(pack, it) in weak }
        }
    }

    fun grade(block: AiBlock, answer: List<String>): StudyPackVerdict {
        fun correct(value: Boolean) = if (value) StudyPackVerdict.CORRECT else StudyPackVerdict.INCORRECT
        require(answer.size in 1..6 && answer.all { it.isNotBlank() && it.length <= 2000 })
        return when (val exercise = block.content) {
            is AiBlockContent.Quiz -> {
                val index = answer.singleOrNull()?.toIntOrNull()
                require(index != null && index in exercise.options.indices)
                correct(index == exercise.correctIndex)
            }
            is AiBlockContent.Match -> {
                require(answer.size == exercise.pairs.size && answer.toSet() == exercise.pairs.map { it.second }.toSet())
                val count = exercise.pairs.indices.count { exercise.pairs[it].second == answer[it] }
                if (count in 1 until answer.size) StudyPackVerdict.PARTIAL else correct(count == answer.size)
            }
            is AiBlockContent.Open -> {
                val response = answer.singleOrNull() ?: error("Expected one written answer")
                if (exercise.acceptable.any { comparable(it) == comparable(response) })
                    StudyPackVerdict.CORRECT else StudyPackVerdict.PENDING
            }
            else -> error("Not an interactive exercise")
        }
    }

    fun explanation(block: AiBlock) = when (val exercise = block.content) {
        is AiBlockContent.Quiz -> exercise.explanation
        is AiBlockContent.Open -> exercise.explanation
        is AiBlockContent.Match -> exercise.explanation
        else -> ""
    }

    fun submit(pack: StudyPack, answer: List<String>): StudyPack {
        val run = pack.run ?: return pack
        val index = run.indices.getOrNull(run.position) ?: return pack
        val block = pack.blocks[index]
        val verdict = grade(block, answer)
        val attempt = StudyPackAttempt(index, answer, verdict, if (verdict == StudyPackVerdict.PENDING) "" else explanation(block))
        val attempts = (pack.attempts + attempt).takeLast(240)
        return pack.copy(attempts = attempts, run = run.copy(
            position = run.position + 1, attemptStart = run.attemptStart - (pack.attempts.size + 1 - attempts.size),
        ))
    }
}
