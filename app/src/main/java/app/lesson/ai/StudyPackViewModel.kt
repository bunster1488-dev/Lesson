package app.lesson.ai

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import app.lesson.data.LessonDatabase
import app.lesson.lesscards.LessCardsCardEntity
import app.lesson.lesscards.LessCardsDeckEntity
import app.lesson.library.LocalDocumentText
import app.lesson.library.DocumentTextExtraction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

internal class StudyPackViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.applicationContext
    private val db = LessonDatabase.get(app)
    private val library = AiLibraryContext(app, db)
    private val store = StudyPackStore(app)
    val packs = store.packs.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val books = db.dao().observeBooks()
    val subjects = db.dao().observeSubjects()
    val assignments = db.dao().observeHomework()
    val notes = db.dao().observeNotes()
    val decks = db.lessCardsDao().observeDecks()
    val cards = db.lessCardsDao().observeCards()
    private val failure = MutableStateFlow<String?>(null)
    val error = failure.asStateFlow()
    private val saving = MutableStateFlow(false)
    val preparing = saving.asStateFlow()
    private val generated = MutableStateFlow<String?>(null)
    val lastGenerated = generated.asStateFlow()
    private val importCount = MutableStateFlow<Int?>(null)
    val imported = importCount.asStateFlow()
    private var preparation: Job? = null
    private var importing = false
    private var submitting = false

    suspend fun findSections(bookId: Long?, subjectId: Long?, sections: List<String>) =
        library.findSections(bookId, subjectId, sections)

    fun cancel(ai: AiViewModel) {
        preparation?.cancel()
        ai.cancel()
    }

    fun generate(
        ai: AiViewModel, seed: StudyPackSeed, context: AiStudyContext, deadline: String, teacherText: String,
        attachments: List<AiChatAttachment>, allowRemote: Boolean,
        includePageImages: Boolean = false,
    ) {
        if (saving.value || ai.state.value.busy) return
        failure.value = null
        val date = deadline.trim()
        if (date.isNotBlank() && runCatching { LocalDate.parse(date).year in 2000..2100 }.getOrDefault(false).not())
            return fail("INVALID_DATE")
        val topic = context.topic.trim()
        if (topic.isBlank() || context.subject.isBlank()) return fail("CONTEXT_REQUIRED")
        if (context.sources.isEmpty() && teacherText.isBlank() && attachments.isEmpty()) return fail("SOURCE_REQUIRED")
        if ((!allowRemote && ai.state.value.modelBytes == 0L) || (allowRemote && !ai.state.value.remoteEnabled))
            return fail("NEEDS_MODEL")
        val id = UUID.randomUUID().toString()
        saving.value = true
        preparation = viewModelScope.launch {
            try {
                val selected = buildInputs(context, teacherText, attachments, allowRemote, includePageImages)
                val study = context.copy(subject = context.subject.trim(), topic = topic, sources = selected.refs)
                ai.generate(
                    AiPromptRegistry.studyPackQuestion(date), gpu = false, subjectId = seed.subjectId,
                    allowRemote = allowRemote, requireRemote = allowRemote, attachments = selected.remoteImages,
                    context = study, mode = AiMode.STUDY_PACK, selectedMaterials = selected.materials,
                    saveStructured = { result ->
                        val usable = result.blocks.any { it.kind == AiBlockKind.PARAGRAPH } &&
                            result.blocks.any { it.kind == AiBlockKind.LIST } &&
                            result.blocks.any { it.kind == AiBlockKind.CARD } && result.blocks.any(StudyPackRules::isQuestion)
                        if (!usable) {
                            fail("EMPTY_PACK")
                        } else {
                            try {
                                store.save(StudyPack(id, topic, study, date, result.blocks, attachments = selected.savedImages))
                                generated.value = id
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (error: Exception) {
                                fail(if (error.message == "PACK_LIMIT") "PACK_LIMIT" else "STORAGE")
                            }
                        }
                    },
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                fail(error.message?.takeIf { it in setOf("SOURCE_UNAVAILABLE", "SOURCE_LIMIT") } ?: "SOURCE_UNAVAILABLE")
            } finally { saving.value = false }
        }
    }

    private data class Inputs(
        val refs: List<AiSourceRef>, val materials: List<AiSourceMaterial>,
        val remoteImages: List<AiChatAttachment>, val savedImages: List<AiChatAttachment>,
    )

    private suspend fun buildInputs(
        context: AiStudyContext, teacherText: String, attachments: List<AiChatAttachment>, remote: Boolean,
        includePageImages: Boolean,
    ): Inputs {
        val refs = context.sources.distinctBy { it.id }.toMutableList()
        val images = mutableListOf<AiChatAttachment>()
        val material = mutableListOf<AiSourceMaterial>()
        if (teacherText.isNotBlank()) {
            val ref = AiSourceRef(AiSourceKind.TEACHER, "instructions", "Teacher instructions")
            refs += ref
            material += AiSourceMaterial(ref, teacherText.trim())
        }
        for (ref in refs.filter { it.kind == AiSourceKind.PHOTO }) {
            val note = ref.objectId.toLongOrNull()?.let { db.dao().noteForStudy(it) } ?: error("SOURCE_UNAVAILABLE")
            val uri = note.imageUri ?: error("SOURCE_UNAVAILABLE")
            images += AiChatAttachment(uri, ref.title, "image/jpeg", sourceId = ref.id)
        }
        for (attachment in attachments.distinctBy { it.uri to it.pdfPage }) {
            require(attachment.uri.startsWith("content://")) { "SOURCE_UNAVAILABLE" }
            val name = attachment.name.ifBlank { "Attachment" }.take(140)
            val asImage = attachment.mimeType.startsWith("image/") || attachment.pdfPage != null
            val ref = AiSourceRef(if (asImage) AiSourceKind.PHOTO else AiSourceKind.DOCUMENT, UUID.randomUUID().toString(), name)
            refs += ref
            if (asImage) {
                images += attachment.copy(sourceId = ref.id)
            } else {
                val uri = Uri.parse(attachment.uri)
                val extraction = LocalDocumentText.extract(app, uri, attachment.mimeType, attachment.name)
                val pages = (extraction as? DocumentTextExtraction.Success)?.pages.orEmpty()
                val pdf = attachment.mimeType == "application/pdf" || attachment.name.endsWith(".pdf", true)
                val snippets = NotesRetriever.select(context.topic, pages.map {
                    StudyNote(it.pageIndex.toLong() + 1, "", it.text)
                })
                val excerpt = snippets.take(2).joinToString("\n") {
                    if (pdf) "PDF ${it.noteId}: ${it.text}" else it.text
                }.ifBlank { pages.firstOrNull()?.text?.take(900).orEmpty() }
                if (excerpt.isNotBlank()) material += AiSourceMaterial(ref, excerpt)
                else if (pdf) images += attachment.copy(sourceId = ref.id, pdfPage = 1)
                else error("SOURCE_UNAVAILABLE")
            }
        }
        if (remote && includePageImages) {
            val available = minOf(2, (AiContextEngine.MAX_PACK_SOURCES - refs.size).coerceAtLeast(0), (4 - images.size).coerceAtLeast(0))
            val selectedPages = refs.filter { it.kind == AiSourceKind.TEXTBOOK }.distinctBy { it.objectId to it.page?.pdfIndex }
            var added = 0
            for (selected in selectedPages) {
                if (added >= available) break
                val book = selected.objectId.toLongOrNull()?.let { db.dao().book(it) } ?: continue
                val page = selected.page ?: continue
                if (book.mimeType != "application/pdf" && !book.title.endsWith(".pdf", true)) continue
                val ref = AiSourceRef(AiSourceKind.PHOTO, "book-${book.id}-${page.pdfIndex}",
                    "${book.title.take(135)} · PDF ${page.filePage}")
                refs += ref
                images += AiChatAttachment(book.uri, ref.title, "application/pdf", page.filePage, ref.id)
                added++
            }
        }
        require(refs.size <= AiContextEngine.MAX_PACK_SOURCES && images.size <= 4) { "SOURCE_LIMIT" }
        require(images.all { it.uri.startsWith("content://") }) { "SOURCE_UNAVAILABLE" }
        if (!remote) {
            for (image in images) {
                val ref = refs.first { it.id == image.sourceId }
                val uri = Uri.parse(image.uri)
                val text = if (image.pdfPage != null) LocalDocumentText.ocrPdfPage(app, uri, image.pdfPage - 1)
                    else LocalDocumentText.ocrStudyImage(app, uri)
                val noteText = ref.objectId.toLongOrNull()?.let { db.dao().noteForStudy(it)?.text }
                material += AiSourceMaterial(ref, text ?: noteText?.takeIf(String::isNotBlank) ?: error("SOURCE_UNAVAILABLE"),
                    ocr = text != null)
            }
        }
        return Inputs(refs, material, if (remote) images else emptyList(), images)
    }

    fun start(packId: String, mode: StudyPackMode) = mutate(packId) { pack ->
        val order = StudyPackRules.questionsFor(pack, mode)
        if (order.isEmpty()) {
            fail(if (mode == StudyPackMode.WEAK) "NO_WEAK_TOPICS" else "NO_QUESTIONS")
            pack
        } else pack.copy(run = StudyPackRun(mode, order, attemptStart = pack.attempts.size))
    }

    fun submit(packId: String, answer: List<String>) {
        if (submitting) return
        submitting = true
        viewModelScope.launch {
            try { store.update(packId) { StudyPackRules.submit(it, answer.map(String::trim)) } }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { fail("INVALID_ANSWER") }
            finally { submitting = false }
        }
    }

    fun evaluate(ai: AiViewModel, packId: String, questionIndex: Int, allowRemote: Boolean) {
        if (ai.state.value.busy) return
        val pack = packs.value.firstOrNull { it.id == packId } ?: return
        if (pack.run?.let { it.mode == StudyPackMode.EXAM && !it.finished } == true) return
        val block = pack.blocks.getOrNull(questionIndex)?.content as? AiBlockContent.Open ?: return
        val position = pack.attempts.indexOfLast {
            it.questionIndex == questionIndex && it.verdict in setOf(StudyPackVerdict.PENDING, StudyPackVerdict.UNCERTAIN)
        }
        val attempt = pack.attempts.getOrNull(position) ?: return
        failure.value = null
        val task = JSONObject().put("question", block.question).put("expected", JSONArray(block.acceptable))
            .put("criteria", block.explanation)
        ai.generate(
            task.toString(), gpu = false, allowRemote = allowRemote, requireRemote = allowRemote,
            context = pack.context.copy(sources = emptyList()), mode = AiMode.EVALUATE_ANSWER,
            studentAnswer = attempt.answer.single(),
            saveStructured = { output ->
                val evaluation = output.blocks.single().content as AiBlockContent.Evaluation
                val status = StudyPackVerdict.valueOf(evaluation.status.uppercase(java.util.Locale.ROOT))
                store.update(packId) { current ->
                    val target = current.attempts.indexOfLast { it == attempt }
                    if (target < 0) current else current.copy(attempts = current.attempts.mapIndexed { index, item ->
                        if (index == target) item.copy(verdict = status, feedback = evaluation.feedback) else item
                    })
                }
            },
        )
    }

    fun adapt(ai: AiViewModel, packId: String, allowRemote: Boolean) {
        if (ai.state.value.busy) return
        val pack = packs.value.firstOrNull { it.id == packId } ?: return
        val weak = StudyPackRules.weakTopics(pack)
        if (weak.isEmpty()) return fail("NO_WEAK_TOPICS")
        if (pack.blocks.size >= StudyPackCodec.MAX_BLOCKS) return fail("PACK_LIMIT")
        failure.value = null
        val mistakes = pack.attempts.filter {
            it.verdict in setOf(StudyPackVerdict.INCORRECT, StudyPackVerdict.PARTIAL) && StudyPackRules.topic(pack, it.questionIndex) in weak
        }.takeLast(5)
        val sources = mistakes.mapIndexed { i, attempt ->
            val topic = StudyPackRules.topic(pack, attempt.questionIndex)
            val ref = AiSourceRef(AiSourceKind.MISTAKE, "${pack.id}-$i", topic.take(160))
            val original = pack.blocks[attempt.questionIndex]
            val exercise = when (val content = original.content) {
                is AiBlockContent.Quiz -> content.question + " Expected: " + content.options[content.correctIndex] +
                    ". Answer: " + content.options[attempt.answer.first().toInt()]
                is AiBlockContent.Open -> content.question + " Expected: " + content.acceptable.first() + ". Answer: " + attempt.answer.first()
                is AiBlockContent.Match -> content.pairs.joinToString { "${it.first} → ${it.second}" } + ". Answer: " + attempt.answer.joinToString()
                else -> ""
            }
            AiSourceMaterial(ref, "$topic\n$exercise\n${attempt.feedback}")
        }
        val attached = sources.take(NotesRetriever.MAX_SOURCES)
        ai.generate(
            AiPromptRegistry.studyPackAdaptation(weak), gpu = false, allowRemote = allowRemote, requireRemote = allowRemote,
            context = pack.context.copy(sources = attached.map { it.ref }), mode = AiMode.ANALYZE_MISTAKES, selectedMaterials = attached,
            saveStructured = { result ->
                val additions = result.blocks.map { it.copy(sourceId = null, quote = null) }
                if (!additions.any(StudyPackRules::isQuestion)) fail("NO_QUESTIONS")
                else store.update(packId) { current ->
                    val capacity = StudyPackCodec.MAX_BLOCKS - current.blocks.size
                    val prioritized = additions.filter(StudyPackRules::isQuestion) + additions.filterNot(StudyPackRules::isQuestion)
                    current.copy(blocks = current.blocks + prioritized.take(capacity))
                }
            },
        )
    }

    fun resetImport() { importCount.value = null }

    fun importCards(packId: String, cards: List<StudyPackCardDraft>, deckId: Long?, newDeck: String) {
        if (importing || packs.value.none { it.id == packId }) return
        val reviewed = cards.map { StudyPackCardDraft(it.front.trim(), it.back.trim()) }
        if (reviewed.isEmpty() || reviewed.size > StudyPackCodec.MAX_BLOCKS ||
            reviewed.any { it.front.isBlank() || it.back.isBlank() || it.front.length > 4000 || it.back.length > 4000 } ||
            (deckId == null && newDeck.trim().length !in 1..200))
            return fail("INVALID_CARDS")
        importing = true
        importCount.value = null
        failure.value = null
        viewModelScope.launch {
            try {
                importCount.value = db.withTransaction {
                    val dao = db.lessCardsDao()
                    val target = if (deckId == null) dao.upsertDeck(LessCardsDeckEntity(name = newDeck.trim()))
                        else deckId.also { require(dao.hasDeck(it)) }
                    val seen = dao.allCards().asSequence().filter { it.deckId == target }
                        .mapTo(mutableSetOf()) { StudyPackRules.cardKey(it.front) }
                    val unique = reviewed.filter { seen.add(StudyPackRules.cardKey(it.front)) }
                    val today = LocalDate.now().toEpochDay()
                    unique.forEach { dao.upsertCard(LessCardsCardEntity(deckId = target, front = it.front, back = it.back, dueEpochDay = today)) }
                    unique.size
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { fail("STORAGE") }
            finally { importing = false }
        }
    }

    fun delete(packId: String) {
        viewModelScope.launch {
            try { store.delete(packId) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { fail("STORAGE") }
        }
    }

    private fun mutate(id: String, block: (StudyPack) -> StudyPack) {
        failure.value = null
        viewModelScope.launch {
            try { store.update(id, block) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { fail("STORAGE") }
        }
    }

    private fun fail(code: String) { failure.value = code }
}
