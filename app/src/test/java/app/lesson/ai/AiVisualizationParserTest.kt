package app.lesson.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class AiVisualizationParserTest {
    @Test fun rendersTableAsNumericChartData() {
        val chart = AiVisualizationParser.parse("""| Subject | Score |
            | --- | --- |
            | Math | 9 |
            | Biology | 7.5 |""")
        assertNotNull(chart)
        assertEquals(listOf(9.0, 7.5), chart!!.bars.map { it.value })
    }

    @Test fun rendersArrowChainAsFlowData() {
        val flow = AiVisualizationParser.parse("Photosynthesis: light -> chlorophyll -> glucose")
        assertEquals(listOf("Photosynthesis: light", "chlorophyll", "glucose"), flow?.flow)
    }
}
