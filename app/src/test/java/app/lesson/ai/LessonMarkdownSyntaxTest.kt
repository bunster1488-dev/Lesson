package app.lesson.ai

import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.Heading
import org.commonmark.node.Image
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.ThematicBreak
import org.junit.Assert.*
import org.junit.Test

class LessonMarkdownSyntaxTest {
    @Test fun parsesCommonMarkAndGfmAcrossBlocks() {
        val source = """
            ## Lesson

            **Bold**, *italic*, ~~old~~ and `raw ** text`.

            > A quote

            3. Parent
               - Nested

            ---

            | Name | Result |
            | --- | ---: |
            | A | 2 |

            [Link](https://example.com)
            ![The Moon](https://example.com/moon.png)

            ```kotlin
            val literal = "**"
            ```
        """.trimIndent()
        val nodes = descendants(LessonMarkdownSyntax.parse(source)).toList()
        assertTrue(nodes.any { it is Heading && it.level == 2 })
        assertTrue(nodes.any { it is StrongEmphasis })
        assertTrue(nodes.any { it is Emphasis })
        assertTrue(nodes.any { it is Strikethrough })
        assertTrue(nodes.any { it is Code && it.literal == "raw ** text" })
        assertTrue(nodes.any { it is BlockQuote })
        assertTrue(nodes.any { it is OrderedList && it.markerStartNumber == 3 })
        assertTrue(nodes.any { it is BulletList })
        assertTrue(nodes.any { it is ThematicBreak })
        assertTrue(nodes.any { it is TableBlock })
        assertTrue(nodes.any { it is Link })
        assertTrue(nodes.any { it is Image })
        assertTrue(nodes.any { it is FencedCodeBlock && it.info == "kotlin" })
        val plain = LessonMarkdownSyntax.plainText(source)
        assertTrue(plain.contains("Bold, italic, old"))
        assertTrue(plain.contains("The Moon"))
        assertFalse(plain.contains("https://example.com/moon.png"))
    }

    @Test fun suppressesPendingMarkupUntilTheNextChunk() {
        assertEquals("Read ", LessonMarkdownSyntax.streamingPreview("Read **this"))
        assertEquals("Read ", LessonMarkdownSyntax.streamingPreview("Read **this\nand that"))
        assertEquals("Read **this**", LessonMarkdownSyntax.streamingPreview("Read **this**"))
        assertEquals("See ", LessonMarkdownSyntax.streamingPreview("See [this](https://ex"))
        assertEquals("See [this](https://example.com)", LessonMarkdownSyntax.streamingPreview("See [this](https://example.com)"))
        assertEquals("```kotlin\nval marks = \"**\"", LessonMarkdownSyntax.streamingPreview("```kotlin\nval marks = \"**\""))
    }

    @Test fun recognizesClassroomMathOutsideCodeAndRestrictsClickableUrls() {
        val nodes = descendants(LessonMarkdownSyntax.parse(
            "A: \$x^2\$ and \\(\\frac{1}{2}\\). `\\(literal\\)`." +
                "\n\n$$\nsqrt(x)\n$$",
        )).filterIsInstance<MarkdownMath>().toList()
        assertEquals(listOf("x^2", "\\frac{1}{2}", "sqrt(x)"), nodes.map { it.expression })
        assertTrue(nodes.last().display)
        assertEquals("(1)/(2)", markdownMathExpression(nodes[1].expression))
        assertEquals("https://example.com", LessonMarkdownSyntax.safeLink("https://example.com"))
        assertNull(LessonMarkdownSyntax.safeLink("javascript:alert(1)"))
        assertNull(LessonMarkdownSyntax.safeLink("https://example.org@example.net"))
    }

    private fun descendants(node: Node): Sequence<Node> = sequenceOf(node) + node.children.flatMap(::descendants)
}
