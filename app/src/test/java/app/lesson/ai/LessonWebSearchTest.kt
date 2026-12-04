package app.lesson.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class LessonWebSearchTest {
    @Test fun sourcesAreBoundedDeduplicatedAndHttpsOnly() {
        val response = JSONObject("""
            {"results":[
                {"title":"Unsafe","content":"Skip me","url":"javascript:alert(1)"},
                {"title":"Physics","content":"Measured values","url":"https://example.org/physics"},
                {"title":"Duplicate","content":"Skip duplicate","url":"https://example.org/physics"},
                {"title":"Lab","content":"Repeat an observation","url":"https://example.org/lab"},
                {"title":"Excess","content":"Skip extra","url":"https://example.org/extra"}
            ]}
        """.trimIndent())
        val sources = LessonWebSearch.parseTavily(response)
        assertEquals(listOf("Physics", "Lab"), sources.map { it.title })
        assertTrue(NotesRetriever.renderContext(sources).contains("\"url\":\"https://example.org/lab\""))
    }
}
