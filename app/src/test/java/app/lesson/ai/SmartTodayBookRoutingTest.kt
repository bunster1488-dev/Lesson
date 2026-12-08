package app.lesson.ai

import app.lesson.data.BookEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartTodayBookRoutingTest {
    private val book = BookEntity(id = 203, title = "Geometry atlas.PDF", uri = "content://test/atlas", mimeType = "application/pdf")
    private val other = BookEntity(id = 204, title = "Algebra exercises.pdf", uri = "content://test/algebra", mimeType = "application/pdf")

    @Test fun routesTextbookImagesToTheBookAndPreservesExplicitWebRequests() {
        assertTrue(isTextbookImageRequest("Найди фотки из учебника на стр. 7", false))
        assertTrue(isTextbookImageRequest("Arată imaginile din manual la pagina 7", false))
        assertTrue(isTextbookImageRequest("Show the diagram on PDF page 7", false))
        assertFalse(isTextbookImageRequest("Найди фото в интернете", true))
        assertFalse(isTextbookImageRequest("Find a photo of the Eiffel Tower", false))
    }

    @Test fun selectsNamedOrSoleBooksWithoutEnablingUpload() {
        val local = AiStudyContext()
        assertEquals(ChatTextbook(book.id, fullScan = false), local.withAutomaticStudyTextbook(listOf(book), 1).textbook)
        assertEquals(ChatTextbook(other.id, fullScan = false), local.withAutomaticStudyTextbook(
            listOf(book, other), 1, "Find the diagram in Algebra exercises",
        ).textbook)
        assertNull(local.withAutomaticStudyTextbook(listOf(book, other), 1).textbook)
        assertNull(local.copy(searchLibrary = false).withAutomaticStudyTextbook(listOf(book), 1).textbook)
    }

    @Test fun libraryReadingIsAvailableWhenAnOlderSessionDisabledAutomaticSearch() {
        val tutor = SmartTodayTutorContext(1L, 0, 1L, "Geometry", "Read the atlas", 15)
        val saved = AiStudyContext(searchLibrary = false, textbook = ChatTextbook(book.id))
        val context = tutor.studyContext(saved, "en")
        assertTrue(context.searchLibrary)
        assertEquals(ChatTextbook(book.id), context.textbook)
        assertFalse(requireNotNull(context.textbook).sendFullPdf)
    }

    @Test fun oneTimePhotoAccessExcludesMixedFilesAndPagesExportedFromAPdf() {
        val image = AiChatAttachment("content://test/photo", "Photo", "image/jpeg")
        val pdf = AiChatAttachment("content://test/book", "Book", "application/pdf")
        assertTrue(listOf(image).isDirectPhotoMessage())
        assertTrue(listOf(image, image.copy(mimeType = "IMAGE/PNG")).isDirectPhotoMessage())
        assertFalse(emptyList<AiChatAttachment>().isDirectPhotoMessage())
        assertFalse(listOf(image, pdf).isDirectPhotoMessage())
        assertFalse(listOf(image.copy(pdfPage = 1)).isDirectPhotoMessage())
        assertFalse(listOf(image.copy(sourceId = "book:42:pdf:1")).isDirectPhotoMessage())
    }

    @Test fun studyQuestionsCanFindTheBookWithoutNamingIt() {
        assertTrue(shouldLookUpStudyMaterial("Помоги решить домашку", "§ 2.3 · Преломление света", false))
        assertTrue(shouldLookUpStudyMaterial("What is refraction?", "Read about refraction", false))
        assertTrue(shouldLookUpStudyMaterial("Ajută-mă la temă", "Refracția luminii", false))
        assertTrue(shouldLookUpStudyMaterial("Помоги подготовиться к тесту", "Преломление света", false))
        assertTrue(shouldLookUpStudyMaterial("С чего лучше начать?", "Преломление света", false))
        assertTrue(shouldLookUpStudyMaterial("Remind me what matters here", "", true))
        assertFalse(shouldLookUpStudyMaterial("С чего лучше начать?", "", false))
        assertFalse(shouldLookUpStudyMaterial("Привет", "§ 2.3", true))
        assertFalse(shouldLookUpStudyMaterial("Добавь домашнее задание", "§ 2.3", true))
    }
    @Test fun regularChatInfersStudyIntentAndReusesTheTopicForFollowUps() {
        assertTrue(shouldLookUpChatMaterial("Как работает преломление света?", "", false))
        assertTrue(shouldLookUpChatMaterial("I need to prepare for a test about vectors", "", false))
        assertTrue(shouldLookUpChatMaterial("Ce înseamnă refracția luminii?", "", false))
        assertTrue(studyFollowUp("Explain that in simpler words"))
        assertTrue(studyFollowUp("А почему?"))
        assertFalse(studyFollowUp("Почему свет меняет направление?"))
        assertFalse(shouldLookUpChatMaterial("Как дела?", "", false))
        assertFalse(shouldLookUpChatMaterial("Добавь домашку по математике", "", false))
        assertFalse(shouldLookUpChatMaterial("Поищи в интернете изображение", "", false))
    }
    @Test fun homeworkWithoutALocationDoesNotInventPages() {
        val request = "Помоги мне решить домашку по математике из учебника"
        assertTrue(needsHomeworkLocation(request, "Математика", emptyList()))
        assertFalse(needsHomeworkLocation(request, "§ 3, упражнение 14", emptyList()))
        assertFalse(needsHomeworkLocation(request, "Формулы сокращённого умножения", emptyList()))
        assertFalse(needsHomeworkLocation("How does refraction work?", "", emptyList()))
        assertEquals("14", textbookExerciseNumber("реши упражнение 14", ""))
    }

    @Test fun mathEvidenceKeepsTheOriginalPageWithoutTheFlattenedFormula() {
        val source = StudySnippet(1L, "VII_Matematica.pdf", "14. Сравните: 3 3", 1L, 47)
        val original = source.forTextbookChat("")
        assertEquals("", original.text)
        assertEquals(46, original.ref()?.page?.pdfIndex)
        assertEquals("Refraction changes the direction of a light ray.",
            source.copy(title = "Optics.pdf", text = "Refraction changes the direction of a light ray.").forTextbookChat("Physics").text)
    }
}
