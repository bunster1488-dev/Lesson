package app.lesson.visual

import app.lesson.ai.AiBlockContent
import app.lesson.ai.AiMode
import app.lesson.ai.AiPromptRegistry
import app.lesson.ai.AiResponseValidator
import app.lesson.ai.LessonChatStore
import app.lesson.ai.isVisualQuestion
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VisualEngineTest {
    private fun scene(kind: String, parameters: String = "{}") =
        VisualSpec.parse(JSONObject().put("version", 1).put("kind", kind).put("parameters", JSONObject(parameters)))

    @Test fun validatesEverySceneAndUsesTheExistingGraphEngine() {
        for (kind in VisualKind.entries.filterNot { it == VisualKind.GRAPH }) {
            val scene = scene(kind.name)
            if (kind.solid) assertTrue(scene.mesh(.5).volume > 0) else assertTrue(scene.plane(2).paths.isNotEmpty() || kind == VisualKind.POINT)
            assertEquals(scene, VisualSpec.parse(scene.json()))
        }
        val graph = requireNotNull(VisualSpec.localGraph("y=a*x^2+b*x+c")).update("a", 2.0).update("c", -3.0)
        assertEquals(5.0, graph.graph()!!.evaluate(2.0)!!, 1e-9)
        assertNull(VisualSpec.localGraph("y=x^5"))
        assertNull(VisualSpec.localGraph("y=1/x"))
        assertNull(VisualSpec.localGraph("x=2"))
    }

    @Test fun computesGeometryAndHorizontalSectionsLocally() {
        val cube = scene("CUBE").update("a", 6.0).mesh(.25)
        assertEquals(216.0, cube.volume, 1e-9)
        assertEquals(216.0, cube.surfaceArea, 1e-9)
        assertEquals(4, cube.section.size)
        assertTrue(cube.section.all { it.z == -1.5 })
        val section = requireNotNull(scene("CUBE", """{"a":6}""").withSection())
        assertTrue(section.section)
        assertEquals(6.0, section.value("a"), 1e-9)
        assertNull(scene("CIRCLE").withSection())
        val pyramid = scene("PYRAMID", """{"r":2,"n":4,"h":3}""").mesh(.5)
        assertEquals(8.0, pyramid.volume, 1e-9)
        assertEquals(1.0, pyramid.section.maxOf { it.x }, 1e-9)
        assertEquals(9 * PI, scene("CIRCLE").plane(2).area!!, 1e-9)
        assertEquals(5.0, scene("PYTHAGORAS").plane(2).length!!, 1e-9)
        assertEquals("25", triangleLegSquares(3.0, 4.0))
    }

    @Test fun rejectsUnsupportedAndUnsafeSceneDescriptions() {
        val valid = scene("CUBE").json()
        for (bad in listOf(
            JSONObject(valid.toString()).put("version", 2),
            JSONObject(valid.toString()).put("title", "<script>alert(1)</script>"),
            JSONObject(valid.toString()).put("code", "eval()"),
            JSONObject(valid.toString()).put("parameters", JSONObject("""{"a":"8"}""")),
            JSONObject(valid.toString()).put("parameters", JSONObject("""{"a":999}""")),
        )) assertTrue(runCatching { VisualSpec.parse(bad) }.isFailure)
        assertFalse(isVisualQuestion("Translate this sentence"))
        assertTrue(AiPromptRegistry.visualLocalSystem("Draw a pyramid.").contains("single JSON object for PYRAMID"))
        assertTrue(AiPromptRegistry.visualLocalSystem("Plot y=x^2.").contains("single JSON object for GRAPH"))
        assertFalse(AiPromptRegistry.visualLocalSystem("Draw a cube and a pyramid.").contains("single JSON object for"))
        listOf("Построй куб", "Покажи его сечение", "Plot a parabola", "Построй окружность",
            "Объясни теорему Пифагора визуально", "Explain the Pythagorean theorem visually",
            "Explică vizual teorema lui Pitagora", "Show a section of it").forEach { assertTrue(it, isVisualQuestion(it)) }
    }

    @Test fun selectsOnlyKnownControlsAndPersistsCaptions() {
        val raw = scene("CUBE").json().put("controls", JSONArray().put("a").put("section"))
            .put("steps", JSONArray().put("Начнём с основания"))
        val spec = VisualSpec.parse(raw)
        assertEquals(listOf("a"), spec.controls.map { it.id })
        assertTrue(spec.shows("section"))
        assertFalse(spec.shows("hidden"))
        assertEquals(listOf("Начнём с основания"), spec.stageLabels)
        assertEquals(spec, VisualSpec.parse(spec.json()))
        assertTrue(runCatching { VisualSpec.parse(raw.put("controls", JSONArray().put("execute"))) }.isFailure)
    }

    @Test fun persistsSceneAndCameraThroughTypedChatAndLibraryPayloads() {
        val data = """{"blocks":[{"kind":"PARAGRAPH","text":"Rotate the cube."},{"kind":"VISUAL","spec":{"version":1,"kind":"CUBE","parameters":{"a":6}}}]}"""
        val blocks = AiResponseValidator.parse(data, AiPromptRegistry[AiMode.VISUAL_GENERATION], emptyList()).blocks
        val cube = (blocks[1].content as AiBlockContent.Visual).scene
        val turn = JSONObject().put("id", "one").put("question", "Draw cube").put("answer", "Cube").put("visual", cube.json())
        val chat = JSONObject().put("id", "chat").put("turns", JSONArray().put(turn))
        assertEquals(cube, LessonChatStore.decode(JSONArray().put(chat)).single().turns.single().visual)
        val camera = VisualPosition(yaw = 1.1f, zoom = 1.5f, level = .4f, stage = 2, section = true)
        assertEquals(camera, VisualPosition.read(JSONObject(camera.json().toString())))
    }
}
