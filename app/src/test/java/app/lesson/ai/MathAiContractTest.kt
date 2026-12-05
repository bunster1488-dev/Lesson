package app.lesson.ai

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class MathAiContractTest {
    private fun parse(raw: String, mode: AiMode) =
        AiResponseValidator.parse("""{"blocks":[$raw]}""", AiPromptRegistry[mode], emptyList())

    @Test fun acceptsUncertainOcrDraftAndRejectsHiddenAlternatives() {
        val raw = """{"kind":"RECOGNITION","expression":"x + [?] = 3","latex":"x+?=3","alternatives":["x+1=3","x+7=3"],"uncertain":true}"""
        val value = parse(raw, AiMode.MATH_RECOGNITION).blocks.single().content as AiBlockContent.Recognition
        assertTrue(value.uncertain)
        assertEquals(2, value.alternatives.size)
        assertTrue(runCatching { parse(raw.replace("true", "false"), AiMode.MATH_RECOGNITION) }.isFailure)
        assertTrue(runCatching { parse(raw.replace("true", "\"true\""), AiMode.MATH_RECOGNITION) }.isFailure)
        assertTrue(runCatching { parse("$raw,$raw", AiMode.MATH_RECOGNITION) }.isFailure)
    }

    @Test fun preventsAiFromReplacingComputationOrUsingUnrecognizedSteps() {
        val okay = """{"kind":"MATH_COMMENT","stepIndex":0,"rule":"MOVE_TERMS","text":"Subtract the same quantity from both sides."}"""
        val rules = listOf("MOVE_TERMS")
        assertNotNull(MathExplanationContract.comments(parse(okay, AiMode.MATH_EXPLANATION), rules))
        assertNull(MathExplanationContract.comments(parse(okay, AiMode.MATH_EXPLANATION), rules + "VERIFY"))
        assertNull(MathExplanationContract.comments(parse(okay, AiMode.MATH_EXPLANATION), listOf("POWER")))
        assertNull(MathExplanationContract.comments(parse(okay.replace("Index\":0", "Index\":9"), AiMode.MATH_EXPLANATION), rules))
        val replacement = """{"kind":"MATH_COMMENT","stepIndex":0,"rule":"MOVE_TERMS","text":"The new answer is x = 9."}"""
        assertNull(MathExplanationContract.comments(parse(replacement, AiMode.MATH_EXPLANATION), rules))
        assertNull(MathExplanationContract.comments(parse("$okay,$okay", AiMode.MATH_EXPLANATION), rules + "VERIFY"))
    }
}
