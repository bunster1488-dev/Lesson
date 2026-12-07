package app.lesson.ai

import app.lesson.visual.VisualKind
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class VisualAnswerReliabilityTest {
    @Test fun keepsPartialTextWhenProviderReportsAnOutputLimit() {
        val parts = mutableListOf<String>()
        val input = """
            : provider heartbeat

            data: {"choices":[
            data: {"delta":{"content":"**Square**"},"finish_reason":null}]}

            data: {"choices":[{"delta":{"content":" has four sides"},"finish_reason":"length"}]}

        """.trimIndent().reader().buffered()
        val failure = runCatching { RemoteAiStream.read(input, AtomicBoolean(), parts::add) }.exceptionOrNull() as RemoteAiResponseException
        assertEquals(RemoteAiFailure.LENGTH, failure.failure)
        assertEquals("**Square** has four sides", failure.partial)
        assertEquals(listOf("**Square**", "**Square** has four sides"), parts)
    }

    @Test fun unsupportedToolCallsDoNotMasqueradeAsCompletedAnswers() {
        val input = """data: {"choices":[{"delta":{"content":"Some text","tool_calls":[{"index":0}]},"finish_reason":"tool_calls"}]}"""
        val failure = runCatching { RemoteAiStream.read(input.reader().buffered(), AtomicBoolean()) {} }
            .exceptionOrNull() as RemoteAiResponseException
        assertEquals(RemoteAiFailure.TOOL_CALL, failure.failure)
        assertEquals("Some text", failure.partial)
    }

    @Test fun preservesVerifiedProseAndValidatesFreshSceneWithoutShowingInterruptedJson() {
        val spec = AiPromptRegistry[AiMode.VISUAL_GENERATION]
        val partial = """{"blocks":[{"kind":"PARAGRAPH","text":"An **interactive** cube."},{"kind":"VISUAL","spec":{"version":1,"kind":"""
        val prose = VisualResponseRecovery.explanation(partial, spec, emptyList())
        assertEquals("An **interactive** cube.", prose)
        assertEquals("", VisualResponseRecovery.explanation("""{"version":1,"kind":"CUBE"}""", spec, emptyList()))
        val repaired = AiResponseValidator.parse(
            VisualResponseRecovery.normalize("```json\n" +
                """{"blocks":[{"kind":"VISUAL","spec":{"version":1,"kind":"CUBE"}}]}""" + "\n```"), spec, emptyList(),
        )
        val blocks = VisualResponseRecovery.withExplanation(repaired, prose).blocks
        assertEquals(prose, (blocks[0].content as AiBlockContent.Text).text)
        assertSame(VisualKind.CUBE, (blocks[1].content as AiBlockContent.Visual).scene.kind)
    }

    @Test fun requestedScenesAndInteractiveExercisesRouteFromOrdinaryChatWording() {
        listOf("Нарисуй квадрат", "Построй треугольник", "Проведи диагонали", "Построй вращаемый куб",
            "Покажи сечение пирамиды", "Построй график функции").forEach { assertTrue(it, isVisualQuestion(it)) }
        assertTrue(quizRequestWords.containsMatchIn("Создай интерактивный тест"))
        assertTrue(flashcardRequestWords.containsMatchIn("Создай карточки английских слов"))
    }
}
