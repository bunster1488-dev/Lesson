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

    @Test fun measuresRhombusAndTrapezoidWithEditableParameters() {
        val rhombus = scene("RHOMBUS", """{"a":5,"θ":30}""").plane(2)
        assertEquals(12.5, rhombus.area!!, 1e-9)
        assertEquals(20.0, rhombus.perimeter!!, 1e-9)
        assertEquals(2, rhombus.diagonals.size)
        val trapezoid = scene("TRAPEZOID", """{"a":8,"b":2,"h":4,"x":3}""")
        assertEquals(20.0, trapezoid.plane(2).area!!, 1e-9)
        assertEquals(20.0, trapezoid.plane(2).perimeter!!, 1e-9)
        assertEquals(25.0, trapezoid.update("h", 5.0).plane(2).area!!, 1e-9)
        assertTrue(AiPromptRegistry.visualLocalSystem("Draw a trapezoid.").contains("single JSON object for TRAPEZOID"))
        assertTrue(isVisualQuestion("Нарисуй ромб"))
        assertTrue(isVisualQuestion("Desenează un trapez"))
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

    @Test fun routesSquareAndRectangleRequestsToTheirOwnVisualPrompts() {
        val requests = mapOf(
            "Нарисуй квадрат со стороной 5 см" to VisualKind.SQUARE,
            "Construct a square with a side of 5 cm" to VisualKind.SQUARE,
            "Desenează un pătrat cu latura de 5 cm" to VisualKind.SQUARE,
            "Покажи диагонали квадрата" to VisualKind.SQUARE,
            "Arată diagonalele pătratului" to VisualKind.SQUARE,
            "Квадрат со стороной 5 см" to VisualKind.SQUARE,
            "Построй прямоугольник с диагоналями" to VisualKind.RECTANGLE,
            "Прямоугольник с диагоналями" to VisualKind.RECTANGLE,
            "Draw a rectangle with its diagonals" to VisualKind.RECTANGLE,
            "Construiește un dreptunghi cu diagonalele" to VisualKind.RECTANGLE,
        )
        requests.forEach { (question, kind) ->
            assertTrue(question, isVisualQuestion(question))
            val localPrompt = AiPromptRegistry.visualLocalSystem(question)
            assertTrue(question, localPrompt.contains("single JSON object for $kind"))
            assertTrue(localPrompt.contains("diagonals:true"))
        }
        assertFalse(isVisualQuestion("Calculate the area of a rectangle."))
        assertFalse(isVisualQuestion("Вычисли площадь квадрата со стороной 5 см."))
        assertFalse(isVisualQuestion("Show a square root calculation."))
        assertFalse(isVisualQuestion("Покажи квадратный корень."))
    }

    @Test fun validatesRendersAndRestoresSquareAndRectangleMeasurements() {
        fun fromAnswer(description: String): VisualSpec {
            val answer = """{"blocks":[{"kind":"VISUAL","spec":$description}]}"""
            val blocks = AiResponseValidator.parse(answer, AiPromptRegistry[AiMode.VISUAL_GENERATION], emptyList()).blocks
            return (blocks.single().content as AiBlockContent.Visual).scene
        }
        val square = fromAnswer("""{"version":1,"kind":"SQUARE","parameters":{"a":5},"unit":"cm"}""")
        assertEquals("cm", square.unit)
        assertEquals(listOf("a"), square.controls.map { it.id })
        assertEquals(25.0, square.plane(1).area!!, 1e-9)
        assertEquals(20.0, square.plane(1).perimeter!!, 1e-9)
        assertEquals(36.0, square.update("a", 6.0).plane(1).area!!, 1e-9)
        assertEquals(6.0, square.update("a", 6.0).plane(1).outline[2].y, 1e-9)
        assertTrue(square.plane(0).diagonals.isEmpty())

        val rectangle = fromAnswer("""{"version":1,"kind":"RECTANGLE","parameters":{"a":3,"b":4},"diagonals":true}""")
        assertTrue(rectangle.diagonals)
        val plane = rectangle.plane(1)
        assertEquals(12.0, plane.area!!, 1e-9)
        assertEquals(14.0, plane.perimeter!!, 1e-9)
        assertEquals(5.0, plane.length!!, 1e-9)
        assertEquals(listOf(listOf(plane.outline[0], plane.outline[2]), listOf(plane.outline[1], plane.outline[3])),
            plane.diagonals.map { it.points })
        val turn = JSONObject().put("id", "one").put("question", "Draw a rectangle with its diagonals")
            .put("answer", "Interactive visualization").put("visual", rectangle.json())
        val chat = JSONObject().put("id", "chat").put("turns", JSONArray().put(turn))
        assertEquals(rectangle, LessonChatStore.decode(JSONArray().put(chat)).single().turns.single().visual)
        assertFalse(VisualSpec.parse(JSONObject(rectangle.reference(showDiagonals = false))).diagonals)

        assertTrue(runCatching { VisualSpec.parse(square.json().put("unit", "inches")) }.isFailure)
        assertTrue(runCatching { VisualSpec.parse(rectangle.json().put("diagonals", "true")) }.isFailure)
        assertTrue(runCatching { VisualSpec.parse(scene("CUBE").json().put("diagonals", true)) }.isFailure)
        assertTrue(runCatching { scene("SQUARE", """{"a":5,"b":4}""") }.isFailure)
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
