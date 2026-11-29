package app.lesson.ai

import android.app.ActivityManager
import android.app.Application
import android.net.Uri
import android.os.Process
import androidx.sqlite.db.SimpleSQLiteQuery
import app.lesson.data.LessonDatabase
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

internal enum class AiProblem { IMPORT, STORAGE, FORMAT, INFERENCE, PROMPT, MEMORY }
internal data class AiState(
    val modelName: String = "",
    val modelBytes: Long = 0,
    val digest: String = "",
    val busy: Boolean = false,
    val importing: Boolean = false,
    val stopping: Boolean = false,
    val stopped: Boolean = false,
    val copiedBytes: Long = 0,
    val answer: String = "",
    val problem: AiProblem? = null,
    val sources: List<StudySnippet> = emptyList(),
    val retrievalAttempted: Boolean = false
)

internal class AiViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.applicationContext
    private val directory = File(app.noBackupFilesDir, "local-ai").apply { mkdirs() }
    private val model = File(directory, "model.task")
    private val metadata = app.getSharedPreferences("local-ai-metadata", 0)
    private val worker = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "Lesson-local-AI") }
    private val cancellationWorker = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "Lesson-AI-cancel") }
    @Volatile private var cancelled = AtomicBoolean(false)
    val maximumModelBytes: Long = if (Process.is64Bit()) MAX_MODEL_BYTES else 512L * 1024 * 1024
    @Volatile private var provider: AiProvider? = null
    private val mutable = MutableStateFlow(AiState(
        modelName = if (model.isFile) metadata.getString("name", "model.task").orEmpty() else "",
        modelBytes = if (model.isFile) model.length() else 0,
        digest = if (model.isFile) metadata.getString("sha256", "").orEmpty() else ""
    ))
    val state: StateFlow<AiState> = mutable
    val memoryBytes: Long = ActivityManager.MemoryInfo().also {
        (app.getSystemService(Application.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it)
    }.totalMem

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

    @Synchronized fun generate(
        prompt: String,
        gpu: Boolean,
        useNotes: Boolean = false,
        useTextbooks: Boolean = false,
        lessonContext: String? = null,
        subjectId: Long? = null
    ) {
        if (mutable.value.busy || !model.isFile || prompt.isBlank()) return
        if (model.length() > maximumModelBytes) {
            mutable.update { it.copy(problem = AiProblem.FORMAT) }
            return
        }
        mutable.update { it.copy(busy = true, importing = false, stopping = false, stopped = false, problem = null, answer = "", sources = emptyList(), retrievalAttempted = useNotes || useTextbooks) }
        val operationCancellation = AtomicBoolean(false)
        cancelled = operationCancellation
        worker.execute {
            try {
                val snippets = if (useNotes || useTextbooks) kotlinx.coroutines.runBlocking {
                    retrieveSources(prompt, useNotes, useTextbooks, subjectId, operationCancellation)
                } else emptyList()
                if (operationCancellation.get()) throw CancellationException()
                val contextualPrompt = buildString {
                    lessonContext?.take(500)?.takeIf(String::isNotBlank)?.let {
                        append("Current lesson context (reference only):\n").append(it).append("\n")
                    }
                    append("Student question:\n").append(prompt.trim())
                }
                MediaPipeProvider(app, model, gpu, operationCancellation).use { engine ->
                    provider = engine
                    val answer = engine.generate(contextualPrompt, snippets, { used -> mutable.update { it.copy(sources = used) } }) { partial -> mutable.update { it.copy(answer = partial) } }
                    mutable.update { it.copy(answer = answer) }
                }
            } catch (_: CancellationException) {
                // Keep any partial response; the UI explicitly marks a stopped request.
            } catch (error: Exception) {
                if (!operationCancellation.get()) mutable.update { it.copy(problem = if (error.message == "PROMPT_TOO_LONG") AiProblem.PROMPT else AiProblem.INFERENCE) }
            } catch (_: LinkageError) {
                mutable.update { it.copy(problem = AiProblem.INFERENCE) }
            } catch (_: OutOfMemoryError) {
                mutable.update { it.copy(problem = AiProblem.MEMORY) }
            } finally {
                provider = null
                mutable.update { it.copy(busy = false, stopping = false) }
            }
        }
    }

    fun cancel() {
        if (!mutable.value.busy) return
        mutable.update { it.copy(stopping = true, stopped = !it.importing) }
        val activeCancellation = cancelled
        val activeProvider = provider
        activeCancellation.set(true)
        if (activeProvider != null && !cancellationWorker.isShutdown) {
            cancellationWorker.execute { activeProvider.cancel() }
        }
    }

    private suspend fun retrieveSources(
        question: String,
        useNotes: Boolean,
        useTextbooks: Boolean,
        subjectId: Long?,
        operationCancellation: AtomicBoolean
    ): List<StudySnippet> {
        val notes = mutableListOf<StudyNote>()
        val database = LessonDatabase.get(app)
        if (useNotes) {
            val query = SimpleSQLiteQuery("SELECT id, title, substr(text, 1, ${NotesRetriever.MAX_NOTE_CHARS}) FROM notes ORDER BY updatedAt DESC, id DESC LIMIT ${NotesRetriever.MAX_NOTES}")
            database.query(query).use { cursor ->
                while (cursor.moveToNext()) {
                    if (operationCancellation.get()) throw CancellationException()
                    notes += StudyNote(cursor.getLong(0), cursor.getString(1), cursor.getString(2))
                }
            }
        }
        if (useTextbooks) {
            database.dao().indexedBookTextPages(NotesRetriever.MAX_NOTES, NotesRetriever.MAX_NOTE_CHARS, subjectId).forEach { page ->
                if (operationCancellation.get()) throw CancellationException()
                notes += StudyNote(page.bookId, page.title, page.text, page.bookId, page.pageNumber)
            }
        }
        return NotesRetriever.select(question, notes)
    }

    @Synchronized fun removeModel() {
        if (mutable.value.busy) return
        mutable.update { it.copy(busy = true, problem = null) }
        worker.execute {
            if (model.delete() || !model.exists()) {
                metadata.edit().clear().commit()
                mutable.value = AiState()
            } else mutable.update { it.copy(busy = false, problem = AiProblem.IMPORT) }
        }
    }

    override fun onCleared() {
        cancel()
        // shutdown, not shutdownNow: native resources close after cancellation settles.
        worker.shutdown()
        cancellationWorker.shutdown()
        super.onCleared()
    }

    companion object {
        const val MIN_MODEL_BYTES = 32L * 1024 * 1024
        const val MAX_MODEL_BYTES = 4L * 1024 * 1024 * 1024
    }
}
