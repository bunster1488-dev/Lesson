package app.lesson.ai

import android.content.Context
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

/** A provider produces actual model output. A missing model is an error, never synthetic content. */
internal interface AiProvider : AutoCloseable {
    fun generate(prompt: String, snippets: List<StudySnippet>, onContext: (List<StudySnippet>) -> Unit, onPartial: (String) -> Unit): String
    fun cancel()
}

/** Owned by one worker. Native resources are closed only after generation settles. */
internal class MediaPipeProvider(
    context: Context,
    model: File,
    gpu: Boolean,
    private val cancelled: AtomicBoolean
) : AiProvider {
    private val engine = LlmInference.createFromOptions(context.applicationContext,
        LlmInference.LlmInferenceOptions.builder()
            .setModelPath(model.absolutePath)
            .setMaxTokens(1024)
            .setPreferredBackend(if (gpu) LlmInference.Backend.GPU else LlmInference.Backend.CPU)
            .build())
    private val sessionLock = Any()
    private var session: LlmInferenceSession? = null

    override fun generate(prompt: String, snippets: List<StudySnippet>, onContext: (List<StudySnippet>) -> Unit, onPartial: (String) -> Unit): String {
        if (cancelled.get()) throw CancellationException()
        require(engine.sizeInTokens(prompt) <= 768) { "PROMPT_TOO_LONG" }
        var selected = snippets.take(NotesRetriever.MAX_SOURCES)
        var fullPrompt = NotesRetriever.prompt(prompt, selected)
        while (selected.isNotEmpty() && engine.sizeInTokens(fullPrompt) > 768) {
            selected = selected.dropLast(1)
            fullPrompt = NotesRetriever.prompt(prompt, selected)
        }
        onContext(selected)
        val current = LlmInferenceSession.createFromOptions(engine,
            LlmInferenceSession.LlmInferenceSessionOptions.builder()
                .setTopK(40).setTemperature(0.7f).build())
        try {
            if (cancelled.get()) throw CancellationException()
            current.addQueryChunk(fullPrompt)
            val answer = StringBuilder()
            val future = current.generateResponseAsync { part, _ ->
                if (!cancelled.get()) synchronized(answer) {
                    answer.append(part)
                    onPartial(answer.toString())
                }
            }
            synchronized(sessionLock) {
                session = current
                if (cancelled.get()) current.cancelGenerateResponseAsync()
            }
            val result = future.get()
            if (cancelled.get()) throw CancellationException()
            return result
        } finally {
            synchronized(sessionLock) {
                session = null
                current.close()
            }
        }
    }

    override fun cancel() {
        cancelled.set(true)
        // The SDK's explicit cancellation API leaves cleanup on the owning worker.
        synchronized(sessionLock) { runCatching { session?.cancelGenerateResponseAsync() } }
    }

    override fun close() { engine.close() }
}
