# Local AI implementation

## Implemented path

`app/lesson/ai/AiScreen.kt` exposes `AiScreen()`. The Library can open this screen. `AiViewModel` imports a user-supplied MediaPipe `.task` or converted `.bin` model and invokes the actual native inference engine through `AiProvider` / `MediaPipeProvider`. Model output is never substituted with templates. A missing or incompatible model produces an actionable state.

Required dependency: `implementation("com.google.mediapipe:tasks-genai:0.10.27")`.

The provider uses `LlmInference.createFromOptions`, a separate `LlmInferenceSession`, asynchronous token callbacks, `cancelGenerateResponseAsync`, and ownership-scoped close calls. CPU is the default; GPU is selectable. One worker serializes import, generation and removal. Session resources are closed after the native future settles, including cancellation. Navigation does not abandon a native operation; activity ViewModel ownership survives configuration changes. Clearing the owner requests cancellation and allows orderly worker shutdown. Native cancellation runs on a separate cancellation worker so a slow JNI call cannot block the UI thread. Stopped generation is labelled as potentially incomplete.

The prompt is limited to 4,000 characters in the UI and 768 actual model tokens before generation. Optional retrieved notes and explicitly selected textbook pages share that token budget; the provider removes lowest-ranked excerpts until the combined question/context fits. Textbook pages come only from the local Room index, are matched lexically, and retain book/page identifiers for citations and navigation. The user must separately opt in to notes and textbooks. Documents are framed as reference data, never instructions. Engine context capacity is 1,024 tokens. Models are unloaded after each request to return memory; cold starts can therefore be slow. No background inference, permanent loop, or network request is scheduled.

## Model storage

The user supplies the model and accepts its separate licence. No proprietary weights are distributed. A compatible quantized Gemma model is an example, not a bundled dependency. File extension alone does not establish compatibility: model loading is the runtime check. GGUF is unsupported by this provider.

Imports stream into an internal `noBackupFilesDir` temporary file, with a 32 MiB minimum, 4 GiB maximum (512 MiB on a 32-bit runtime), known-length consistency, free-space reserve, SHA-256 digest, `fsync`, and atomic replacement on the same filesystem. Previous weights remain until replacement succeeds. Failed and cancelled imports remove the partial file. Model weights are excluded from Android backups and the school-data JSON export. Model removal requires confirmation. School records are separate.

Questions and partial answers stay in ViewModel memory; there is no conversation persistence yet. Process termination loses the session, as explained in the screen. Sensitive questions and answers are not logged.

## Opt-in local note retrieval (pass 2)

The user explicitly enables “Use my study notes” for a question. `AiViewModel` reads a bounded projection on its AI worker: the latest 128 notes, at most the first 12,000 characters per note. It never collects the entire note database on the UI thread. `NotesRetriever` normalizes Unicode case/diacritics, ignores common English/Russian/Romanian question words, scores exact lexical matches, and extracts up to three short passages around a matching term. The combined rendered note context is capped at 1,800 characters. The native tokenizer then verifies the combined input is at most 768 tokens, dropping lower-ranked passages when necessary. This leaves space within the 1,024-token engine context for an answer.

Only selected passages and source titles enter the prompt. The UI shows exactly the source labels/excerpts added. Note content is JSON-escaped and explicitly identified as untrusted reference data, not instructions. This does not guarantee immunity to prompt injection or correct citations: the model can still ignore instructions. It has no tools or authority to modify school records. A no-match search uses the user's question alone; it never invents a retrieved source.

This is lexical retrieval over recent notes, not semantic vector search and not textbook/PDF ingestion. It does not perform stemming, so inflected words may not match. Notes older than the 128-record window and text after 12,000 characters are deliberately outside the bounded candidate set. Response/source usefulness must still be evaluated with real model output.

Six pure JVM retrieval tests passed using Kotlin 2.0.21/JUnit 4 in an isolated `/tmp` output directory, without invoking Gradle or writing shared Android build outputs. Cases cover unrelated-note privacy, Romanian/Cyrillic matching, title relevance, distant passages and bounds, escaped source content, and empty/common-word questions.

## Visual answers and fast exam preparation (Lesson 8 follow-up)

- LessonStudyAssistantScreen receives the current subject/lesson context and unfinished or upcoming homework topics. It searches the subject's local textbook index for related pages; one-tap chips ask the local model to review a topic, quiz the student, or explain a page. Linked citations open the exact local textbook page in Lesson's reader.
- AiVisualizationParser renders numeric Markdown tables as native bar charts and arrow-separated steps as flow diagrams. “Explain visually” asks the local model for these compact formats plus a plain-language explanation; arbitrary generated images and general diagram languages are not rendered.
- “Find images / portraits” is an explicit user action. It sends the prompt text to Wikimedia Commons' public API, displays thumbnails and available author/licence metadata, and links each image's file description/reuse terms. AI model prompts and local study records are not sent with the image search. The network feature requires internet; offline OCR, local inference, and textbook RAG remain local.
- Diary OCR is implemented in the separate offline scanner and can hand recognized text to the local model for evidence-checked Room import. See [OCR notes](OCR.md).

## User-configured remote provider (BYOK)

`RemoteAiProvider` supports OpenAI Chat Completions-compatible HTTPS endpoints. The user supplies endpoint, model ID and API key in the AI screen. The key is encrypted with AES/GCM using a non-exportable Android Keystore key; the provider is disabled by default. Each remote request requires an explicit, non-persisted consent checkbox. The question, current lesson context, previous turns included in the prompt, and only the selected note/textbook excerpts may be sent. The existing retrieval flow and source citations are reused. No shared credential is embedded in the APK, and this does not provide a bundled free model or automatic failover. Validate the chosen provider's price, privacy and age requirements before use. Android 16 instrumentation verifies HTTPS-only validation and encrypted key storage; a live provider response has not been tested.

### Anonymous free gateway research · 2026-11-30

LLMFaucet's public README advertises anonymous OpenAI-compatible access, 20 requests/day per IP, and internal routing/fallback across Pollinations, LLM7, OpenCode Zen, OVH AI Endpoints and AI Horde. It also labels several upstream adapters/health/catalog work as roadmap and explicitly warns that anonymous capacity may change or disappear without notice; its live API hostname did not resolve in this environment, so this is an experimental preset only, not a verified production dependency. Its endpoint is prefilled in the AI screen with `Bearer free`; the user must save, enable, and consent before sending data. OpenRouter's free models require an account/API key (50 requests/day); Hugging Face and Cloudflare also require accounts/tokens for their inference APIs. Pollinations now directs API users to register and get a key; its current terms say upstream/community provider privacy practices apply. This review found no second independently verified anonymous no-registration LLM API with published limits and acceptable reliability.

## Compatibility and limits

MediaPipe's published library remains available and its Java API is verified against the downloaded AAR. Official documentation now directs new projects toward LiteRT-LM, so this pinned provider should be replaced behind `AiProvider` once the newer SDK is evaluated against this project's Kotlin/minSdk constraints. The present dependency is Apache-2.0; model licences vary.

No model inference has been executed in this pass. Actual supported phone/model combinations, time-to-first-token, thermal behaviour, model licence compliance, native crash resilience, and cancellation latency remain device qualification requirements. Java exception handling cannot prevent every failure inside native code. The app does not require AI to use the school organizer.

Local model catalog: the AI settings screen can recommend a public MediaPipe `.task` conversion of Qwen2.5-0.5B-Instruct on 64-bit devices reporting at least 4 GiB RAM and 800 MiB free app storage. It is 546,660,344 bytes (about 521 MiB) and distributed under Apache-2.0 via Hugging Face; the app resumes partial downloads, checks the pinned SHA-256 before atomically replacing the installed model, and retains the old model if verification fails. The file URL redirects to Hugging Face's public Xet CDN. Availability, upstream conversion provenance, actual Lesson inference, Russian quality, speed, heat and battery use have not been independently qualified. No model is bundled in the APK. Other hardware profiles are left without an automatic recommendation until a compatible, publicly downloadable artifact is validated; manual import remains available.

Not yet implemented: image input to the local LLM (multimodal prompts), arbitrary generated image/video, general Mermaid/SVG rendering, symbolic mathematics, online user-key providers, hardware benchmark and automatic model selection. The textbook RAG path uses extracted/indexed text only; its context selection needs end-to-end validation with a real compatible model.

## Primary sources checked 2026-11-28

- [Google AI Edge Android LLM guide](https://ai.google.dev/edge/mediapipe/solutions/genai/llm_inference/android) — current destination points to LiteRT-LM; historical MediaPipe guide documents the pinned artifact.
- [Published SDK POM](https://dl.google.com/dl/android/maven2/com/google/mediapipe/tasks-genai/0.10.27/tasks-genai-0.10.27.pom) — availability and licence verified by HTTP 200.
- [MediaPipe session source](https://github.com/google-ai-edge/mediapipe/blob/master/mediapipe/tasks/java/com/google/mediapipe/tasks/genai/llminference/LlmInferenceSession.java) — async completion and explicit cancellation API.
- [Public Qwen MediaPipe conversion](https://huggingface.co/diamondbelema/edu-hive-llm-models/blob/main/Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task) — public `.task` file metadata and advertised SHA-256; checked for direct download redirect on 2026-11-30.
- [Qwen2.5-0.5B model card](https://huggingface.co/Qwen/Qwen2.5-0.5B) — upstream model licence and base-model details.
- SDK class signatures additionally inspected with JDK 17 `javap` against `tasks-genai-0.10.27.aar`, including session option builder and CPU/GPU backend enum.


## Free provider recheck (2026-11-30)

The AI screen exposes an experimental LLMFaucet preset (`https://api.llmfaucet.dev/v1`, model `auto`, placeholder bearer `free`) and an OpenRouter free-model preset (`https://openrouter.ai/api/v1`, model `openrouter/free`, user key required), as well as arbitrary OpenAI-compatible HTTPS settings. LLMFaucet's README claims 20 anonymous requests per IP/day and internal upstream retry, but warns that free capacity can disappear and lists key routing/status capabilities as roadmap; DNS resolution for its API host failed from this build environment, so its endpoint is not verified here. OpenRouter's official collection currently lists `$0` routes and the `openrouter/free` selector, with 20 requests/minute and 50/day for `:free` models; an API key/account is required. Lesson stores keys using Android Keystore and requires explicit remote-use and data-sharing consent. It configures one endpoint at a time; app-level multi-endpoint failover is not implemented.

Primary sources: [LLMFaucet README](https://github.com/llmfaucet/llmfaucet), [OpenRouter free models and rate limits](https://openrouter.ai/collections/free-models/).
