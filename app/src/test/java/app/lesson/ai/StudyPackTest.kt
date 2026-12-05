package app.lesson.ai

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import androidx.room.Room
import app.lesson.data.BookEntity
import app.lesson.data.BookTextIndexStatus
import app.lesson.data.BookTextPage
import app.lesson.data.LessonDatabase
import app.lesson.data.LessonRepository
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class StudyPackTest {
    private fun quiz(topic: String = "Fractions") = AiBlock(AiBlockKind.QUIZ,
        AiBlockContent.Quiz("What is 2/3 + 1/3?", listOf("1", "5/6", "3/6"), 0, "Add the numerators."), null, null, topic)
    private fun open(topic: String = "Fractions") = AiBlock(AiBlockKind.OPEN,
        AiBlockContent.Open("What is 3 × 4?", listOf("12", "twelve"), "Multiply three groups of four."), null, null, topic)
    private fun match(topic: String = "Fractions") = AiBlock(AiBlockKind.MATCH,
        AiBlockContent.Match(listOf("1/2" to "0.5", "1/4" to "0.25", "3/4" to "0.75"), "Divide numerator by denominator."), null, null, topic)

    @Test fun gradesQuizOpenAndMatchingExercises() {
        assertEquals(StudyPackVerdict.CORRECT, StudyPackRules.grade(quiz(), listOf("0")))
        assertEquals(StudyPackVerdict.INCORRECT, StudyPackRules.grade(quiz(), listOf("1")))
        assertEquals(StudyPackVerdict.CORRECT, StudyPackRules.grade(open(), listOf("  TWELVE  ")))
        assertEquals(StudyPackVerdict.PENDING, StudyPackRules.grade(open(), listOf("eleven")))
        assertEquals(StudyPackVerdict.CORRECT, StudyPackRules.grade(match(), listOf("0.5", "0.25", "0.75")))
        assertEquals(StudyPackVerdict.PARTIAL, StudyPackRules.grade(match(), listOf("0.25", "0.5", "0.75")))
        assertEquals("Add the numerators.", StudyPackRules.explanation(quiz()))
        assertTrue(runCatching { StudyPackRules.grade(quiz(), listOf("9")) }.isFailure)
    }

    @Test fun practiceWeakAndExamModesUseEligibleQuestions() {
        val blocks = listOf(quiz("Fractions"), AiBlock(AiBlockKind.PARAGRAPH, AiBlockContent.Text("Equivalent fractions"), null, null),
            open("Multiplication"), match("Fractions"))
        val pack = StudyPack("p", "Math", AiStudyContext(), "", blocks,
            attempts = listOf(StudyPackAttempt(0, listOf("1"), StudyPackVerdict.INCORRECT),
                StudyPackAttempt(2, listOf("12"), StudyPackVerdict.CORRECT)))
        assertEquals(listOf(0, 2, 3), StudyPackRules.questionsFor(pack, StudyPackMode.PRACTICE))
        assertEquals(setOf("Fractions"), StudyPackRules.weakTopics(pack))
        assertEquals(listOf(0, 3), StudyPackRules.questionsFor(pack, StudyPackMode.WEAK))
        assertEquals(setOf(0, 2, 3), StudyPackRules.questionsFor(pack, StudyPackMode.EXAM).toSet())
        val recovered = pack.copy(attempts = pack.attempts + StudyPackAttempt(0, listOf("0"), StudyPackVerdict.CORRECT))
        assertEquals(emptySet<String>(), StudyPackRules.weakTopics(recovered))
    }

    @Test fun openResponsesCanBeSubmittedForEvaluationAndAdvanceRun() {
        val pack = StudyPack("p", "Math", AiStudyContext(), "", listOf(open()), run = StudyPackRun(StudyPackMode.PRACTICE, listOf(0)))
        val submitted = StudyPackRules.submit(pack, listOf("about twelve"))
        assertEquals(StudyPackVerdict.PENDING, submitted.attempts.single().verdict)
        assertEquals("", submitted.attempts.single().feedback)
        assertTrue(submitted.run!!.finished)
        assertEquals(StudyPackVerdict.CORRECT, StudyPackRules.submit(pack, listOf("twelve")).attempts.single().verdict)
    }

    @Test fun parsesRealSchoolExamplesAndRejectsMalformedSourcesAndImages() {
        val source = AiSourceRef(AiSourceKind.TEXTBOOK, "science-8", "Științe", AiPage(12, "14"))
        val snippet = StudySnippet(1, source.title, "Plantele folosesc lumina pentru fotosinteză.", explicitRef = source)
        val json = JSONObject().put("blocks", JSONArray()
            .put(JSONObject().put("kind", "QUIZ").put("question", "Ce folosesc plantele pentru fotosinteză?")
                .put("options", JSONArray(listOf("Lumina", "Sunetul"))).put("correctIndex", 0)
                .put("sourceId", source.id).put("quote", "Plantele folosesc lumina pentru fotosinteză.").put("topicId", "Fotosinteza"))
            .put(JSONObject().put("kind", "OPEN").put("question", "Cât este 3 × 4?").put("acceptable", JSONArray(listOf("12", "doisprezece")))
                .put("explanation", "Trei grupe de câte patru.")))
        val parsed = AiResponseValidator.parse(json.toString(), AiPromptRegistry[AiMode.STUDY_PACK], listOf(snippet))
        assertEquals(2, parsed.blocks.size)
        assertEquals("Fotosinteza", parsed.blocks.first().topicId)

        fun rejected(raw: String, imageIds: Set<String> = emptySet()) = runCatching {
            AiResponseValidator.parse(raw, AiPromptRegistry[AiMode.STUDY_PACK], listOf(snippet), imageIds = imageIds)
        }.isFailure
        assertTrue(rejected("{\"blocks\":[{\"kind\":\"QUIZ\",\"question\":\"q\",\"options\":[\"a\",\"b\"],\"correctIndex\":\"0\"}]}"))
        assertTrue(rejected("{\"blocks\":[{\"kind\":\"PARAGRAPH\",\"text\":\"hi\",\"sourceId\":\"note:missing\"}]}"))
        assertTrue(rejected("{\"blocks\":[{\"kind\":\"PARAGRAPH\",\"text\":\"hi\",\"sourceId\":\"${source.id}\",\"quote\":\"Plants need sound.\"}]}"))
        assertTrue(rejected("{\"blocks\":[{\"kind\":\"QUIZ\",\"question\":\"q\",\"options\":[\"a\",\"b\"],\"correctIndex\":0,\"imageSourceId\":\"photo:unknown\",\"sourceId\":\"photo:unknown\"}]}", setOf("photo:other")))
        assertTrue(rejected("{\"blocks\":[{\"kind\":\"QUIZ\",\"question\":\"q\",\"options\":[\"a\",\"b\"],\"correctIndex\":0,\"imageSourceId\":\"photo:leaf\",\"sourceId\":\"photo:other\"}]}", setOf("photo:leaf", "photo:other")))
        val imageId = "photo:leaf"
        val imageQuiz = """{"blocks":[{"kind":"QUIZ","question":"Which part is green?","options":["Leaf","Root"],"correctIndex":0,"sourceId":"$imageId","imageSourceId":"$imageId"}]}"""
        assertEquals(AiBlockKind.QUIZ, AiResponseValidator.parse(imageQuiz, AiPromptRegistry[AiMode.STUDY_PACK], emptyList(), imageIds = setOf(imageId)).blocks.single().kind)
        assertTrue(rejected("{\"blocks\":[{\"kind\":\"QUIZ\",\"question\":\"q\",\"options\":[\"a\",\"b\"],\"correctIndex\":0}]} garbage"))
    }

    @Test fun codecRoundTripsPackAndOfflineInProgressRun() {
        val source = AiSourceRef(AiSourceKind.NOTE, "chapter-2", "Plant cells")
        val context = AiStudyContext("Biology", "8", "ro", "Photosynthesis", difficulty = AiDifficulty.STANDARD, minutes = 20, sources = listOf(source))
        val image = AiChatAttachment("content://lesson/photo/1", "leaf.jpg", "image/jpeg", sourceId = source.id)
        val blocks = listOf(quiz("Photosynthesis"), open("Photosynthesis"), match("Photosynthesis"))
        val pack = StudyPack("pack-1", "Photosynthesis review", context, "2026-12-10", blocks,
            listOf(StudyPackAttempt(0, listOf("0"), StudyPackVerdict.CORRECT, "Plants use light.")),
            StudyPackRun(StudyPackMode.EXAM, listOf(0, 2, 1), position = 1, attemptStart = 0), listOf(image))
        val decoded = StudyPackCodec.decode(StudyPackCodec.encode(listOf(pack))).single()
        assertEquals(pack, decoded)
        assertEquals(StudyPackVerdict.CORRECT, decoded.attempts.single().verdict)
        assertEquals(1, decoded.run!!.position)
        assertEquals(2, decoded.run!!.indices[1])
        assertEquals("content://lesson/photo/1", decoded.attachments.single().uri)
    }

    @Test fun datastoreKeepsPackAcrossStoreInstancesWithoutNetwork() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val firstStore = StudyPackStore(context)
        firstStore.delete("persisted")
        val pack = StudyPack("persisted", "Fractions", AiStudyContext("Math"), "", listOf(quiz()),
            run = StudyPackRun(StudyPackMode.PRACTICE, listOf(0), position = 0))
        firstStore.save(pack)
        val secondStore = StudyPackStore(context)
        assertEquals(pack, secondStore.packs.first().single())
        secondStore.update("persisted") { StudyPackRules.submit(it, listOf("0")) }
        assertTrue(secondStore.packs.first().single().run!!.finished)
        secondStore.delete("persisted")
        assertTrue(secondStore.packs.first().isEmpty())
    }

    @Test fun resolvesFiveHistorySectionsWithDistinctEvidenceIdsAndPageCoordinates() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, LessonDatabase::class.java).build()
        try {
            val book = BookEntity(2, "История Нового времени", "content://test/history", mimeType = "application/pdf")
            db.dao().upsertBook(book)
            assertTrue(LessonRepository(db).replaceBookTextIndex(book, BookTextIndexStatus.READY, listOf(
                BookTextPage(4, "§ 10 Реформация\nВ 1517 году Мартин Лютер обнародовал 95 тезисов.\n§ 11 Аугсбургский мир\nВ 1555 году заключён Аугсбургский религиозный мир."),
                BookTextPage(5, "§ 12 Тридцатилетняя война\nОна началась в 1618 году."),
                BookTextPage(6, "§ 13 Вестфальский мир\nМирные договоры подписали в 1648 году."),
                BookTextPage(7, "§ 14 Английская революция\nДолгий парламент созвали в 1640 году."),
            )))
            val library = AiLibraryContext(context, db)
            val refs = library.findSections(book.id, null, (10..14).map(Int::toString))
            assertEquals(5, refs.map { it.id }.distinct().size)
            assertEquals(listOf(3, 3, 4, 5, 6), refs.map { it.page!!.pdfIndex })
            val evidence = library.resolve("Prepare for the exam", AiStudyContext(topic = "Европа XVII века", sources = refs),
                emptyList(), AiContextEngine.MAX_PACK_SOURCES)
            assertEquals(refs.map { it.id }, evidence.map { it.sourceId })
            assertTrue(evidence.first().text.contains("1517"))
            assertFalse(evidence.first().text.contains("1555"))
            assertTrue(evidence.last().text.contains("1640"))
        } finally { db.close() }
    }
}
