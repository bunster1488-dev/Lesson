package app.lesson.system

import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import app.lesson.ai.AiBlockContent
import app.lesson.ai.AiMode
import app.lesson.ai.AiSessionPhase
import app.lesson.ai.AiStructuredResult
import app.lesson.ai.AiStudyContext
import app.lesson.ai.AiViewModel
import app.lesson.ai.ChatTurn
import app.lesson.ai.LessonChat
import app.lesson.ai.LessonChatStore
import app.lesson.ai.LessonMarkdownSyntax
import app.lesson.ai.RemoteAiConfig
import app.lesson.ai.RemoteAiConfigStore
import app.lesson.ai.SmartClockReading
import app.lesson.ai.SmartKind
import app.lesson.ai.SmartTimingStatus
import app.lesson.ai.SmartTodayData
import app.lesson.ai.SmartTodayRules
import app.lesson.ai.SmartTodayStore
import app.lesson.ai.StudyPackMode
import app.lesson.ai.StudyPackStore
import app.lesson.ai.StudyTimeChat
import app.lesson.ai.WebSearchStatus
import app.lesson.data.HomeworkEntity
import app.lesson.data.LessonDatabase
import app.lesson.data.hasDeadline
import app.lesson.ui.PreferencesStore
import app.lesson.ui.Words
import android.net.Uri
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

internal class WearChatContent(private val app: Context) {
    private val chatStore = LessonChatStore(app)
    private val db = LessonDatabase.get(app)
    private val aiStore = ViewModelStore()

    data class Quiz(val correct: Int, val choices: Int, val explanation: String, val language: String)
    sealed interface Result {
        data class Reply(
            val text: String, val kind: WearChatKind = WearChatKind.ANSWER, val options: List<String> = emptyList(),
            val cardBack: String? = null, val quiz: Quiz? = null, val turn: ChatTurn? = null,
            val webSource: WearChatWire.WebSource? = null,
            val textbookPage: Pair<String, Int>? = null,
        ) : Result {
            fun frame(id: String, selection: Long, threadId: String? = null) =
                WearChatWire.response(id, selection, text, kind, options, cardBack, threadId, webSource, textbookPage)
        }
        data class Status(val code: WearChatStatus) : Result
    }

    suspend fun words(): Words {
        val language = PreferencesStore(app).flow.first().language.takeUnless { it == "system" }
            ?: app.resources.configuration.locales[0].language
        return Words(language)
    }

    suspend fun ready(): Result.Reply = Result.Reply(words().t("Lesson is ready", "Lesson готов", "Lesson este gata"),
        WearChatKind.CONTEXT)

    data class Model(val id: String, val title: String, val remote: RemoteAiConfig? = null) {
        val openRouter: Boolean get() = remote?.let { Uri.parse(it.endpoint).host }?.equals("openrouter.ai", true) == true
    }

    data class ModelMenu(val models: List<Model>, val cloudAvailability: WearCloudAvailability)

    suspend fun modelMenu(w: Words, bandAllowed: Boolean, newChatsAllowed: Boolean): ModelMenu {
        val local = availableLocalModel(w)
        val cloud = cloudModels(w, bandAllowed && newChatsAllowed)
        val availability = WearCloudAvailability.resolve(
            RemoteAiConfigStore.hasSavedChatProvider(app), RemoteAiConfigStore.isEnabled(app),
            bandAllowed, newChatsAllowed, cloud.isNotEmpty(),
        )
        return ModelMenu(listOfNotNull(local) + cloud, availability)
    }

    suspend fun availableModels(w: Words, allowCloud: Boolean): List<Model> {
        return listOfNotNull(availableLocalModel(w)) + cloudModels(w, allowCloud)
    }

    private suspend fun availableLocalModel(w: Words): Model? {
        val ai = ai()
        ai.refreshChatProvider()
        return localModel(ai, w)
    }

    private fun localModel(ai: AiViewModel, w: Words): Model? {
        val state = ai.state.value
        if (state.modelBytes <= 0L) return null
        val local = w.t("On-device", "На телефоне", "Pe telefon")
        return Model(LOCAL, listOf(local, state.modelName).filter(String::isNotBlank).joinToString(" · "))
    }

    private fun cloudModels(w: Words, allowed: Boolean): List<Model> {
        if (!allowed || !RemoteAiConfigStore.isEnabled(app)) return emptyList()
        val default = runCatching { RemoteAiConfigStore.load(app) }.getOrNull()?.let { config ->
            val label = w.t("Cloud", "Облако", "Cloud")
            Model(modelId("default", config), "$label · ${config.model}", config)
        }
        val named = RemoteAiConfigStore.namedProviders(app).mapNotNull { profile ->
            RemoteAiConfigStore.loadNamed(app, profile.name)?.let { config ->
                Model(modelId(profile.name, config, named = true), "${profile.name} · ${config.model}", config)
            }
        }
        return listOfNotNull(default) + named
    }

    private suspend fun ai(): AiViewModel = withContext(Dispatchers.Main) {
        val factory = ViewModelProvider.AndroidViewModelFactory.getInstance(app as Application)
        ViewModelProvider(aiStore, factory)[AiViewModel::class.java]
    }

    suspend fun answer(request: WearChatIncoming.Request, chatId: String, admitted: WearChatPhone.Selection): Result {
        val words = words()
        val chat = chatStore.chats.first().firstOrNull { it.id == chatId }
        val reply = when (request.action) {
            WearChatAction.OPEN -> return ready()
            WearChatAction.CURRENT_LESSON -> currentLesson(words)
            WearChatAction.NEXT_HOMEWORK -> nextHomework(words)
            WearChatAction.PLAN_TODAY -> plan(words)
            WearChatAction.STUDY_PACK -> studyPack(chat) ?: generate(request, chat, words, admitted)
            WearChatAction.FLASHCARDS -> dueCard(chat, words) ?: generate(request, chat, words, admitted)
            else -> generate(request, chat, words, admitted)
        }
        return if (reply is Result.Reply && reply.turn == null) reply.copy(turn =
            ChatTurn("wear-${request.requestId}", localActionTitle(request.action, words), reply.historyText())) else reply
    }

    private fun Result.Reply.historyText() = listOf(text, options.joinToString(" · "), cardBack.orEmpty())
        .filter(String::isNotBlank).joinToString(" · ")

    private fun localActionTitle(action: WearChatAction, w: Words) = when (action) {
        WearChatAction.CURRENT_LESSON -> w.t("Current lesson", "Текущий урок", "Lecția curentă")
        WearChatAction.NEXT_HOMEWORK -> w.t("Next assignment", "Ближайшее задание", "Următoarea temă")
        WearChatAction.PLAN_TODAY -> w.t("Plan for today", "План на сегодня", "Planul de azi")
        WearChatAction.STUDY_PACK -> w.t("Study Pack", "Учебный набор", "Pachet de studiu")
        WearChatAction.FLASHCARDS -> w.t("Flashcards", "Карточки", "Fișe")
        else -> error("This action has no local reply")
    }

    private suspend fun currentLesson(w: Words): Result {
        val now = LocalTime.now()
        val minute = now.hour * 60 + now.minute
        val lesson = currentOrNextLesson(minute)
            ?: return Result.Reply(w.t("No more lessons today.", "На сегодня уроков больше нет.", "Astăzi nu mai sunt lecții."))
        val title = if (minute < lesson.getInt("start")) w.t("Next", "Далее", "Urmează") else w.t("Now", "Сейчас", "Acum")
        val name = lesson.getString("subject")
        val start = lesson.getInt("start").clock()
        val end = lesson.getInt("end").clock()
        return Result.Reply("$title · $name · $start–$end")
    }

    private suspend fun currentOrNextLesson(minute: Int): JSONObject? {
        val day = JSONObject(WearScheduleSync.snapshot(app)).getJSONArray("days").getJSONObject(0).getJSONArray("lessons")
        val lessons = List(day.length(), day::getJSONObject)
        return lessons.firstOrNull { minute in it.getInt("start") until it.getInt("end") }
            ?: lessons.firstOrNull { it.getInt("start") >= minute }
    }

    private suspend fun nextHomework(w: Words): Result {
        val dao = db.dao()
        val item = dao.allHomework().asSequence().filter { it.kind == "HOMEWORK" && !it.completed }
            .minWithOrNull(compareBy<HomeworkEntity> { if (it.hasDeadline) it.dueEpochDay else Long.MAX_VALUE }
                .thenByDescending { it.importance }.thenBy { it.id })
            ?: return Result.Reply(w.t("No unfinished homework.", "Невыполненных заданий нет.", "Nu sunt teme nefinalizate."))
        val subject = dao.allSubjects().firstOrNull { it.id == item.subjectId }?.name.orEmpty()
        val date = if (item.hasDeadline) LocalDate.ofEpochDay(item.dueEpochDay).toString() else ""
        return Result.Reply(listOf(subject, date, item.text).filter(String::isNotBlank).joinToString(" · "))
    }

    private suspend fun plan(w: Words): Result {
        val stored = SmartTodayStore(app).load()
        val run = stored.run?.takeUnless { it.finished }
        val studyData = SmartTodayData(app, db)
        val candidates = if (run == null) studyData.candidates(stored.options.subjectId, LocalDate.now(), w.language).first()
            else emptyList()
        val plan = run?.plan ?: stored.plan?.takeIf { SmartTodayRules.valid(it, candidates, stored.options.minutes) }
            ?: SmartTodayRules.local(candidates, stored.options.minutes, "", stored.options.light)
            ?: return Result.Reply(w.t("There are no study tasks available today.",
                "На сегодня нет доступных учебных задач.", "Astăzi nu sunt activități de studiu disponibile."))
        val position = run?.position ?: 0
        val step = plan.steps.getOrNull(position) ?: return Result.Status(WearChatStatus.NEED_CONTEXT)
        val candidate = if (step.title.isNullOrBlank() || step.subjectId == null) {
            val available = if (run == null) candidates else studyData
                .candidates(step.subjectId ?: stored.options.subjectId, LocalDate.now(), w.language).first()
            available.firstOrNull { it.id == step.targetId }
        } else null
        val subjectId = step.subjectId ?: candidate?.subjectId
        val subjects = if (subjectId == null) emptyList() else db.dao().allSubjects().filter { it.id == subjectId }
        val title = step.title.orEmpty().ifBlank { candidate?.title.orEmpty() }.ifBlank { step.goal }
        if (title.isBlank()) return Result.Status(WearChatStatus.NEED_CONTEXT)
        val elapsed = SystemClock.elapsedRealtime()
        val session = run?.let {
            val boot = runCatching { Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, -1) }
                .getOrDefault(-1).takeIf { count -> count >= 0 }
            val now = SmartClockReading(System.currentTimeMillis(), elapsed, boot)
            SmartTodayLiveSession.from(stored.copy(run = it.copy(timing = it.timing?.restore(now)),
                subjects = subjects, candidates = listOfNotNull(candidate)))
        }
        val seconds = session?.let { (it.remainingMillis(elapsed) + 999) / 1_000 } ?: 0L
        val remaining = String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
        val timer = when (session?.status) {
            SmartTimingStatus.ACTIVE -> if (seconds > 0) w.t("Remaining $remaining", "Осталось $remaining", "Rămas $remaining")
                else w.t("Planned time reached", "Время по плану вышло", "Timpul planificat a expirat")
            SmartTimingStatus.PAUSED -> w.t("On a break · $remaining left", "Перерыв · осталось $remaining", "Pauză · rămas $remaining")
            SmartTimingStatus.INTERRUPTED -> w.t("Timing interrupted", "Отсчёт прерван", "Cronometru întrerupt")
            else -> ""
        }
        val minutes = w.t("min", "мин", "min")
        return Result.Reply(listOf("${position + 1}/${plan.steps.size}", session?.subject ?: subjects.firstOrNull()?.name.orEmpty(),
            session?.task ?: title, "${step.plannedMinutes} $minutes", timer, step.goal)
            .filter(String::isNotBlank).distinct().joinToString(" · "))
    }

    private suspend fun studyPack(chat: LessonChat?): Result.Reply? {
        val packs = StudyPackStore(app).packs.first().filterNot {
            it.run?.let { run -> run.mode == StudyPackMode.EXAM && !run.finished } == true
        }
        val topic = chat?.turns?.lastOrNull { it.context.topic.isNotBlank() }?.context?.topic.orEmpty()
        val pack = packs.firstOrNull { topic.isBlank() || it.context.topic.equals(topic, ignoreCase = true) }
            ?: return null
        val notes = pack.blocks.mapNotNull { (it.content as? AiBlockContent.Text)?.text }.take(2)
        if (notes.isEmpty()) return null
        return Result.Reply((listOf(pack.title) + notes).joinToString(" · "))
    }

    private suspend fun dueCard(chat: LessonChat?, w: Words): Result? {
        val subject = chat?.turns?.lastOrNull { it.context.subject.isNotBlank() }?.context?.subject.orEmpty()
        val subjectId = db.dao().allSubjects().firstOrNull { it.name.equals(subject, ignoreCase = true) }?.id
        val card = SmartTodayData(app, db).candidates(subjectId, LocalDate.now(), w.language).first()
            .firstOrNull { it.kind == SmartKind.CARDS }?.card ?: return null
        return Result.Reply(card.front, WearChatKind.CARD, cardBack = card.back)
    }

    private suspend fun generate(
        request: WearChatIncoming.Request, chat: LessonChat?, w: Words, admitted: WearChatPhone.Selection,
    ): Result {
        val allowRemote = WearChatPhone.remoteFor(app, admitted, request.threadId != null)
            ?: return Result.Status(WearChatStatus.CONTEXT_CHANGED)
        val ai = ai()
        ai.state.first { !it.busy }
        ai.refreshChatProvider()
        val cloud = cloudModels(w, allowRemote)
        val preferred = WearChatPhone.preferredModel(app)
        val local = localModel(ai, w)
        val model = when {
            preferred == LOCAL -> local
            preferred == null -> cloud.firstOrNull { it.id.startsWith("default:") } ?: local
            !allowRemote || !RemoteAiConfigStore.isEnabled(app) -> local
            else -> cloud.firstOrNull { it.id == preferred }
        } ?: return Result.Status(WearChatStatus.NO_MODEL)
        val useRemote = model.remote != null
        val cloudId = model.id.takeIf { useRemote }
        val neutralTopic = w.t("Learning a new topic", "Как разобраться в новой теме", "Cum să înveți un subiect nou")
        val recent = recentHistory(chat?.turns.orEmpty(), cloudId)
        val previous = recent.lastOrNull { it.context.topic.isNotBlank() }?.context
        val localLesson = WearLessonContext(app)
        val current = localLesson.current(includeNext = true)
        val context = when {
            current != null && request.action !in setOf(WearChatAction.CONTINUE, WearChatAction.SUMMARY) ->
                AiStudyContext(subject = current.subject, topic = current.topic.ifBlank { current.subject }, language = w.language)
            useRemote -> AiStudyContext(language = w.language)
            request.threadId != null && request.action == WearChatAction.CUSTOM -> AiStudyContext(language = w.language)
            request.threadId != null && previous != null -> previous
            else -> automaticContext(request.action, previous, neutralTopic, w)
        }
        val prompt = when (request.action) {
            WearChatAction.CUSTOM -> checkNotNull(request.text)
            WearChatAction.EXPLAIN -> w.t("Briefly explain the current chat topic.", "Кратко объясни текущую тему чата.", "Explică pe scurt subiectul conversației.")
            WearChatAction.DEFINITIONS -> w.t("Give key definitions for this topic.", "Дай ключевые определения по теме.", "Dă definițiile principale pentru acest subiect.")
            WearChatAction.QUIZ -> w.t("Give one QUIZ for this topic.", "Дай один QUIZ по теме.", "Dă un singur QUIZ pe acest subiect.")
            WearChatAction.FLASHCARDS -> w.t("Give one CARD for this topic.", "Дай одну CARD по теме.", "Dă un singur CARD pe acest subiect.")
            WearChatAction.SUMMARY -> if (recent.isNotEmpty()) w.t("Summarize the recent exchange.", "Кратко подведи итог недавнего диалога.", "Rezumă pe scurt ultima discuție.")
                else w.t("Give two takeaways about the topic.", "Дай два коротких вывода по теме.", "Dă două idei esențiale pe acest subiect.")
            WearChatAction.STUDY_PACK -> w.t("Make a short study note with one idea, example and review question.",
                "Составь короткую памятку с одной идеей, примером и вопросом для повторения.",
                "Scrie o fișă scurtă cu o idee, un exemplu și o întrebare de recapitulare.")
            WearChatAction.CONTINUE -> w.t("Continue the recent explanation with one useful next step.",
                "Продолжи недавнее объяснение одним полезным шагом.", "Continuă ultima explicație cu un singur pas util.")
            else -> error("This action uses local facts")
        }
        val search = request.action == WearChatAction.CUSTOM && WearChatWebSearch.requested(
            prompt, WearChatPhone.automaticWebSearchEnabled(app),
        )
        val structured = request.action in setOf(WearChatAction.QUIZ, WearChatAction.FLASHCARDS)
        val grounding = localLesson.sources(prompt, context, current)
        val studyContext = grounding.context
        if (grounding.missingRequestedSection) {
            val missing = w.t("I could not find that passage in the indexed textbook for this lesson.",
                "Не нашёл этот параграф в проиндексированном учебнике для урока.",
                "Nu am găsit pasajul în manualul indexat pentru lecție.")
            return Result.Reply(missing, turn = ChatTurn("wear-${request.requestId}", prompt, missing, studyContext))
        }
        val data = CompletableDeferred<Result.Reply>()
        currentCoroutineContext().ensureActive()
        val started = WearChatPhone.dispatchIfCurrent(app, admitted, requiresCloud = useRemote) {
            ai.generate(prompt, gpu = false, allowRemote = useRemote, requireRemote = useRemote,
                wearRemoteConfig = model.remote, mode = if (structured) AiMode.WEAR_CHAT else AiMode.WEAR_TEXT, context = studyContext, chatHistory = recent,
                webSearchLanguage = w.language.takeIf { search },
                saveStructured = if (structured) ({ data.complete(render(request.action, it, w)) }) else null,
                saveAnswer = if (structured) null else ({ answer ->
                    if (answer.isNotBlank()) data.complete(Result.Reply(answer.trim().take(4_000)))
                }),
            )
        }
        if (!started) return Result.Status(WearChatStatus.CONTEXT_CHANGED)
        try {
            val state = ai.state.first { !it.busy }
            if (!data.isCompleted || state.phase != AiSessionPhase.COMPLETED) {
                val detail = state.errorDetail?.takeIf { it in setOf("INVALID_STRUCTURED_RESULT", "PROMPT_TOO_LONG", "REMOTE_TIMEOUT", "REMOTE_QUOTA") }
                Log.w("LessonWearAi", "action=${request.action.name} phase=${state.phase.name} problem=${state.problem?.name} detail=$detail")
                return Result.Status(WearChatStatus.FAILED)
            }
            val reply = data.await()
            val source = state.sources.firstNotNullOfOrNull { snippet ->
                snippet.url?.let { WearChatWire.webSource(snippet.title, it) }
            }.takeIf { search }
            val notice = if (search && source == null) when (state.webSearchStatus) {
                WebSearchStatus.FAILED -> w.t("Web search unavailable.", "Веб-поиск недоступен.", "Căutarea web nu este disponibilă.")
                else -> w.t("No web source available for this answer.", "Для этого ответа нет веб-источника.", "Răspunsul nu are o sursă web.")
            } else ""
            val rendered = if (structured) reply.text else LessonMarkdownSyntax.plainText(reply.text).ifBlank { reply.text }
            val text = listOf(notice, rendered).filter(String::isNotBlank).joinToString(" ")
            val archive = listOf(notice, reply.historyText(), source?.let { "${it.title} · ${it.url}" }.orEmpty())
                .filter(String::isNotBlank).joinToString("\n\n")
            val page = if (reply.kind == WearChatKind.ANSWER)
                WearLessonContext.offerPage(app, admitted.id, state.sources.mapNotNull { it.ref() }) else null
            return reply.copy(text = text, webSource = source, textbookPage = page, turn = ChatTurn("wear-${request.requestId}", prompt, archive, studyContext,
                wearCloudProvider = cloudId))
        } finally {
            if (ai.state.value.busy) ai.cancel()
        }
    }

    private suspend fun automaticContext(action: WearChatAction, previous: AiStudyContext?, neutralTopic: String, w: Words): AiStudyContext {
        if (previous != null && action in setOf(WearChatAction.CONTINUE, WearChatAction.SUMMARY)) return previous
        val run = SmartTodayStore(app).load().run?.takeUnless { it.finished }
        val step = run?.plan?.steps?.getOrNull(run.position)
        val subject = step?.subjectId?.let { id -> db.dao().allSubjects().firstOrNull { it.id == id }?.name }
            ?: LocalTime.now().let { currentOrNextLesson(it.hour * 60 + it.minute)?.optString("subject") }
        return AiStudyContext(subject = subject.orEmpty(), topic = step?.title.orEmpty()
            .ifBlank { subject.orEmpty() }.ifBlank { previous?.topic.orEmpty() }.ifBlank { neutralTopic }, language = w.language)
    }

    private fun render(action: WearChatAction, result: AiStructuredResult, w: Words): Result.Reply {
        require(result.proposals.isEmpty() && result.blocks.size in 1..3)
        val blocks = result.blocks.map { it.content }
        return when (action) {
            WearChatAction.QUIZ -> {
                val quiz = blocks.single() as AiBlockContent.Quiz
                require(quiz.options.size in 2..4)
                val options = quiz.options.map { WearChatWire.normalize(it, WearChatWire.CHOICE_CHARS) }
                require(quiz.options.zip(options).all { (long, short) -> long.trim() == short })
                Result.Reply(quiz.question, WearChatKind.QUIZ, options, quiz = Quiz(quiz.correctIndex, options.size, WearChatWire.normalize(quiz.explanation, 512), w.language))
            }
            WearChatAction.FLASHCARDS -> {
                val card = blocks.single() as AiBlockContent.Card
                Result.Reply(card.front, WearChatKind.CARD, cardBack = card.back)
            }
            else -> Result.Reply(blocks.joinToString(" · ") { (it as AiBlockContent.Text).text })
        }
    }

    private fun Int.clock() = String.format(Locale.ROOT, "%02d:%02d", this / 60, this % 60)

    companion object {
        const val LOCAL = "local"
        private val cloudId = Regex("(?:named|default):[0-9a-f]{64}")

        fun validModelId(id: String): Boolean = id == LOCAL || cloudId.matches(id)

        fun recentHistory(turns: List<ChatTurn>, cloudProvider: String?): List<ChatTurn> =
            turns.asSequence().filter {
                it.id.startsWith("wear-") && WearChatWire.createdAt(it.id.removePrefix("wear-")) != null &&
                    it.question.isNotBlank() && it.answer.isNotBlank() && StudyTimeChat.parse(it.question) == null &&
                    (cloudProvider == null || it.wearCloudProvider == cloudProvider)
            }.toList().takeLast(4)

        private fun modelId(label: String, config: RemoteAiConfig, named: Boolean = false): String {
            val identity = listOf(label, config.endpoint, config.model).joinToString("\u0000")
            val digest = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            return if (named) "named:$digest" else "default:$digest"
        }
    }
}
