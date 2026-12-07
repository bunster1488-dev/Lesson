package app.lesson.ai

import app.lesson.data.BookEntity
import app.lesson.data.HomeworkEntity
import app.lesson.data.NO_HOMEWORK_DEADLINE
import org.junit.Assert.*
import org.junit.Test

class HomeworkTextbookTest {
    private fun task(id: Long, day: Long, subject: Long = 1, done: Boolean = false) =
        HomeworkEntity(id, subject, "§ $id", day, completed = done)

    @Test fun markerUsesNextUnfinishedHomeworkAndRefreshesWhenCompleted() {
        val candidates = listOf(task(1, 100), task(2, 103), task(3, 95), task(4, NO_HOMEWORK_DEADLINE),
            task(5, 99, done = true), task(6, 100, subject = 2))
        assertEquals(1L, currentTextbookHomework(candidates, 1, 100)?.id)
        val changed = candidates.map { if (it.id == 1L) it.copy(completed = true) else it }
        assertEquals(2L, currentTextbookHomework(changed, 1, 100)?.id)
        assertEquals(3L, currentTextbookHomework(changed.filterNot { it.id == 2L }, 1, 100)?.id)
        assertNull(currentTextbookHomework(candidates, 3, 100))
    }

    @Test fun sectionAnchorPassesContentsAndInlineMentions() {
        val text = "§ 3 Дыхание ....... 12\nВ § 3 рассматривается дыхание.\n§ 3 Дыхание\nТекст раздела."
        assertEquals("§ 3 Дыхание", NotesRetriever.sectionHeading("3", text)?.value)
        assertEquals("Дыхание", namedHomeworkTopic("Прочитать Дыхание"))
        assertNull(namedHomeworkTopic("стр. 32"))
    }

    @Test fun printedPageRequiresEvidenceAtThePageEdge() {
        assertEquals("54", requestedPrintedPage("Химия, стр. 54, упр. 2"))
        assertEquals("12", requestedPrintedPage("Rezolvă exercițiul 4, pagina 12."))
        assertNull(requestedPrintedPage("Упражнение № 54"))
        assertEquals(listOf("5"), homeworkPageTerms("№ 5"))
        assertTrue(hasPrintedPage("Раздел химии\n54", "54"))
        assertFalse(hasPrintedPage("Упражнение 54\nОтветы", "54"))
        assertFalse(hasPrintedPage("Введение\n54\nСодержание", "54"))
    }

    @Test fun aiPageChoiceMustNameOneCandidateAndProvideAQuote() {
        val book = BookEntity(id = 1, title = "Science", uri = "content://lesson/science", subjectId = 1)
        val page = HomeworkPage(book, AiSourceRef(AiSourceKind.TEXTBOOK, "1", book.title, AiPage(15)))
        val block = AiBlock(AiBlockKind.PARAGRAPH, AiBlockContent.Text("match"), page.source.id, "Exercise 12")
        val result = AiStructuredResult(listOf(block), emptyList())
        assertEquals(page.copy(quote = "Exercise 12"), selectHomeworkPage(result, listOf(page)))
        assertNull(selectHomeworkPage(result.copy(blocks = listOf(block.copy(quote = null))), listOf(page)))
        assertNull(selectHomeworkPage(result.copy(blocks = listOf(block.copy(sourceId = "textbook:2:15"))), listOf(page)))
        assertNull(selectHomeworkPage(result.copy(blocks = listOf(block, block)), listOf(page)))
    }
}
