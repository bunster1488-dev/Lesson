package app.lesson.ai

import android.app.ActivityManager
import android.app.Application
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.os.Environment
import android.os.Process
import androidx.room.withTransaction
import app.lesson.data.LessonDatabase
import app.lesson.data.LessonAiSessionEntity
import app.lesson.library.DocumentTextExtraction
import app.lesson.library.LocalDocumentText
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.net.HttpURLConnection
import java.net.URL
import java.io.ByteArrayOutputStream

internal enum class WebSearchStatus { FOUND, EMPTY, FAILED }

internal enum class AiProblem { IMPORT, STORAGE, FORMAT, INFERENCE, PROMPT, MEMORY, REMOTE_CONFIG, REMOTE_CONSENT, ATTACHMENT }
internal data class AiState(
    val modelName: String = "",
    val modelBytes: Long = 0,
    val digest: String = "",
    val busy: Boolean = false,
    val importing: Boolean = false,
    val stopping: Boolean = false,
    val stopped: Boolean = false,
    val retrying: Boolean = false,
    val retryAttempt: Int = 0,
    val retryDelayMillis: Long = 0,
    val errorDetail: String? = null,
    val copiedBytes: Long = 0,
    val answer: String = "",
    val problem: AiProblem? = null,
    val sources: List<StudySnippet> = emptyList(),
    val retrievalAttempted: Boolean = false,
    val webSearchStatus: WebSearchStatus? = null,
    val phase: AiSessionPhase = AiSessionPhase.IDLE,
    val studySession: LessonStudySession? = null,
    val studyHistory: List<LessonStudySession> = emptyList(),
    val remoteConfigured: Boolean = false,
    val remoteEnabled: Boolean = false,
    val downloadBytes: Long = 0,
    val downloadTotal: Long = 0,
    val downloadPartialBytes: Long = 0
)

internal data class LocalModelRecommendation(
    val id: String, val title: String, val sizeBytes: Long, val sha256: String,
    val url: String, val license: String, val minimumRamBytes: Long,
    val minimumFreeBytes: Long, val note: String
)

internal object LocalModelCatalog {
    val qwen05b = LocalModelRecommendation(
        id = "qwen25-05b-mediapipe",
        title = "Qwen2.5 0.5B Instruct · MediaPipe",
        sizeBytes = 546_660_344L,
        sha256 = "e608953f169aeb1bd7b9155fec2559825e08453fc209b84eda3a781ed0452fd2",
        url = "https://huggingface.co/diamondbelema/edu-hive-llm-models/resolve/main/Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
        license = "Apache-2.0",
        minimumRamBytes = 4L * 1024 * 1024 * 1024,
        minimumFreeBytes = 800L * 1024 * 1024,
        note = "Compact converted model. Language quality and speed vary by device; local inference is not yet benchmarked in Lesson."
    )
    fun recommended(totalRamBytes: Long, freeBytes: Long, is64Bit: Boolean): List<LocalModelRecommendation> =
        if (is64Bit && totalRamBytes >= qwen05b.minimumRamBytes && freeBytes >= qwen05b.minimumFreeBytes) listOf(qwen05b) else emptyList()
}

internal class AiViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.applicationContext
    private val directory = File(app.noBackupFilesDir, "local-ai").apply { mkdirs() }
    private val model = File(directory, "model.task")
    private val metadata = app.getSharedPreferences("local-ai-metadata", 0)
    private val database = LessonDatabase.get(app)
    private val libraryContext = AiLibraryContext(app, database)
    private val responseCache = AiResultCache()
    @Volatile private var preparationJob: kotlinx.coroutines.Job? = null
    private val worker = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "Lesson-local-AI") }
    private val cancellationWorker = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "Lesson-AI-cancel") }
    private val sessionSaveWorker = Executors.newSingleThreadScheduledExecutor { runnable -> Thread(runnable, "Lesson-study-save") }
    private var pendingSessionSave: ScheduledFuture<*>? = null
    @Volatile private var cancelled = AtomicBoolean(false)
    val maximumModelBytes: Long = if (Process.is64Bit()) MAX_MODEL_BYTES else 512L * 1024 * 1024
    @Volatile private var provider: AiProvider? = null
    @Volatile private var pendingRequest: PendingAiRequest? = null
    private val mutable = MutableStateFlow(AiState(
        modelName = if (model.isFile) metadata.getString("name", "model.task").orEmpty() else "",
        modelBytes = if (model.isFile) model.length() else 0,
        digest = if (model.isFile) metadata.getString("sha256", "").orEmpty() else "",
        remoteConfigured = RemoteAiConfigStore.isConfigured(app),
        remoteEnabled = RemoteAiConfigStore.isEnabled(app)
    ))
    val state: StateFlow<AiState> = mutable

    suspend fun suggestContext(question: String, context: AiStudyContext, subjectId: Long?, notes: Boolean, books: Boolean) =
        libraryContext.suggest(question, context, subjectId, notes, books)

    suspend fun upcomingContextExams(subjectId: Long?) = libraryContext.upcomingExams(subjectId)
    suspend fun suggestContextPractice(topic: String, subjectId: Long?) = libraryContext.suggestPractice(topic, subjectId)

    suspend fun confirmProposal(proposal: AiProposal, userConfirmed: Boolean): AiProposal? =
        if (userConfirmed) proposal.confirm(true, libraryContext.existingTargets(setOf(proposal.target))) else null

    @Synchronized fun updateStudyContext(key: String, context: AiStudyContext) {
        val current = mutable.value.studySession?.takeIf { it.key == key } ?: return
        val updated = current.copy(aiContext = context)
        mutable.update { it.copy(studySession = updated, studyHistory = replaceStudySession(it.studyHistory, updated)) }
        scheduleStudySave(updated)
    }
    private val studySessionsLoaded = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        val restored = runCatching {
            database.dao().recentAiSessions().mapNotNull { LessonStudySessionCodec.decodeAll(it.payload).singleOrNull() }
        }.getOrDefault(emptyList())
        mutable.update { current ->
            val session = current.studySession ?: restored.firstOrNull()
            current.copy(
                studySession = session,
                studyHistory = restored,
                stopped = session?.pendingQuestion?.isNotBlank() == true,
                phase = if (session?.pendingQuestion?.isNotBlank() == true) AiSessionPhase.CANCELLED else current.phase
            )
        }
    }
    val memoryBytes: Long = ActivityManager.MemoryInfo().also {
        (app.getSystemService(Application.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it)
    }.totalMem
    val recommendedModels: List<LocalModelRecommendation>
        get() = LocalModelCatalog.recommended(memoryBytes, directory.usableSpace, Process.is64Bit())
    fun partialDownloadBytes(recommendation: LocalModelRecommendation): Long = File(directory, "${recommendation.id}.part").takeIf { it.isFile }?.length() ?: 0L

    fun refreshChatProvider() {
        mutable.update {
            it.copy(
                remoteConfigured = RemoteAiConfigStore.isConfigured(app),
                remoteEnabled = RemoteAiConfigStore.isEnabled(app),
                modelName = if (model.isFile) metadata.getString("name", "model.task").orEmpty() else "",
                modelBytes = if (model.isFile) model.length() else 0,
                digest = if (model.isFile) metadata.getString("sha256", "").orEmpty() else "",
            )
        }
    }

    fun saveRemoteConfig(endpoint: String, modelName: String, apiKey: String): Boolean {
        val keyToSave = apiKey.ifBlank { runCatching { RemoteAiConfigStore.load(app)?.apiKey }.getOrNull().orEmpty() }
        return runCatching { RemoteAiConfigStore.save(app, endpoint, modelName, keyToSave) }
            .fold(
                onSuccess = { mutable.update { it.copy(remoteConfigured = true, problem = null) }; true },
                onFailure = { mutable.update { it.copy(problem = AiProblem.REMOTE_CONFIG) }; false }
            )
    }

    fun setRemoteEnabled(enabled: Boolean) {
        runCatching { RemoteAiConfigStore.setEnabled(app, enabled) }
            .onSuccess { mutable.update { it.copy(remoteEnabled = enabled, problem = null) } }
            .onFailure { mutable.update { it.copy(problem = AiProblem.REMOTE_CONFIG) } }
    }

    fun clearRemoteConfig() {
        RemoteAiConfigStore.clear(app)
        mutable.update { it.copy(remoteConfigured = false, remoteEnabled = false, problem = null) }
    }

    suspend fun beginStudySession(key: String, subjectId: Long, context: String) {
        studySessionsLoaded.join()
        beginLoadedStudySession(key, subjectId, context)
    }

    @Synchronized private fun beginLoadedStudySession(key: String, subjectId: Long, context: String) {
        require(key.isNotBlank() && subjectId > 0)
        val previous = mutable.value.studySession
        if (previous?.key == key && previous.subjectId == subjectId) return
        val next = mutable.value.studyHistory.firstOrNull { it.key == key && it.subjectId == subjectId }
            ?: LessonStudySession(key, subjectId, context.take(500))
        val history = persistStudySession(next)
        val hasPending = next.pendingQuestion.isNotBlank()
        mutable.update { it.copy(studySession = next, studyHistory = history, answer = "", sources = emptyList(), problem = null,
            webSearchStatus = null, stopped = hasPending, phase = if (hasPending) AiSessionPhase.CANCELLED else AiSessionPhase.IDLE) }
    }

    @Synchronized fun clearStudySession(sessionKey: String) {
        val current = mutable.value.studySession?.takeIf { it.key == sessionKey } ?: return
        pendingSessionSave?.cancel(false)
        pendingRequest = null
        val cleared = current.copy(turns = emptyList(), draft = "", pendingQuestion = "", partialAnswer = "", pendingAttachments = emptyList())
        val history = persistStudySession(cleared)
        mutable.update { it.copy(studySession = cleared, studyHistory = history, answer = "", sources = emptyList(),
            problem = null, webSearchStatus = null, stopped = false, phase = AiSessionPhase.IDLE) }
    }

    @Synchronized fun updateStudyDraft(sessionKey: String, draft: String) {
        val current = mutable.value.studySession?.takeIf { it.key == sessionKey } ?: return
        val next = current.copy(draft = draft.take(4000))
        mutable.update { it.copy(studySession = next, studyHistory = replaceStudySession(it.studyHistory, next)) }
        scheduleStudySave(next)
    }

    @Synchronized private fun updateStudyPartial(sessionKey: String?, question: String, answer: String) {
        val current = mutable.value.studySession?.takeIf { sessionKey != null && it.key == sessionKey } ?: return
        val next = current.copy(pendingQuestion = question.take(4000), partialAnswer = answer.take(8000))
        mutable.update { it.copy(studySession = next, studyHistory = replaceStudySession(it.studyHistory, next)) }
        scheduleStudySave(next)
    }

    @Synchronized fun flushStudySession(sessionKey: String, draft: String? = null) {
        val current = mutable.value.studySession?.takeIf { it.key == sessionKey } ?: return
        pendingSessionSave?.cancel(false)
        pendingSessionSave = null
        val session = if (draft == null) current else current.copy(draft = draft.take(4000))
        val history = persistStudySession(session)
        mutable.update { it.copy(studySession = session, studyHistory = history) }
    }

    private fun scheduleStudySave(session: LessonStudySession) {
        pendingSessionSave?.cancel(false)
        if (!sessionSaveWorker.isShutdown) pendingSessionSave = sessionSaveWorker.schedule({ persistStudySession(session) }, 350, TimeUnit.MILLISECONDS)
    }

    @Synchronized private fun persistStudySession(session: LessonStudySession): List<LessonStudySession> {
        val history = replaceStudySession(mutable.value.studyHistory, session).takeLast(8)
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            database.withTransaction {
                database.dao().upsertAiSession(
                    LessonAiSessionEntity(
                        sessionKey = session.key,
                        subjectId = session.subjectId,
                        updatedAt = System.currentTimeMillis(),
                        payload = LessonStudySessionCodec.encode(listOf(session))
                    )
                )
                database.dao().trimAiSessions(history.map { it.key })
            }
        }
        return history
    }

    private fun replaceStudySession(history: List<LessonStudySession>, session: LessonStudySession) =
        (history.filterNot { it.key == session.key } + session).takeLast(8)

    @Synchronized fun importModel(uri: Uri) {
        if (mutable.value.busy) return
        mutable.update { it.copy(busy = true, importing = true, stopping = false, copiedBytes = 0, problem = null) }
        val operationCancellation = AtomicBoolean(false)
        cancelled = operationCancellation
        worker.execute {
            val temporary = File(directory, "import.part")
            try {
                var name = "model.task"
                var advertisedSize = -1L
                app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
                    if (it.moveToFirst()) {
                        name = it.getString(0) ?: name
                        if (!it.isNull(1)) advertisedSize = it.getLong(1)
                    }
                }
                require(name.endsWith(".task", true) || name.endsWith(".bin", true)) { "FORMAT" }
                require(advertisedSize <= maximumModelBytes) { "FORMAT" }
                val reserve = 128L * 1024 * 1024
                check(advertisedSize <= 0 || directory.usableSpace >= advertisedSize + reserve) { "STORAGE" }
                val hash = MessageDigest.getInstance("SHA-256")
                var copied = 0L
                app.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(temporary).use { output ->
                        val buffer = ByteArray(1024 * 1024)
                        while (true) {
                            if (operationCancellation.get()) throw CancellationException()
                            val count = input.read(buffer)
                            if (count < 0) break
                            copied += count
                            require(copied <= maximumModelBytes) { "FORMAT" }
                            check(directory.usableSpace >= count + reserve) { "STORAGE" }
                            output.write(buffer, 0, count)
                            hash.update(buffer, 0, count)
                            mutable.update { it.copy(copiedBytes = copied) }
                        }
                        output.fd.sync()
                    }
                } ?: error("IMPORT")
                require(copied >= MIN_MODEL_BYTES && (advertisedSize < 0 || copied == advertisedSize)) { "FORMAT" }
                if (operationCancellation.get()) throw CancellationException()
                Files.move(temporary.toPath(), model.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                val digest = hash.digest().joinToString("") { "%02x".format(it) }
                metadata.edit().putString("name", name.take(500)).putString("sha256", digest).commit()
                mutable.update { it.copy(modelName = name.take(500), modelBytes = copied, digest = digest, answer = "") }
            } catch (_: CancellationException) {
                // Previous model remains intact until the atomic replacement succeeds.
            } catch (error: Exception) {
                mutable.update { it.copy(problem = when (error.message) { "STORAGE" -> AiProblem.STORAGE; "FORMAT" -> AiProblem.FORMAT; else -> AiProblem.IMPORT }) }
            } finally {
                temporary.delete()
                mutable.update { it.copy(busy = false, importing = false, stopping = false) }
            }
        }
    }

    @Synchronized fun downloadModel(recommendation: LocalModelRecommendation) {
        if (mutable.value.busy || recommendation !in listOf(LocalModelCatalog.qwen05b)) return
        if (memoryBytes < recommendation.minimumRamBytes || !Process.is64Bit() || directory.usableSpace < recommendation.minimumFreeBytes) {
            mutable.update { it.copy(problem = AiProblem.MEMORY) }; return
        }
        mutable.update { it.copy(busy = true, importing = true, stopping = false, copiedBytes = 0, downloadBytes = partialDownloadBytes(recommendation), downloadTotal = recommendation.sizeBytes, problem = null) }
        val operationCancellation = AtomicBoolean(false)
        cancelled = operationCancellation
        worker.execute {
            val part = File(directory, "${recommendation.id}.part")
            val verified = File(directory, "${recommendation.id}.verified.task")
            var connection: HttpURLConnection? = null
            try {
                var offset = if (part.isFile) part.length() else 0L
                if (offset > recommendation.sizeBytes) { part.delete(); offset = 0 }
                if (directory.usableSpace < recommendation.minimumFreeBytes) error("STORAGE")
                connection = (URL(recommendation.url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20_000; readTimeout = 30_000; instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "Lesson-Android/8.14")
                    if (offset > 0) setRequestProperty("Range", "bytes=$offset-")
                }
                val status = connection.responseCode
                if (offset > 0 && status != HttpURLConnection.HTTP_PARTIAL) { part.delete(); error("RESTART") }
                if (offset == 0L && status != HttpURLConnection.HTTP_OK) error("NETWORK")
                val expectedLength = connection.getHeaderFieldLong("Content-Length", -1L)
                if (offset == 0L && expectedLength > 0 && expectedLength != recommendation.sizeBytes) error("FORMAT")
                val digest = MessageDigest.getInstance("SHA-256")
                // Resume is only safe if existing bytes are included in the integrity digest.
                if (offset > 0) part.inputStream().use { input ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
                }
                connection.inputStream.use { input -> FileOutputStream(part, offset > 0).use { output ->
                    val buffer = ByteArray(256 * 1024); var received = offset
                    while (true) {
                        if (operationCancellation.get()) throw CancellationException()
                        val count = input.read(buffer); if (count < 0) break
                        received += count; if (received > recommendation.sizeBytes) error("FORMAT")
                        output.write(buffer, 0, count); digest.update(buffer, 0, count)
                        mutable.update { it.copy(copiedBytes = received, downloadBytes = received) }
                    }
                    output.fd.sync()
                } }
                if (part.length() != recommendation.sizeBytes) error("INCOMPLETE")
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(recommendation.sha256, ignoreCase = true)) { part.delete(); error("CHECKSUM") }
                Files.move(part.toPath(), verified.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                Files.move(verified.toPath(), model.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                metadata.edit().putString("name", recommendation.title).putString("sha256", actual).commit()
                mutable.update { it.copy(modelName = recommendation.title, modelBytes = recommendation.sizeBytes, digest = actual, answer = "") }
            } catch (_: CancellationException) {
                // Keep partial data so the next attempt can resume.
            } catch (error: Exception) {
                if (error.message == "RESTART") mutable.update { it.copy(problem = AiProblem.IMPORT, downloadPartialBytes = 0) }
                else mutable.update { it.copy(problem = when (error.message) { "STORAGE" -> AiProblem.STORAGE; "MEMORY" -> AiProblem.MEMORY; "FORMAT", "CHECKSUM" -> AiProblem.FORMAT; else -> AiProblem.IMPORT }, downloadPartialBytes = part.length().coerceAtMost(recommendation.sizeBytes)) }
            } finally {
                connection?.disconnect(); verified.delete()
                mutable.update { it.copy(busy = false, importing = false, stopping = false, downloadBytes = 0, downloadTotal = 0, downloadPartialBytes = part.length().coerceAtMost(recommendation.sizeBytes)) }
            }
        }
    }

    @Synchronized fun generate(
        prompt: String,
        gpu: Boolean,
        useNotes: Boolean = false,
        useTextbooks: Boolean = false,
        lessonContext: String? = null,
        subjectId: Long? = null,
        allowRemote: Boolean = false,
        includeVisualBookPages: Boolean = false,
        attachments: List<AiChatAttachment> = emptyList(),
        chatHistory: List<ChatTurn> = emptyList(),
        chatRemoteProfile: String? = null,
        requireRemote: Boolean = false,
        webSearchLanguage: String? = null,
        context: AiStudyContext? = null,
        mode: AiMode = AiMode.TUTOR,
        selectedMaterials: List<AiSourceMaterial> = emptyList(),
        proposalTargets: Set<AiProposalTarget> = emptySet(),
        studentAnswer: String? = null,
        studySessionKey: String? = null,
        saveStructured: (suspend (AiStructuredResult) -> Unit)? = null,
        saveAnswer: (suspend (String) -> Unit)? = null,
    ) {
        if (mutable.value.busy || prompt.isBlank()) return
        val spec = AiPromptRegistry[mode]
        if (spec.needsStudentAnswer && studentAnswer.isNullOrBlank()) {
            mutable.update { it.copy(problem = AiProblem.PROMPT, errorDetail = "STUDENT_ANSWER_REQUIRED", phase = AiSessionPhase.FAILED) }
            return
        }
        val studyContext = context ?: AiStudyContext(topic = lessonContext.orEmpty(), language = app.resources.configuration.locales[0].language)
        val activeSession = mutable.value.studySession?.takeIf { studySessionKey != null && it.key == studySessionKey && it.subjectId == subjectId }
        val useAutomaticSources = context == null && !allowRemote && mode == AiMode.TUTOR
        val remoteConfig = if (allowRemote) runCatching {
            when {
                chatRemoteProfile != null -> RemoteAiConfigStore.loadNamed(app, chatRemoteProfile)
                mutable.value.remoteEnabled -> RemoteAiConfigStore.load(app)
                else -> null
            }
        }.getOrNull() else null
        val useRemote = remoteConfig != null
        if (requireRemote && !useRemote) {
            mutable.update { it.copy(problem = if (allowRemote) AiProblem.REMOTE_CONFIG else AiProblem.REMOTE_CONSENT) }
            return
        }
        val selectedAttachments = attachments.take(MAX_CHAT_ATTACHMENTS)
        val packSourceLimit = if (mode == AiMode.STUDY_PACK) AiContextEngine.MAX_PACK_SOURCES else NotesRetriever.MAX_SOURCES
        val attachmentIds = selectedAttachments.mapNotNull { it.sourceId }.toSet()
        val textContext = studyContext.copy(sources = studyContext.sources.filterNot { it.id in attachmentIds })
        if (mode == AiMode.TUTOR && studyContext.sources.isEmpty() && !useNotes && !useTextbooks &&
            webSearchLanguage == null && !useRemote && selectedAttachments.isEmpty() && chatHistory.isEmpty()) {
            LessonTutorFastAnswers.answer(prompt, lessonContext)?.let { answer ->
                val session = activeSession
                val updated = session?.copy(
                    turns = (session.turns + LessonStudyTurn(prompt.trim().take(4000), answer, emptyList())).takeLast(12),
                    draft = "", pendingQuestion = "", partialAnswer = "", pendingAttachments = emptyList()
                )
                val history = updated?.let(::persistStudySession)
                if (saveAnswer != null) viewModelScope.launch {
                    try { saveAnswer(answer) }
                    catch (error: Exception) {
                        if (error is kotlinx.coroutines.CancellationException) throw error
                        mutable.update { it.copy(problem = AiProblem.STORAGE) }
                    }
                }
                mutable.update {
                    it.copy(
                        busy = false,
                        answer = answer,
                        studySession = updated ?: it.studySession,
                        studyHistory = history ?: it.studyHistory,
                        sources = emptyList(),
                        problem = null,
                        errorDetail = null,
                        phase = AiSessionPhase.COMPLETED
                    )
                }
                return
            }
        }
        if (!useRemote && !model.isFile) {
            mutable.update { it.copy(problem = AiProblem.REMOTE_CONFIG, phase = AiSessionPhase.FAILED) }
            return
        }
        if (selectedAttachments.any { (it.mimeType.startsWith("image/", true) || it.pdfPage != null) } && !useRemote) {
            mutable.update { it.copy(problem = AiProblem.ATTACHMENT, errorDetail = "Image attachments require an enabled remote vision model and explicit cloud consent.") }
            return
        }
        if (!useRemote && model.length() > maximumModelBytes) {
            mutable.update { it.copy(problem = AiProblem.FORMAT) }
            return
        }
        val requestSpec = PendingAiRequest(prompt, gpu, useNotes, useTextbooks, lessonContext, subjectId, allowRemote,
            includeVisualBookPages, selectedAttachments, webSearchLanguage, context, mode, selectedMaterials,
            proposalTargets, chatHistory, chatRemoteProfile, requireRemote, studentAnswer, studySessionKey, saveStructured, saveAnswer)
        pendingRequest = requestSpec
        mutable.update { it.copy(busy = true, importing = false, stopping = false, stopped = false, retrying = false, retryAttempt = 0, retryDelayMillis = 0, errorDetail = null, problem = null, answer = "", sources = emptyList(), retrievalAttempted = useNotes || useTextbooks, webSearchStatus = null, phase = AiSessionPhase.PREPARING) }
        activeSession?.let { session ->
            val pending = session.copy(pendingQuestion = prompt.trim().take(4000), partialAnswer = "", draft = "", pendingAttachments = selectedAttachments)
            val history = persistStudySession(pending)
            mutable.update { it.copy(studySession = pending, studyHistory = history) }
        }
        val operationCancellation = AtomicBoolean(false)
        cancelled = operationCancellation
        worker.execute {
            try {
                val localSnippets = kotlinx.coroutines.runBlocking {
                    preparationJob = coroutineContext[kotlinx.coroutines.Job]
                    try {
                        if (operationCancellation.get()) throw CancellationException()
                        when {
                            textContext.sources.isNotEmpty() -> libraryContext.resolve(prompt, textContext, selectedMaterials, packSourceLimit)
                            useAutomaticSources && (useNotes || useTextbooks) ->
                                libraryContext.suggest(prompt, studyContext, subjectId, useNotes, useTextbooks)
                            else -> emptyList()
                        }
                    } finally { preparationJob = null }
                }
                if (textContext.sources.isNotEmpty() && localSnippets.size != textContext.sources.distinctBy { it.id }.size)
                    error("CONTEXT_SOURCE_UNAVAILABLE")
                if (operationCancellation.get()) throw CancellationException()
                val webSnippets = if (webSearchLanguage != null) {
                    val search = runCatching { LessonWebSearch.search(app, prompt, webSearchLanguage) }
                    if (operationCancellation.get()) throw CancellationException()
                    val results = search.getOrDefault(emptyList())
                    val status = if (search.isFailure) WebSearchStatus.FAILED
                        else if (results.isEmpty()) WebSearchStatus.EMPTY else WebSearchStatus.FOUND
                    mutable.update { it.copy(webSearchStatus = status) }
                    results
                } else emptyList()
                val snippets = (localSnippets + webSnippets.mapIndexed { index, source -> source.copy(explicitSourceId = "web:${index + 1}") })
                    .take(packSourceLimit)
                val preparedAttachments = prepareChatAttachments(selectedAttachments, useRemote, operationCancellation)
                val pageImages = if (useRemote && includeVisualBookPages) renderRelevantBookPages(snippets, operationCancellation) else emptyList()
                val imagesUsed = preparedAttachments.images.mapNotNull { it.sourceId }.toSet()
                require(!spec.needsSource || snippets.isNotEmpty() || imagesUsed.isNotEmpty()) { "CONTEXT_SOURCE_UNAVAILABLE" }
                require(attachmentIds.all { it in imagesUsed }) { "ATTACHMENT_READ_FAILED" }
                require(!spec.needsImage || pageImages.isNotEmpty() || preparedAttachments.images.isNotEmpty()) { "ATTACHMENT_UNSUPPORTED" }
                val historyInput = chatHistory.filter { it.answer.isNotBlank() }.map { it.question to it.answer } +
                    if (useRemote) emptyList() else activeSession?.turns.orEmpty().map { it.question to it.answer }
                val targets = kotlinx.coroutines.runBlocking { libraryContext.existingTargets(proposalTargets) }
                val system = when {
                    !useRemote && mode == AiMode.SMART_TODAY -> AiPromptRegistry.SMART_TODAY_LOCAL
                    !useRemote && mode == AiMode.VISUAL_GENERATION -> AiPromptRegistry.visualLocalSystem(prompt)
                    else -> AiPromptRegistry.system(spec, studyContext, targets)
                }
                val contextualPrompt = AiContextEngine.userMessage(prompt, studyContext, historyInput, preparedAttachments.text,
                    studentAnswer.takeIf { spec.needsStudentAnswer })
                val cacheKey = if (spec.structured && !spec.needsImage && targets.isEmpty() && selectedAttachments.isEmpty() &&
                    pageImages.isEmpty() && webSearchLanguage == null && historyInput.isEmpty()) {
                    val identity = remoteConfig?.let { "${it.endpoint}|${it.model}|${chatRemoteProfile.orEmpty()}" }
                        ?: "local|${mutable.value.digest}|${model.length()}|${model.lastModified()}|$gpu"
                    AiContextEngine.cacheKey(spec, identity, contextualPrompt, snippets)
                } else null
                mutable.update { it.copy(phase = AiSessionPhase.GENERATING) }
                var usedSources = snippets
                val cached = cacheKey?.let { responseCache[it] }
                val rawAnswer = cached ?: run {
                    val engine: AiProvider = if (useRemote) RemoteAiProvider(
                        remoteConfig!!, operationCancellation, pageImages, preparedAttachments.images,
                        systemPrompt = system, streamText = !spec.structured,
                        responseTokenLimit = if (mode == AiMode.STUDY_PACK) 4096 else 1024,
                    ) { attempt, delay ->
                        mutable.update { it.copy(retrying = true, retryAttempt = attempt, retryDelayMillis = delay, phase = AiSessionPhase.GENERATING) }
                    } else MediaPipeProvider(
                        app, model, gpu, operationCancellation, system, requireAllSources = mode == AiMode.STUDY_PACK,
                        contextTokens = when {
                            !mutable.value.digest.equals(LocalModelCatalog.qwen05b.sha256, ignoreCase = true) -> 1024
                            mode == AiMode.STUDY_PACK -> 1280
                            mode == AiMode.VISUAL_GENERATION -> 768
                            else -> 1024
                        },
                        structuredVisual = mode == AiMode.VISUAL_GENERATION,
                    )
                    engine.use {
                        provider = engine
                        engine.generate(contextualPrompt, snippets, { used ->
                            usedSources = used
                            mutable.update { it.copy(sources = used) }
                        }) { partial ->
                            if (!spec.structured && !operationCancellation.get()) {
                                val checked = AiContextEngine.checkTextCitations(partial, usedSources)
                                mutable.update { it.copy(answer = checked) }
                                updateStudyPartial(activeSession?.key, prompt, checked)
                            }
                        }
                    }
                }
                if (operationCancellation.get()) throw CancellationException()
                require(!spec.needsSource || usedSources.isNotEmpty() || imagesUsed.isNotEmpty()) { "PROMPT_TOO_LONG" }
                val structured = if (spec.structured) runCatching { AiResponseValidator.parse(rawAnswer, spec, usedSources, targets, imagesUsed) }
                    .getOrElse { error("INVALID_STRUCTURED_RESULT") } else null
                if (cacheKey != null && structured != null && usedSources == snippets) responseCache.put(cacheKey, rawAnswer)
                val answer = if (structured == null) AiContextEngine.checkTextCitations(rawAnswer, usedSources) else ""
                if (structured != null && saveStructured != null) kotlinx.coroutines.runBlocking { saveStructured(structured) }
                if (structured == null && saveAnswer != null) kotlinx.coroutines.runBlocking { saveAnswer(answer) }
                val session = mutable.value.studySession?.takeIf { activeSession != null && it.key == activeSession.key }
                val updatedSession = session?.copy(turns = if (structured == null) (session.turns + LessonStudyTurn(
                    prompt.trim().take(4000), answer.take(8000), selectedAttachments.map { it.name }.take(5))).takeLast(12)
                    else session.turns, draft = "", pendingQuestion = "", partialAnswer = "", pendingAttachments = emptyList())
                val history = updatedSession?.let(::persistStudySession)
                pendingRequest = null
                mutable.update { it.copy(answer = answer, sources = usedSources, studySession = updatedSession ?: it.studySession,
                    studyHistory = history ?: it.studyHistory, retrying = false, phase = AiSessionPhase.COMPLETED) }
            } catch (_: CancellationException) {
                // Keep any partial response; the UI explicitly marks a stopped request.
                mutable.update { it.copy(phase = AiSessionPhase.CANCELLED) }
            } catch (error: Exception) {
                if (!operationCancellation.get()) {
                    val detail = when (error) {
                        is RemoteAiHttpException -> when (error.status) {
                            402, 429 -> "REMOTE_QUOTA"
                            408 -> "REMOTE_TIMEOUT"
                            else -> "AI API HTTP ${error.status}"
                        }
                        is java.net.SocketTimeoutException -> "REMOTE_TIMEOUT"
                        else -> error.message?.takeIf { it in REQUEST_ERRORS }
                    }
                    val problem = when (detail) {
                        "PROMPT_TOO_LONG", "CONTEXT_SOURCE_UNAVAILABLE", "INVALID_STRUCTURED_RESULT" -> AiProblem.PROMPT
                        "ATTACHMENT_TOO_LARGE", "ATTACHMENT_UNSUPPORTED", "ATTACHMENT_READ_FAILED", "ATTACH_IMAGE_REQUIRES_CLOUD" -> AiProblem.ATTACHMENT
                        else -> AiProblem.INFERENCE
                    }
                    mutable.update { it.copy(retrying = false, errorDetail = detail, problem = problem, phase = AiSessionPhase.FAILED) }
                } else mutable.update { it.copy(phase = AiSessionPhase.CANCELLED) }
            } catch (_: LinkageError) {
                mutable.update { it.copy(retrying = false, problem = AiProblem.INFERENCE, phase = AiSessionPhase.FAILED) }
            } catch (_: OutOfMemoryError) {
                mutable.update { it.copy(retrying = false, problem = AiProblem.MEMORY, phase = AiSessionPhase.FAILED) }
            } finally {
                provider = null
                mutable.update { it.copy(busy = false, stopping = false, retrying = false, retryDelayMillis = 0) }
            }
        }
    }

    fun cancel() {
        if (!mutable.value.busy) return
        mutable.update { it.copy(stopping = true, stopped = !it.importing, retrying = false, phase = AiSessionPhase.STOPPING) }
        val activeCancellation = cancelled
        val activeProvider = provider
        activeCancellation.set(true)
        preparationJob?.cancel()
        if (activeProvider != null && !cancellationWorker.isShutdown) {
            cancellationWorker.execute { activeProvider.cancel() }
        }
    }

    @Synchronized fun resumePending(
        gpu: Boolean,
        useNotes: Boolean,
        allowRemote: Boolean,
        includeVisualBookPages: Boolean = false
    ) {
        val request = pendingRequest
        if (request != null) {
            if (request.allowRemote && !allowRemote) {
                mutable.update { it.copy(problem = AiProblem.REMOTE_CONSENT, errorDetail = null) }
                return
            }
            generate(request.prompt, request.gpu, request.useNotes, request.useTextbooks, request.lessonContext,
                request.subjectId, request.allowRemote, request.includeVisualBookPages, request.attachments,
                request.chatHistory, request.chatRemoteProfile, request.requireRemote, request.webSearchLanguage,
                request.context, request.mode, request.selectedMaterials, request.proposalTargets, request.studentAnswer,
                request.studySessionKey, request.saveStructured, request.saveAnswer)
            return
        }
        val session = mutable.value.studySession ?: return
        if (session.pendingQuestion.isBlank()) return
        generate(session.pendingQuestion, gpu, useNotes, true, session.context, session.subjectId, allowRemote,
            includeVisualBookPages, session.pendingAttachments, context = session.aiContext, studySessionKey = session.key)
    }

    private fun prepareChatAttachments(
        attachments: List<AiChatAttachment>,
        useRemote: Boolean,
        cancellation: AtomicBoolean
    ): PreparedChatAttachments {
        if (attachments.isEmpty()) return PreparedChatAttachments()
        val text = StringBuilder()
        val images = mutableListOf<RemoteChatImage>()
        var usedText = 0
        var usedBytes = 0L
        attachments.take(MAX_CHAT_ATTACHMENTS).forEach { attachment ->
            if (cancellation.get()) throw CancellationException()
            val uri = Uri.parse(attachment.uri)
            when {
                attachment.pdfPage != null -> {
                    if (!useRemote) error("ATTACH_IMAGE_REQUIRES_CLOUD")
                    if (images.size >= MAX_CHAT_IMAGES) error("ATTACHMENT_TOO_LARGE")
                    val page = renderAttachedPdfPages(uri, attachment.name, cancellation, attachment.pdfPage).singleOrNull()
                        ?: error("ATTACHMENT_READ_FAILED")
                    images += page.copy(sourceId = attachment.sourceId)
                }
                attachment.mimeType.startsWith("image/", true) -> {
                    if (!useRemote) error("ATTACH_IMAGE_REQUIRES_CLOUD")
                    if (images.size >= MAX_CHAT_IMAGES) error("ATTACHMENT_TOO_LARGE")
                    val bytes = readChatAttachment(uri, MAX_CHAT_FILE_BYTES.coerceAtMost(MAX_CHAT_TOTAL_BYTES - usedBytes))
                    usedBytes += bytes.size
                    images += RemoteChatImage(attachment.name, "image/jpeg", toChatJpeg(bytes), attachment.sourceId)
                }
                attachment.mimeType.equals("application/pdf", true) || attachment.name.endsWith(".pdf", true) -> {
                    val sourceBytes = readChatAttachment(uri, MAX_CHAT_FILE_BYTES.coerceAtMost(MAX_CHAT_TOTAL_BYTES - usedBytes))
                    usedBytes += sourceBytes.size
                    val extraction = kotlinx.coroutines.runBlocking { LocalDocumentText.extract(app, uri, "application/pdf", attachment.name) }
                    val pages = (extraction as? DocumentTextExtraction.Success)?.pages.orEmpty()
                    val pageText = pages.joinToString("\n") { "Page ${it.pageIndex + 1}: ${it.text}" }.take((MAX_CHAT_TEXT_CHARS - usedText).coerceAtLeast(0))
                    if (pageText.isNotBlank()) {
                        text.append("Attached PDF (").append(attachment.name.take(160)).append("):\n").append(pageText).append("\n")
                        usedText += pageText.length
                    }
                    val pdfImages = if (useRemote && images.size < MAX_CHAT_IMAGES) renderAttachedPdfPages(uri, attachment.name, cancellation) else emptyList()
                    images += pdfImages.take((MAX_CHAT_IMAGES - images.size).coerceAtLeast(0))
                    if (pageText.isBlank() && pdfImages.isEmpty()) error("ATTACHMENT_UNSUPPORTED")
                }
                attachment.mimeType.startsWith("text/", true) || attachment.name.endsWith(".md", true) || attachment.name.endsWith(".csv", true) || attachment.name.endsWith(".json", true) -> {
                    val remaining = MAX_CHAT_TEXT_CHARS - usedText
                    if (remaining <= 0) return@forEach
                    val bytes = readChatAttachment(uri, MAX_CHAT_FILE_BYTES.coerceAtMost(MAX_CHAT_TOTAL_BYTES - usedBytes))
                    usedBytes += bytes.size
                    val content = bytes.toString(Charsets.UTF_8).take(remaining)
                    text.append("Attached file (").append(attachment.name.take(160)).append("):\n").append(content).append("\n")
                    usedText += content.length
                }
                else -> error("ATTACHMENT_UNSUPPORTED")
            }
        }
        return PreparedChatAttachments(text.toString().take(MAX_CHAT_TEXT_CHARS), images.take(MAX_CHAT_IMAGES))
    }

    private fun readChatAttachment(uri: Uri, maxBytes: Long): ByteArray {
        require(maxBytes > 0) { "ATTACHMENT_TOO_LARGE" }
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(32 * 1024)
        app.contentResolver.openInputStream(uri)?.use { input ->
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size().toLong() + count > maxBytes) error("ATTACHMENT_TOO_LARGE")
                output.write(buffer, 0, count)
            }
        } ?: error("ATTACHMENT_READ_FAILED")
        return output.toByteArray()
    }

    private fun toChatJpeg(input: ByteArray): ByteArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(input, 0, input.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("ATTACHMENT_READ_FAILED")
        val options = BitmapFactory.Options().apply { inSampleSize = 1 }
        while (bounds.outWidth / options.inSampleSize > 1600 || bounds.outHeight / options.inSampleSize > 1600) options.inSampleSize *= 2
        val bitmap = BitmapFactory.decodeByteArray(input, 0, input.size, options) ?: error("ATTACHMENT_READ_FAILED")
        return try {
            ByteArrayOutputStream().use { output ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 82, output) || output.size() > MAX_CHAT_IMAGE_BYTES) error("ATTACHMENT_TOO_LARGE")
                output.toByteArray()
            }
        } finally { bitmap.recycle() }
    }

    private fun renderAttachedPdfPages(uri: Uri, name: String, cancellation: AtomicBoolean, pageNumber: Int? = null): List<RemoteChatImage> {
        val temporary = File.createTempFile("lesson-chat-", ".pdf", app.cacheDir)
        try {
            app.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var total = 0L
                    while (true) {
                        if (cancellation.get()) throw CancellationException()
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_CHAT_FILE_BYTES) error("ATTACHMENT_TOO_LARGE")
                        output.write(buffer, 0, count)
                    }
                }
            } ?: error("ATTACHMENT_READ_FAILED")
            val descriptor = ParcelFileDescriptor.open(temporary, ParcelFileDescriptor.MODE_READ_ONLY)
            return try {
                PdfRenderer(descriptor).use { pdf ->
                    val indices = if (pageNumber != null) {
                        if (pageNumber !in 1..pdf.pageCount) error("ATTACHMENT_READ_FAILED")
                        listOf(pageNumber - 1)
                    } else (0 until minOf(pdf.pageCount, 2)).toList()
                    indices.mapNotNull { index ->
                        if (cancellation.get()) throw CancellationException()
                        pdf.openPage(index).use { page ->
                            val scale = minOf(1200f / page.width, 1600f / page.height, 1f)
                            val bitmap = Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                            try {
                                bitmap.eraseColor(android.graphics.Color.WHITE)
                                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val jpeg = ByteArrayOutputStream().use { output -> bitmap.compress(Bitmap.CompressFormat.JPEG, 78, output); output.toByteArray() }
                                jpeg.takeIf { it.size <= MAX_CHAT_IMAGE_BYTES }?.let { RemoteChatImage("$name · page ${index + 1}", "image/jpeg", it) }
                            } finally { bitmap.recycle() }
                        }
                    }
                }
            } finally { runCatching { descriptor.close() } }
        } finally { temporary.delete() }
    }

    private fun renderRelevantBookPages(snippets: List<StudySnippet>, cancellation: AtomicBoolean): List<RemoteBookPageImage> {
        val pages = snippets.filter { it.bookId != null && it.pageNumber != null }.distinctBy { it.bookId to it.pageNumber }.take(2)
        if (pages.isEmpty()) return emptyList()
        val output = mutableListOf<RemoteBookPageImage>()
        for ((bookId, bookPages) in pages.groupBy { it.bookId }) {
            if (cancellation.get()) throw CancellationException()
            val book = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) { database.dao().book(bookId!!) } ?: continue
            if (!book.mimeType.contains("pdf", true) && !book.title.endsWith(".pdf", true)) continue
            val temporary = File.createTempFile("lesson-ai-page-", ".pdf", app.cacheDir)
            try {
                app.contentResolver.openInputStream(Uri.parse(book.uri))?.use { input ->
                    FileOutputStream(temporary).use { sink ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            if (cancellation.get()) throw CancellationException()
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > 32L * 1024 * 1024) error("Textbook PDF exceeds visual page limit")
                            sink.write(buffer, 0, count)
                        }
                    }
                } ?: continue
                val descriptor = ParcelFileDescriptor.open(temporary, ParcelFileDescriptor.MODE_READ_ONLY)
                try {
                    PdfRenderer(descriptor).use { pdf ->
                        bookPages.forEach { source ->
                        if (cancellation.get()) throw CancellationException()
                        val pageIndex = source.pageNumber!! - 1
                        if (pageIndex < pdf.pageCount) pdf.openPage(pageIndex).use { page ->
                            val scale = minOf(1024f / page.width, 1600f / page.height, 1f)
                            val bitmap = Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                            try {
                                bitmap.eraseColor(android.graphics.Color.WHITE)
                                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val bytes = ByteArrayOutputStream().use { stream -> bitmap.compress(Bitmap.CompressFormat.JPEG, 78, stream); stream.toByteArray() }
                                if (bytes.size <= 900_000) output += RemoteBookPageImage(source.title, pageIndex + 1, bytes)
                            } finally { bitmap.recycle() }
                        }
                        }
                    }
                } finally { runCatching { descriptor.close() } }
            } catch (cancelledError: CancellationException) {
                throw cancelledError
            } catch (_: Exception) {
                // Keep text RAG available if this PDF cannot be rendered by the document provider.
            } finally { temporary.delete() }
        }
        return output
    }

    @Synchronized fun removeModel() {
        if (mutable.value.busy) return
        mutable.update { it.copy(busy = true, problem = null) }
        worker.execute {
            if (model.delete() || !model.exists()) {
                metadata.edit().clear().commit()
                mutable.value = AiState(studySession = mutable.value.studySession, studyHistory = mutable.value.studyHistory)
            } else mutable.update { it.copy(busy = false, problem = AiProblem.IMPORT) }
        }
    }

    override fun onCleared() {
        cancel()
        // shutdown, not shutdownNow: native resources close after cancellation settles.
        mutable.value.studySession?.key?.let { flushStudySession(it) }
        worker.shutdown()
        cancellationWorker.shutdown()
        sessionSaveWorker.shutdown()
        super.onCleared()
    }

    companion object {
        const val MIN_MODEL_BYTES = 32L * 1024 * 1024
        const val MAX_MODEL_BYTES = 4L * 1024 * 1024 * 1024
        private const val MAX_CHAT_ATTACHMENTS = 5
        private const val MAX_CHAT_IMAGES = 4
        private const val MAX_CHAT_FILE_BYTES = 8L * 1024 * 1024
        private const val MAX_CHAT_TOTAL_BYTES = 20L * 1024 * 1024
        private const val MAX_CHAT_IMAGE_BYTES = 1_400_000
        private const val MAX_CHAT_TEXT_CHARS = 18_000
        private val REQUEST_ERRORS = setOf("PROMPT_TOO_LONG", "CONTEXT_SOURCE_UNAVAILABLE", "INVALID_STRUCTURED_RESULT",
            "ATTACHMENT_TOO_LARGE", "ATTACHMENT_UNSUPPORTED", "ATTACHMENT_READ_FAILED", "ATTACH_IMAGE_REQUIRES_CLOUD")
    }
}

private data class PreparedChatAttachments(val text: String = "", val images: List<RemoteChatImage> = emptyList())

private data class PendingAiRequest(
    val prompt: String, val gpu: Boolean, val useNotes: Boolean, val useTextbooks: Boolean,
    val lessonContext: String?, val subjectId: Long?, val allowRemote: Boolean, val includeVisualBookPages: Boolean,
    val attachments: List<AiChatAttachment> = emptyList(),
    val webSearchLanguage: String?,
    val context: AiStudyContext?,
    val mode: AiMode,
    val selectedMaterials: List<AiSourceMaterial>,
    val proposalTargets: Set<AiProposalTarget>,
    val chatHistory: List<ChatTurn>,
    val chatRemoteProfile: String?,
    val requireRemote: Boolean,
    val studentAnswer: String?,
    val studySessionKey: String?,
    val saveStructured: (suspend (AiStructuredResult) -> Unit)?,
    val saveAnswer: (suspend (String) -> Unit)?,
)
