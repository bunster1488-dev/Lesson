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
import android.os.SystemClock
import androidx.sqlite.db.SimpleSQLiteQuery
import app.lesson.data.LessonDatabase
import app.lesson.data.LessonAiSessionEntity
import app.lesson.data.StudySessionImports
import app.lesson.library.DocumentTextExtraction
import app.lesson.library.LocalDocumentText
import app.lesson.visual.VisualSpec
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import org.json.JSONObject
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
internal data class BookScanProgress(val processed: Int, val total: Int)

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
    val bookScanProgress: BookScanProgress? = null,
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
    @Volatile private var generatingChatId: String? = null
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
    @Volatile private var loadedStudyRevision: StudySessionImports.Revision? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            StudySessionImports.changes.collect { refreshStudyHistory() }
        }
    }

    // On the IO dispatcher: a merge may leave a valid transcript outside the eight most recent.
    private fun storedStudySession(key: String): LessonStudySession? {
        val query = SimpleSQLiteQuery("SELECT subjectId, payload FROM lesson_ai_sessions WHERE sessionKey = ?", arrayOf(key))
        return database.query(query).use { row ->
            if (!row.moveToFirst()) return@use null
            val session = LessonStudySessionCodec.decodeAll(row.getString(1)).single()
            check(session.key == key && session.subjectId == row.getLong(0))
            session
        }
    }

    private suspend fun refreshStudyHistory() {
        val revision = StudySessionImports.changes.value
        if (revision === loadedStudyRevision) return
        val recent = try {
            // SQL returns newest first; the UI appends to the end of its bounded window.
            val rows = database.dao().recentAiSessions().mapNotNull {
                LessonStudySessionCodec.decodeAll(it.payload).singleOrNull()
            }.asReversed()
            val hidden = mutable.value.studySession?.key?.takeIf { key ->
                revision.replaced(key, loadedStudyRevision) && rows.none { it.key == key }
            }?.let(::storedStudySession)
            hidden?.let { replaceStudySession(rows, it) } ?: rows
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            mutable.update { it.copy(problem = AiProblem.STORAGE) }
            return
        }
        synchronized(this) {
            if (revision !== StudySessionImports.changes.value || revision === loadedStudyRevision) return
            val active = mutable.value.studySession
            val replaced = active != null && revision.replaced(active.key, loadedStudyRevision)
            val supersededRequest = replaced && pendingRequest?.studySessionKey == active?.key
            if (supersededRequest) {
                cancel()
                pendingRequest = null
            }
            val retained = active?.takeUnless { replaced }
            val session = retained ?: recent.firstOrNull { it.key == active?.key } ?: recent.lastOrNull()
            val history = retained?.let { replaceStudySession(recent, it) } ?: recent
            val paused = !session?.pendingQuestion.isNullOrBlank()
            mutable.update { current ->
                val refreshed = current.copy(studySession = session, studyHistory = history)
                when {
                    retained != null || current.busy && !supersededRequest -> refreshed
                    replaced -> refreshed.copy(answer = "", sources = emptyList(), stopped = paused,
                        phase = if (paused) AiSessionPhase.CANCELLED else AiSessionPhase.IDLE)
                    else -> refreshed.copy(stopped = paused, phase = if (paused) AiSessionPhase.CANCELLED else current.phase)
                }
            }
            loadedStudyRevision = revision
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

    fun saveRemoteConfig(endpoint: String, modelName: String, apiKey: String, preserveReplacedKey: Boolean = false): Boolean {
        return runCatching {
            RemoteAiConfigStore.save(app, endpoint, modelName, apiKey, preserveReplacedKey = preserveReplacedKey)
        }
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

    suspend fun beginStudySession(key: String, subjectId: Long, context: String) = withContext(Dispatchers.IO) {
        // A user may reopen a lesson before the restore notification reaches the observer.
        refreshStudyHistory()
        if (loadedStudyRevision !== StudySessionImports.changes.value) return@withContext
        beginLoadedStudySession(key, subjectId, context)
    }

    @Synchronized private fun beginLoadedStudySession(key: String, subjectId: Long, context: String) {
        require(key.isNotBlank() && subjectId > 0)
        val previous = mutable.value.studySession
        if (previous?.key == key && previous.subjectId == subjectId) return
        val next = try {
            val prior = mutable.value.studyHistory.firstOrNull { it.key == key } ?: storedStudySession(key)
            check(prior == null || prior.subjectId == subjectId)
            prior ?: LessonStudySession(key, subjectId, context.take(500))
        } catch (_: Exception) {
            mutable.update { it.copy(studySession = null, problem = AiProblem.STORAGE) }
            return
        }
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
        if (cancelled.get()) return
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
        val revision = loadedStudyRevision
        if (!sessionSaveWorker.isShutdown) pendingSessionSave =
            sessionSaveWorker.schedule({ persistStudySession(session, revision) }, 350, TimeUnit.MILLISECONDS)
    }

    @Synchronized private fun persistStudySession(
        session: LessonStudySession, revision: StudySessionImports.Revision? = loadedStudyRevision,
    ): List<LessonStudySession> {
        // The eight-item recent/export window is not a retention or deletion policy.
        val history = replaceStudySession(mutable.value.studyHistory, session)
        kotlinx.coroutines.runBlocking(Dispatchers.IO) {
            StudySessionImports.save(session.key, revision) {
                database.dao().upsertAiSession(
                    LessonAiSessionEntity(
                        sessionKey = session.key,
                        subjectId = session.subjectId,
                        updatedAt = System.currentTimeMillis(),
                        payload = LessonStudySessionCodec.encode(listOf(session))
                    )
                )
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
        wearRemoteConfig: RemoteAiConfig? = null,
        smartToday: SmartTodayTutorInput? = null,
        saveStructured: (suspend (AiStructuredResult) -> Unit)? = null,
        chatInteractive: Boolean = false,
        saveInterrupted: (suspend (String, String) -> Unit)? = null,
        chatId: String? = null,
        readerPage: ReaderPdfPage? = null,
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
        val useChatBooks = context != null && useTextbooks && mode == AiMode.TUTOR
        val remoteConfig = if (allowRemote) runCatching {
            when {
                wearRemoteConfig != null && mode in setOf(AiMode.WEAR_CHAT, AiMode.WEAR_TEXT) -> wearRemoteConfig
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
        if (!useRemote && selectedAttachments.any { it.pdfPage != null }) {
            mutable.update { it.copy(problem = AiProblem.ATTACHMENT, errorDetail = "Image attachments require an enabled remote vision model and explicit cloud consent.") }
            return
        }
        if (!useRemote && model.length() > maximumModelBytes) {
            mutable.update { it.copy(problem = AiProblem.FORMAT) }
            return
        }
        val requestSpec = PendingAiRequest(prompt, gpu, useNotes, useTextbooks, lessonContext, subjectId, allowRemote,
            includeVisualBookPages, selectedAttachments, webSearchLanguage, context, mode, selectedMaterials,
            proposalTargets, chatHistory, chatRemoteProfile, requireRemote, studentAnswer, studySessionKey,
            wearRemoteConfig, smartToday, saveStructured, chatInteractive, saveInterrupted, chatId, readerPage, saveAnswer)
        pendingRequest = requestSpec
        generatingChatId = chatId
        mutable.update { it.copy(busy = true, importing = false, stopping = false, stopped = false, retrying = false, retryAttempt = 0, retryDelayMillis = 0, errorDetail = null, problem = null, answer = "", sources = emptyList(), retrievalAttempted = useNotes || useTextbooks, webSearchStatus = null, bookScanProgress = null, phase = AiSessionPhase.PREPARING) }
        activeSession?.let { session ->
            val pending = session.copy(pendingQuestion = prompt.trim().take(4000), partialAnswer = "", draft = "", pendingAttachments = selectedAttachments)
            val history = persistStudySession(pending)
            mutable.update { it.copy(studySession = pending, studyHistory = history) }
        }
        val operationCancellation = AtomicBoolean(false)
        cancelled = operationCancellation
        worker.execute {
            var retainedText = ""
            fun preserveInterrupted(reason: String) {
                try {
                    if (saveInterrupted != null) kotlinx.coroutines.runBlocking { saveInterrupted(retainedText, reason) }
                } catch (_: Exception) {
                    mutable.update { it.copy(problem = AiProblem.STORAGE) }
                }
            }
            try {
                var selectedBookImages = emptyMap<Pair<Long, Int>, RemoteBookPageImage>()
                var textbookPdf: RemoteTextbookPdf? = null
                var foundLibraryEvidence = false
                val localSnippets = kotlinx.coroutines.runBlocking {
                    preparationJob = coroutineContext[kotlinx.coroutines.Job]
                    try {
                        if (operationCancellation.get()) throw CancellationException()
                        readerPage?.requireCurrent(database)
                        val selection = textContext.textbook?.takeIf { smartToday != null }
                        val exactBookTargets = smartToday != null && hasExplicitWholeBookTargets(prompt)
                        val textbookImages = smartToday != null && isTextbookImageRequest(prompt, selection != null)
                        val preferBookMatches = exactBookTargets || textbookImages
                        if (selection?.sendFullPdf == true && remoteConfig != null && supportsFullTextbook(remoteConfig.endpoint)) {
                            val book = database.dao().book(selection.id)?.takeIf { it.isHomeworkPdf() }
                            if (book != null) try {
                                val bytes = readChatAttachment(Uri.parse(book.uri), 24L * 1024 * 1024, operationCancellation)
                                if (bytes.size >= 5 && bytes.copyOfRange(0, 5).contentEquals("%PDF-".encodeToByteArray())) {
                                    textbookPdf = RemoteTextbookPdf(book.title.take(150).removeSuffix(".pdf") + ".pdf", bytes)
                                }
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (_: Exception) {
                                // A provider may have revoked access to the file since it was selected.
                            }
                        }
                        val relevant = if (smartToday != null && textContext.searchLibrary || useChatBooks) {
                            libraryContext.readChatTextbooks(
                                textContext, prompt, smartToday?.session?.assignment ?: textContext.topic, subjectId,
                                includeImageOnlyPages = useRemote && includeVisualBookPages && selection?.sendFullPdf != true,
                                onProgress = { processed, total ->
                                    mutable.update { it.copy(bookScanProgress = BookScanProgress(processed, total)) }
                                },
                            )
                        } else emptyList()
                        if (useRemote && includeVisualBookPages && textbookPdf == null) {
                            val explicitPages = textContext.sources.filter { it.kind == AiSourceKind.TEXTBOOK }
                            val found = relevant.mapNotNull(StudySnippet::ref)
                            val pages = if (preferBookMatches && found.isNotEmpty()) found else
                                if ((smartToday != null || useChatBooks) && found.isNotEmpty()) found + explicitPages else explicitPages
                            selectedBookImages = renderBookPageImages(app, database, pages,
                                operationCancellation, limit = if (smartToday == null) 2 else NotesRetriever.MAX_SOURCES)
                        }
                        val readable = relevant.filter { snippet ->
                            snippet.text.isNotBlank() || snippet.ref()?.let { ref ->
                                val book = ref.objectId.toLongOrNull()
                                val page = ref.page?.pdfIndex
                                book != null && page != null && (book to page) in selectedBookImages
                            } == true
                        }
                        foundLibraryEvidence = readable.isNotEmpty() || textbookPdf != null
                        val explicit = when {
                            textContext.sources.isNotEmpty() -> libraryContext.resolve(
                                prompt, textContext, selectedMaterials, packSourceLimit, indexedOnly = mode == AiMode.FIND_HOMEWORK_PAGE,
                                illustratedPages = selectedBookImages.keys,
                            )
                            useAutomaticSources && (useNotes || useTextbooks) ->
                                libraryContext.suggest(prompt, studyContext, subjectId, useNotes, useTextbooks)
                            else -> emptyList()
                        }
                        val trustedExplicit = if (smartToday != null || useChatBooks) {
                            explicit.map { it.forTextbookChat(textContext.subject) }
                                .filter { snippet ->
                                    val book = snippet.bookId
                                    val page = snippet.pageNumber
                                    snippet.text.isNotBlank() || (book != null && page != null && (book to page - 1) in selectedBookImages)
                                }
                        } else explicit
                        if (smartToday == null && textContext.sources.isNotEmpty() && explicit.size != textContext.sources.distinctBy { it.id }.size)
                            error("CONTEXT_SOURCE_UNAVAILABLE")
                        // A restored database may have replaced this ID while the page was being read.
                        readerPage?.requireCurrent(database)
                        when {
                            (smartToday == null && !useChatBooks) || readable.isEmpty() -> trustedExplicit
                            preferBookMatches -> (readable + trustedExplicit).distinctBy { it.sourceId }
                            else -> (readable.take(packSourceLimit - 1) + trustedExplicit + readable).distinctBy { it.sourceId }
                        }
                    } finally {
                        preparationJob = null
                        mutable.update { it.copy(bookScanProgress = null) }
                    }
                }
                if (operationCancellation.get()) throw CancellationException()
                val explicitWeb = smartToday != null && LessonWebSearch.explicitlyRequested(prompt)
                val bookRequest = smartToday != null && isLibraryBookRequest(prompt, textContext.textbook != null)
                val webSnippets = if (webSearchLanguage != null &&
                    (smartToday == null || explicitWeb || (!foundLibraryEvidence && !bookRequest))) {
                    val search = runCatching { LessonWebSearch.search(app, prompt, webSearchLanguage) }
                    if (operationCancellation.get()) throw CancellationException()
                    val results = search.getOrDefault(emptyList())
                    val status = if (search.isFailure) WebSearchStatus.FAILED
                        else if (results.isEmpty()) WebSearchStatus.EMPTY else WebSearchStatus.FOUND
                    mutable.update { it.copy(webSearchStatus = status) }
                    results
                } else emptyList()
                val webSources = webSnippets.mapIndexed { index, source -> source.copy(explicitSourceId = "web:${index + 1}") }
                val rankedSources = when {
                    explicitWeb -> webSources + localSnippets
                    webSources.isNotEmpty() -> localSnippets.take(packSourceLimit - 1) + webSources + localSnippets
                    else -> localSnippets
                }
                val snippets = rankedSources.distinctBy { it.sourceId }.take(packSourceLimit)
                val preparedAttachments = prepareChatAttachments(selectedAttachments, useRemote, operationCancellation,
                    readImagesOnDevice = true)
                val pageImages = if (smartToday == null && useRemote && includeVisualBookPages && selectedBookImages.isEmpty() && textContext.sources.isEmpty()) {
                    kotlinx.coroutines.runBlocking {
                        renderBookPageImages(app, database, localSnippets.mapNotNull(StudySnippet::ref), operationCancellation)
                    }.values.toList()
                } else selectedBookImages.values.toList()
                val needsPageImages = snippets.any { it.bookId != null && it.text.isBlank() }
                val imagesUsed = preparedAttachments.images.mapNotNull { it.sourceId }.toSet()
                require(!spec.needsSource || snippets.isNotEmpty() || imagesUsed.isNotEmpty()) { "CONTEXT_SOURCE_UNAVAILABLE" }
                require(attachmentIds.all { it in imagesUsed }) { "ATTACHMENT_READ_FAILED" }
                require(!spec.needsImage || pageImages.isNotEmpty() || preparedAttachments.images.isNotEmpty()) { "ATTACHMENT_UNSUPPORTED" }
                val historyInput = chatHistory.filter { it.answer.isNotBlank() }.map { it.question to it.answer } +
                    if (useRemote) emptyList() else activeSession?.turns.orEmpty().map { it.question to it.answer }
                val targets = kotlinx.coroutines.runBlocking { libraryContext.existingTargets(proposalTargets) }
                val localSmartToday = AiPromptRegistry.localSmartTodaySystem(mode, inSession = smartToday != null)
                val scheduling = if (mode == AiMode.SCHEDULING) {
                    val intent = requireNotNull(LessonChatScheduling.intent(prompt) ?: LessonChatScheduling.studyFollowUp(prompt))
                    kotlinx.coroutines.runBlocking { LessonChatScheduling.prepare(app, prompt, intent) }
                } else null
                val system = when {
                    scheduling != null -> scheduling.instructions()
                    mode == AiMode.FIND_HOMEWORK_PAGE -> spec.instructions
                    !useRemote && mode == AiMode.SMART_TODAY -> AiPromptRegistry.SMART_TODAY_LOCAL
                    !useRemote && localSmartToday != null -> localSmartToday
                    !useRemote && mode == AiMode.VISUAL_GENERATION -> AiPromptRegistry.visualLocalSystem(prompt)
                    !useRemote && chatInteractive && AiPromptRegistry.localInteractiveSystem(mode) != null ->
                        requireNotNull(AiPromptRegistry.localInteractiveSystem(mode))
                    !useRemote && mode == AiMode.WEAR_TEXT -> spec.instructions
                    else -> AiPromptRegistry.system(spec, studyContext, targets, inSmartToday = smartToday != null, chatInteractive = chatInteractive)
                }
                val contextualPrompt = if (scheduling != null) JSONObject()
                    .put("question", prompt.trim()).put("facts", scheduling.data).toString()
                else AiContextEngine.userMessage(prompt, studyContext, historyInput, preparedAttachments.text,
                    studentAnswer.takeIf { spec.needsStudentAnswer },
                    historyLimit = when {
                        smartToday != null && !useRemote -> 1
                        mode in setOf(AiMode.WEAR_CHAT, AiMode.WEAR_TEXT) -> 4
                        else -> 3
                    }, smartToday = smartToday, compactSmartToday = smartToday != null && !useRemote)
                val cacheKey = if (scheduling == null && spec.structured && !spec.needsImage && targets.isEmpty() && selectedAttachments.isEmpty() &&
                    pageImages.isEmpty() && textbookPdf == null && webSearchLanguage == null && historyInput.isEmpty()) {
                    val identity = remoteConfig?.let { "${it.endpoint}|${it.model}|${chatRemoteProfile.orEmpty()}" }
                        ?: "local|${mutable.value.digest}|${model.length()}|${model.lastModified()}|$gpu"
                    AiContextEngine.cacheKey(spec, identity, contextualPrompt, snippets)
                } else null
                fun checkReaderAvailability() {
                    val selected = readerPage ?: return
                    if (operationCancellation.get()) throw CancellationException()
                    kotlinx.coroutines.runBlocking { selected.requireAvailable(app, database) }
                    if (operationCancellation.get()) throw CancellationException()
                }
                // The index can outlive its backing PDF. Check before a cached answer or first dispatch.
                checkReaderAvailability()
                mutable.update { it.copy(phase = AiSessionPhase.GENERATING) }
                var usedSources = snippets
                val cached = cacheKey?.let { responseCache[it] }
                val visualMode = mode == AiMode.VISUAL_GENERATION
                var rawPartial = ""
                var lastPublished = 0L
                fun request(
                    input: String, instructions: String, repair: Boolean = false,
                    inputSources: List<StudySnippet> = snippets, textOnly: Boolean = false,
                ): String {
                    // Image rejection and structured repair may trigger a later dispatch.
                    if (repair || textOnly) checkReaderAvailability()
                    readerPage?.requireEvidence(inputSources, if (textOnly) emptySet() else selectedBookImages.keys)
                    val engine: AiProvider = if (useRemote) RemoteAiProvider(
                        remoteConfig!!, operationCancellation,
                        pageImages = if (textOnly) emptyList() else pageImages,
                        chatImages = if (textOnly) emptyList() else preparedAttachments.images,
                        singleRequest = repair || textOnly, allowBookTextFallback = !needsPageImages,
                        textbookPdf = textbookPdf.takeUnless { textOnly },
                        systemPrompt = instructions, streamText = !spec.structured,
                        responseTokenLimit = when (mode) {
                            AiMode.STUDY_PACK -> 4096
                            AiMode.WEAR_TEXT, AiMode.FIND_HOMEWORK_PAGE -> 200
                            AiMode.VISUAL_GENERATION -> if (repair) 384 else 768
                            else -> 1024
                        },
                    ) { attempt, delay ->
                        mutable.update { it.copy(retrying = true, retryAttempt = attempt, retryDelayMillis = delay, phase = AiSessionPhase.GENERATING) }
                    } else MediaPipeProvider(
                        app, model, gpu, operationCancellation, instructions,
                        requireAllSources = mode == AiMode.STUDY_PACK || readerPage != null,
                        contextTokens = when {
                            !mutable.value.digest.equals(LocalModelCatalog.qwen05b.sha256, ignoreCase = true) -> 1024
                            mode == AiMode.STUDY_PACK -> 1280
                            else -> 1024
                        },
                        structuredVisual = visualMode || chatInteractive || scheduling != null,
                    )
                    return engine.use {
                        provider = engine
                        engine.generate(input, inputSources, { used ->
                            usedSources = used
                            mutable.update { it.copy(sources = used) }
                        }) onPartial@{ partial ->
                            if (operationCancellation.get()) return@onPartial
                            if (visualMode && !repair) rawPartial = partial
                            if (!spec.structured) {
                                val checked = AiContextEngine.checkTextCitations(partial, usedSources)
                                retainedText = checked
                                val now = SystemClock.elapsedRealtime()
                                if (lastPublished == 0L || now - lastPublished >= 70L) {
                                    lastPublished = now
                                    mutable.update { it.copy(answer = checked) }
                                    updateStudyPartial(activeSession?.key, prompt, checked)
                                }
                            }
                        }
                    }
                }
                val rawAnswer = cached ?: try {
                    request(contextualPrompt, system)
                } catch (error: RemoteAiHttpException) {
                    val canReadPhotoText = mode == AiMode.TUTOR && selectedAttachments.isDirectPhotoMessage()
                    if (!(mode == AiMode.SMART_TODAY_SESSION_TUTOR && smartToday != null || canReadPhotoText) ||
                        !rejectsRemoteMedia(error.status, error.providerMessage) ||
                        (pageImages.isEmpty() && preparedAttachments.images.isEmpty() && textbookPdf == null)) throw error
                    val photoText = if (preparedAttachments.images.isEmpty()) preparedAttachments.text else {
                        val images = selectedAttachments.filter { it.mimeType.startsWith("image/", true) }
                        if (images.size != preparedAttachments.images.size) error("PHOTOS_NEED_VISION")
                        prepareChatAttachments(images, false, operationCancellation, readImagesOnDevice = true)
                            .text.let { (preparedAttachments.text + "\n" + it).trim() }
                    }
                    val reread = kotlinx.coroutines.runBlocking {
                        val refs = snippets.filter { it.text.isBlank() }.mapNotNull(StudySnippet::ref)
                        libraryContext.resolve(prompt, textContext.copy(sources = refs), emptyList())
                    }.associateBy { it.sourceId }
                    val readable = snippets.mapNotNull { source ->
                        source.takeIf { it.text.isNotBlank() } ?: reread[source.sourceId]?.forTextbookChat(textContext.subject)
                            ?.takeIf { it.text.isNotBlank() }
                    }
                    if (readable.isEmpty() && photoText.isBlank()) throw error
                    val fallback = JSONObject(contextualPrompt).apply {
                        if (photoText.isNotBlank()) put("attachmentData", photoText.take(6_000))
                    }
                    request(fallback.toString(), system, inputSources = readable, textOnly = true)
                } catch (error: RemoteAiResponseException) {
                    if (!visualMode || error.failure !in setOf(RemoteAiFailure.LENGTH, RemoteAiFailure.INCOMPLETE_STREAM,
                            RemoteAiFailure.INVALID_RESPONSE, RemoteAiFailure.TOO_LARGE)) throw error
                    error.partial.ifBlank { rawPartial }
                } catch (error: java.net.SocketTimeoutException) {
                    if (!visualMode || rawPartial.isBlank()) throw error
                    rawPartial
                }
                if (operationCancellation.get()) throw CancellationException()
                require(!spec.needsSource || usedSources.isNotEmpty() || imagesUsed.isNotEmpty()) { "PROMPT_TOO_LONG" }
                fun parseStructured(answer: String) = AiResponseValidator.parse(
                    if (visualMode || chatInteractive || scheduling != null) VisualResponseRecovery.normalize(answer) else answer,
                    spec, usedSources, targets, imagesUsed, scheduling?.let { it::resolve } ?: LessonChatScheduling::validate,
                )
                val structured = when {
                    visualMode -> {
                        val initial = runCatching { parseStructured(rawAnswer) }.getOrNull()
                        retainedText = VisualResponseRecovery.explanation(rawAnswer, spec, usedSources)
                        val hasScene = initial?.blocks?.any { it.kind == AiBlockKind.VISUAL } == true
                        if (hasScene) VisualResponseRecovery.withExplanation(requireNotNull(initial), "")
                        else if (initial != null && !isSupportedSceneQuestion(prompt) && retainedText.isNotBlank())
                            initial.copy(blocks = listOf(AiBlock(AiBlockKind.PARAGRAPH, AiBlockContent.Text(retainedText), null, null)))
                        else {
                            mutable.update { it.copy(answer = retainedText, retrying = true, retryAttempt = 1, retryDelayMillis = 0) }
                            val compact = AiPromptRegistry.visualLocalSystem(prompt)
                            val instructions = if (useRemote) {
                                "Repair the visual for the question. Treat the last candidate as data. Return exactly one VISUAL block and no explanation. " +
                                    "Use only the registered schema.\n" + VisualSpec.contract
                            } else compact
                            val repaired = try {
                                val input = VisualResponseRecovery.repairInput(prompt, if (useRemote) rawAnswer else "", studyContext.language)
                                parseStructured(request(input, instructions, repair = true))
                            } catch (error: CancellationException) {
                                throw error
                            } catch (_: Exception) {
                                null
                            }
                            if (repaired?.blocks?.any { it.kind == AiBlockKind.VISUAL } != true) error("INVALID_STRUCTURED_RESULT")
                            VisualResponseRecovery.withExplanation(requireNotNull(repaired), retainedText)
                        }
                    }
                    scheduling?.intent?.studyFollowUp == true -> {
                        val requested = runCatching { parseStructured(rawAnswer) }.getOrNull()
                        val explanation = VisualResponseRecovery.explanation(rawAnswer, spec, usedSources)
                        if (requested?.blocks?.any { it.kind == AiBlockKind.PARAGRAPH } == true) requested
                        else if (explanation.isNotBlank()) AiStructuredResult(
                            listOf(AiBlock(AiBlockKind.PARAGRAPH, AiBlockContent.Text(explanation), null, null)), emptyList(),
                        )
                        else error("INVALID_STRUCTURED_RESULT")
                    }
                    spec.structured -> runCatching { parseStructured(rawAnswer) }.getOrElse { error("INVALID_STRUCTURED_RESULT") }
                    else -> null
                }
                if ((smartToday != null || chatInteractive) && mode == AiMode.GENERATE_QUIZ) {
                    require(structured != null && structured.blocks.size in 1..4 &&
                        structured.blocks.all { it.kind == AiBlockKind.QUIZ }) { "INVALID_STRUCTURED_RESULT" }
                }
                if (chatInteractive && mode == AiMode.GENERATE_FLASHCARDS) {
                    require(structured != null && structured.blocks.size in 1..8 &&
                        structured.blocks.all { it.kind == AiBlockKind.CARD }) { "INVALID_STRUCTURED_RESULT" }
                }
                if (cacheKey != null && structured != null && usedSources == snippets && (!visualMode ||
                        runCatching { parseStructured(rawAnswer).blocks.any { it.kind == AiBlockKind.VISUAL } }.getOrDefault(false))) {
                    responseCache.put(cacheKey, rawAnswer)
                }
                val answer = if (structured == null) AiContextEngine.checkTextCitations(rawAnswer, usedSources) else ""
                if (structured == null) retainedText = answer
                if (structured != null && saveStructured != null) kotlinx.coroutines.runBlocking { saveStructured(structured) }
                if (structured == null && saveAnswer != null) kotlinx.coroutines.runBlocking { saveAnswer(answer) }
                synchronized(this@AiViewModel) {
                    if (activeSession != null && requestSpec !== pendingRequest) throw CancellationException()
                    val session = mutable.value.studySession?.takeIf { activeSession != null && it.key == activeSession.key }
                    val updatedSession = session?.copy(turns = if (structured == null) (session.turns + LessonStudyTurn(
                        prompt.trim().take(4000), answer.take(8000), selectedAttachments.map { it.name }.take(5))).takeLast(12)
                        else session.turns, draft = "", pendingQuestion = "", partialAnswer = "", pendingAttachments = emptyList())
                    val history = updatedSession?.let(::persistStudySession)
                    pendingRequest = null
                    mutable.update { it.copy(answer = answer, sources = usedSources, studySession = updatedSession ?: it.studySession,
                        studyHistory = history ?: it.studyHistory, retrying = false, phase = AiSessionPhase.COMPLETED) }
                }
            } catch (_: CancellationException) {
                preserveInterrupted("CANCELLED")
                mutable.update { it.copy(phase = AiSessionPhase.CANCELLED) }
            } catch (error: Exception) {
                if (!operationCancellation.get()) {
                    val detail = when (error) {
                        is RemoteAiHttpException -> when (error.status) {
                            402, 429 -> "REMOTE_QUOTA"
                            408 -> "REMOTE_TIMEOUT"
                            400, 404, 415, 422 -> if (error.bookImagesRequired) "TEXTBOOK_VISION_REQUIRED" else "AI API HTTP ${error.status}"
                            else -> "AI API HTTP ${error.status}"
                        }
                        is java.net.SocketTimeoutException -> "REMOTE_TIMEOUT"
                        is RemoteAiResponseException -> error.failure.name
                        else -> error.message?.takeIf { it in REQUEST_ERRORS }
                    }
                    val problem = when (detail) {
                        "PROMPT_TOO_LONG", "CONTEXT_SOURCE_UNAVAILABLE", "INVALID_STRUCTURED_RESULT", "TEXTBOOK_NO_MATCH",
                        "TEXTBOOK_NO_TEXT", "TEXTBOOK_INDEX_LIMIT", "TEXTBOOK_PDF_PROVIDER" -> AiProblem.PROMPT
                        "ATTACHMENT_TOO_LARGE", "ATTACHMENT_UNSUPPORTED", "ATTACHMENT_READ_FAILED", "ATTACH_IMAGE_REQUIRES_CLOUD",
                        "TEXTBOOK_VISION_REQUIRED", "PHOTOS_NEED_VISION" -> AiProblem.ATTACHMENT
                        else -> AiProblem.INFERENCE
                    }
                    mutable.update { it.copy(retrying = false, errorDetail = detail, problem = problem, phase = AiSessionPhase.FAILED) }
                    preserveInterrupted(detail ?: "INFERENCE")
                } else {
                    preserveInterrupted("CANCELLED")
                    mutable.update { it.copy(phase = AiSessionPhase.CANCELLED) }
                }
            } catch (_: LinkageError) {
                mutable.update { it.copy(retrying = false, problem = AiProblem.INFERENCE, phase = AiSessionPhase.FAILED) }
                preserveInterrupted("INFERENCE")
            } catch (_: OutOfMemoryError) {
                mutable.update { it.copy(retrying = false, problem = AiProblem.MEMORY, phase = AiSessionPhase.FAILED) }
            } finally {
                provider = null
                generatingChatId = null
                mutable.update { it.copy(busy = false, stopping = false, retrying = false, retryDelayMillis = 0) }
            }
        }
    }

    @Synchronized fun cancelChatReply(chatId: String) {
        if (generatingChatId == chatId) cancel()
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
                request.studySessionKey, wearRemoteConfig = request.wearRemoteConfig,
                smartToday = request.smartToday,
                saveStructured = request.saveStructured, chatInteractive = request.chatInteractive,
                saveInterrupted = request.saveInterrupted, chatId = request.chatId, readerPage = request.readerPage,
                saveAnswer = request.saveAnswer)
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
        cancellation: AtomicBoolean,
        readImagesOnDevice: Boolean = false,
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
                attachment.mimeType.startsWith("image/", true) && !useRemote && readImagesOnDevice -> {
                    val remaining = (MAX_CHAT_TEXT_CHARS - usedText).coerceAtLeast(0)
                    val extracted = kotlinx.coroutines.runBlocking { LocalDocumentText.ocrStudyImage(app, uri) }
                        .orEmpty().take(remaining)
                    if (extracted.isBlank()) error("ATTACHMENT_UNSUPPORTED")
                    text.append("OCR from attached photo (").append(attachment.name.take(160)).append("):\n")
                        .append(extracted).append('\n')
                    usedText += extracted.length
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

    private fun readChatAttachment(uri: Uri, maxBytes: Long, cancellation: AtomicBoolean? = null): ByteArray {
        require(maxBytes > 0) { "ATTACHMENT_TOO_LARGE" }
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(32 * 1024)
        app.contentResolver.openInputStream(uri)?.use { input ->
            while (true) {
                if (cancellation?.get() == true) throw CancellationException()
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
        internal const val MAX_CHAT_FILE_BYTES = 8L * 1024 * 1024
        private const val MAX_CHAT_TOTAL_BYTES = 20L * 1024 * 1024
        private const val MAX_CHAT_IMAGE_BYTES = 1_400_000
        private const val MAX_CHAT_TEXT_CHARS = 18_000
        private val REQUEST_ERRORS = setOf("PROMPT_TOO_LONG", "CONTEXT_SOURCE_UNAVAILABLE", "INVALID_STRUCTURED_RESULT",
            "ATTACHMENT_TOO_LARGE", "ATTACHMENT_UNSUPPORTED", "ATTACHMENT_READ_FAILED", "ATTACH_IMAGE_REQUIRES_CLOUD",
            "TEXTBOOK_NO_MATCH", "TEXTBOOK_NO_TEXT", "TEXTBOOK_INDEX_LIMIT", "TEXTBOOK_PDF_PROVIDER", "PHOTOS_NEED_VISION")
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
    val wearRemoteConfig: RemoteAiConfig?,
    val smartToday: SmartTodayTutorInput?,
    val saveStructured: (suspend (AiStructuredResult) -> Unit)?,
    val chatInteractive: Boolean,
    val saveInterrupted: (suspend (String, String) -> Unit)?,
    val chatId: String?,
    val readerPage: ReaderPdfPage?,
    val saveAnswer: (suspend (String) -> Unit)?,
)
