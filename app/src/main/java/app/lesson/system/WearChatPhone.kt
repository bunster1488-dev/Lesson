package app.lesson.system

import app.lesson.ai.RemoteAiConfigStore
import android.content.Context
import android.util.Log
import app.lesson.ai.ChatTurn
import app.lesson.ai.LessonChatStore
import app.lesson.ai.LessonMarkdownSyntax
import app.lesson.ai.wearChatId
import app.lesson.ai.wearThreadChatId
import app.lesson.ui.Words
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Coordinates requests in the normal Lesson process, where the watch history and model live. */
internal object WearChatPhone {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var active: Work? = null
    private var journal: WearChatJournal? = null
    private var content: WearChatContent? = null
    private class Work(val id: String, val selection: Long, val job: Job)

    data class Selection(val id: Long, val enabled: Boolean)

    private fun preferences(context: Context) = context.getSharedPreferences("lesson-wear-export", Context.MODE_PRIVATE)

    @Synchronized
    fun selection(context: Context): Selection {
        val prefs = preferences(context)
        val previous = prefs.getLong("chat-selection-id", 1L)
        if (context.packageName != WearBridgeProvider.MAIN) return Selection(previous, false)
        val enabled = prefs.getBoolean("chat", false)
        if (prefs.getBoolean("chat-automatic", false)) return Selection(previous, enabled)
        val id = nextSelection(previous)
        val saved = prefs.edit().putBoolean("chat-automatic", true).putLong("chat-selection-id", id)
            .remove("chat-selected").remove("chat-remote").commit()
        return if (saved) Selection(id, enabled) else Selection(previous, false)
    }

    fun enabled(context: Context): Boolean = selection(context).enabled

    fun automaticWebSearchEnabled(context: Context): Boolean = preferences(context).getBoolean("chat-web-auto", false)

    fun setAutomaticWebSearchEnabled(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean("chat-web-auto", enabled).apply()
    }

    fun preferredModel(context: Context): String? =
        preferences(context).getString("wear-model-id", null)?.takeIf { WearChatContent.validModelId(it) }

    @Synchronized
    private fun rememberModel(context: Context, current: Selection, id: String, requestId: String): Boolean {
        if (selection(context) != current || !current.enabled ||
            (id != WearChatContent.LOCAL &&
                (!customRemoteEnabled(context) || !RemoteAiConfigStore.isEnabled(context)))
        ) return false
        return preferences(context).edit().putString("wear-model-id", id).putString("wear-model-request", requestId).commit()
    }

    fun remoteEnabled(context: Context): Boolean = enabled(context) &&
        preferences(context).getBoolean("chat-automatic-remote", false)

    fun customRemoteEnabled(context: Context): Boolean = remoteEnabled(context) &&
        preferences(context).getBoolean("chat-custom-remote", false)

    @Synchronized
    fun globalCloudChanged(context: Context) {
        if (!preferences(context).getBoolean("chat", false)) return
        val current = selection(context)
        if (!current.enabled) return
        val id = nextSelection(current.id)
        if (preferences(context).edit().putLong("chat-selection-id", id).commit()) {
            selectionChanged(context.applicationContext, id)
        }
    }

    @Synchronized
    fun remoteFor(context: Context, admitted: Selection, threaded: Boolean): Boolean? {
        if (!admitted.enabled || selection(context) != admitted) return null
        return if (threaded) customRemoteEnabled(context) else remoteEnabled(context)
    }

    @Synchronized
    fun dispatchIfCurrent(
        context: Context, admitted: Selection, requiresCloud: Boolean = false, generate: () -> Unit,
    ): Boolean {
        if (!admitted.enabled || selection(context) != admitted ||
            (requiresCloud && !RemoteAiConfigStore.isEnabled(context))) return false
        generate()
        return true
    }

    @Synchronized
    fun setRemoteEnabled(context: Context, allow: Boolean) {
        val current = selection(context)
        if (!current.enabled || remoteEnabled(context) == allow) return
        val id = nextSelection(current.id)
        val editor = preferences(context).edit().putBoolean("chat-automatic-remote", allow).putLong("chat-selection-id", id)
        if (!allow) editor.remove("chat-custom-remote")
        if (editor.commit()) selectionChanged(context.applicationContext, id)
    }

    @Synchronized
    fun setCustomRemoteEnabled(context: Context, allow: Boolean) {
        if (!remoteEnabled(context) || customRemoteEnabled(context) == allow) return
        val id = nextSelection(selection(context).id)
        if (preferences(context).edit().putBoolean("chat-custom-remote", allow)
                .putLong("chat-selection-id", id).commit()) selectionChanged(context.applicationContext, id)
    }

    @Synchronized
    fun setEnabled(context: Context, enabled: Boolean): Boolean {
        if (context.packageName != WearBridgeProvider.MAIN) return false
        val current = selection(context)
        if (current.enabled == enabled) return true
        val id = nextSelection(current.id)
        val editor = preferences(context).edit().putBoolean("chat", enabled).putLong("chat-selection-id", id)
        if (!enabled) editor.remove("chat-automatic-remote").remove("chat-custom-remote")
            .remove("chat-remote").remove("chat-selected")
        val saved = editor.commit()
        if (saved) selectionChanged(context.applicationContext, id)
        return saved
    }

    private fun nextSelection(previous: Long): Long = maxOf(System.currentTimeMillis(), previous + 1)

    private fun selectionChanged(app: Context, id: Long) {
        scope.launch {
            mutex.withLock {
                val current = selection(app)
                if (current.id != id) return@withLock
                discardOtherWork(id)
                runCatching { index(app).discardOtherReplies(id) }
                if (current.enabled) send(app, WearChatWire.contextChanged(id))
                else WearBridgeProvider.stopChatRelay(app, id)
            }
        }
    }

    suspend fun share(context: Context, chatId: String, turnId: String): Boolean = withContext(Dispatchers.IO) {
        val current = selection(context)
        if (!current.enabled) return@withContext false
        val app = context.applicationContext
        val answer = LessonChatStore(app).chats.first().firstOrNull { it.id == chatId }?.turns
            ?.firstOrNull { it.id == turnId }?.answer?.takeIf(String::isNotBlank) ?: return@withContext false
        val frame = runCatching { WearChatWire.response("p-${UUID.randomUUID()}", current.id, LessonMarkdownSyntax.plainText(answer).ifBlank { answer }, WearChatKind.SHARED) }
            .getOrNull() ?: return@withContext false
        selection(app) == current && WearBridgeProvider.sendChatFrame(app, frame)
    }

    fun receive(context: Context, packet: WearChatIncoming) {
        if (packet is WearChatIncoming.Ack) return
        val app = context.applicationContext
        scope.launch {
            mutex.withLock {
                val current = selection(app)
                discardOtherWork(current.id)
                val id = packet.requestId
                if (!current.enabled) return@withLock sendStatus(app, current, packet, WearChatStatus.DISABLED)
                if (packet.selectionId != null && packet.selectionId != current.id) {
                    return@withLock sendStatus(app, current, packet, WearChatStatus.CONTEXT_CHANGED)
                }
                val now = System.currentTimeMillis()
                val requestJournal = index(app)
                try {
                    requestJournal.discardOtherReplies(current.id)
                    val operation = packet.operation()
                    val prior = requestJournal.find(id, now)
                    if (prior != null) {
                        when {
                            prior.selection == null -> sendStatus(app, current, packet, WearChatStatus.INTERRUPTED)
                            prior.selection != current.id -> sendStatus(app, current, packet, WearChatStatus.CONTEXT_CHANGED)
                            prior.threadId != packet.threadId -> Unit
                            packet !is WearChatIncoming.Cancel && prior.operation != "CHAT_CANCEL" &&
                                prior.operation != operation -> Unit
                            prior.reply != null -> replay(app, current, packet, prior.reply)
                            packet is WearChatIncoming.Cancel -> {
                                if (active?.id == id) {
                                    active?.job?.cancel()
                                    active = null
                                }
                                finishStatus(app, current, packet, WearChatStatus.CANCELLED)
                            }
                            active?.id == id -> sendStatus(app, current, packet, WearChatStatus.RUNNING)
                            packet is WearChatIncoming.QuizAnswer -> grade(app, current, packet, now)
                            packet is WearChatIncoming.Request && packet.action == WearChatAction.MODEL_SELECT ->
                                selectModel(app, current, packet, now, recovering = true)
                            else -> finishStatus(app, current, packet, WearChatStatus.INTERRUPTED)
                        }
                        return@withLock
                    }
                    if (requestJournal.admit(id, current.id, operation, now, packet.threadId) != WearChatJournal.Decision.NEW) {
                        return@withLock sendStatus(app, current, packet, WearChatStatus.BUSY)
                    }
                    when (packet) {
                        is WearChatIncoming.Cancel -> finishStatus(app, current, packet, WearChatStatus.CANCELLED)
                        is WearChatIncoming.QuizAnswer -> grade(app, current, packet, now)
                        is WearChatIncoming.Request -> beginRequest(app, current, packet)
                        is WearChatIncoming.Ack -> Unit
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    sendStatus(app, current, packet, WearChatStatus.FAILED)
                }
            }
        }
    }

    private suspend fun beginRequest(app: Context, current: Selection, packet: WearChatIncoming.Request) {
        val id = packet.requestId
        if (packet.action == WearChatAction.OPEN) {
            val source = source(app)
            return finish(app, current, id, WearChatJournal.Reply(source.ready().frame(id, current.id)))
        }
        when (packet.action) {
            WearChatAction.MODEL_LIST -> return listModels(app, current, packet)
            WearChatAction.MODEL_SELECT -> return selectModel(app, current, packet, System.currentTimeMillis())
            WearChatAction.NETWORK_HELP -> return networkHelp(app, current, packet)
            else -> Unit
        }
        if (active != null) return finishStatus(app, current, packet, WearChatStatus.BUSY)
        val job = scope.launch(start = CoroutineStart.LAZY) { answer(app, current, packet) }
        active = Work(id, current.id, job)
        sendStatus(app, current, packet, WearChatStatus.QUEUED)
        job.start()
    }

    private fun WearChatIncoming.operation(): String = when (this) {
        is WearChatIncoming.Request -> when {
            action == WearChatAction.MODEL_SELECT -> "${action.name}:$listId:$choice"
            text != null -> {
                val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
                "${action.name}:" + digest.joinToString("") { "%02x".format(it) }
            }
            else -> action.name
        }
        is WearChatIncoming.QuizAnswer -> "QUIZ_ANSWER:$quizId:$choice"
        is WearChatIncoming.Cancel -> "CHAT_CANCEL"
        is WearChatIncoming.Ack -> error("An ACK does not start work")
    }

    private fun source(app: Context) = content ?: WearChatContent(app).also { content = it }

    private suspend fun listModels(app: Context, current: Selection, packet: WearChatIncoming.Request) {
        val source = source(app)
        val w = source.words()
        val allowCloud = remoteFor(app, current, threaded = true)
            ?: return finishStatus(app, current, packet, WearChatStatus.CONTEXT_CHANGED)
        val preferred = preferredModel(app)
        val menu = source.modelMenu(w, remoteEnabled(app), allowCloud)
        val models = menu.models.sortedBy { model ->
            when {
                model.id == WearChatContent.LOCAL || model.id == preferred -> 0
                model.openRouter -> 1
                else -> 2
            }
        }
            .take(4)
        val hint = menu.cloudAvailability.bandHint(w)
        val selected = if (preferred != null) models.firstOrNull { it.id == preferred } else
            models.firstOrNull { it.id.startsWith("default:") } ?: models.firstOrNull { it.id == WearChatContent.LOCAL }
        val names = models.mapIndexed { index, model ->
            val title = "${index + 1}. ${model.title}"
            WearChatWire.normalize(title, WearChatWire.CHOICE_CHARS)
        }
        val message = hint ?: selected?.let {
            val title = WearChatWire.normalize(it.title, WearChatWire.CHOICE_CHARS)
            w.t("Current model · $title", "Текущая модель · $title", "Model curent · $title")
        } ?: w.t("Choose a model", "Выберите модель", "Alege un model")
        if (selection(app) != current) return
        if (models.any { it.remote != null } && !RemoteAiConfigStore.isEnabled(app)) {
            return finishStatus(app, current, packet, WearChatStatus.CONTEXT_CHANGED)
        }
        val kind = if (models.isEmpty()) WearChatKind.CONTEXT else WearChatKind.MODELS
        val frame = WearChatWire.response(packet.requestId, current.id, message, kind, names,
            threadId = packet.threadId)
        finish(app, current, packet.requestId, WearChatJournal.Reply(frame, offeredModels = models.map { it.id }))
    }

    private suspend fun selectModel(
        app: Context, current: Selection, packet: WearChatIncoming.Request, now: Long, recovering: Boolean = false,
    ) {
        if (active != null) return finishStatus(app, current, packet, WearChatStatus.BUSY)
        val thread = checkNotNull(packet.threadId)
        val id = index(app).offeredModel(checkNotNull(packet.listId), current.id, thread, checkNotNull(packet.choice), now)
            ?: return finishStatus(app, current, packet, WearChatStatus.INTERRUPTED)
        val source = source(app)
        val w = source.words()
        val allowCloud = remoteFor(app, current, threaded = true)
            ?: return finishStatus(app, current, packet, WearChatStatus.CONTEXT_CHANGED)
        val model = source.availableModels(w, allowCloud).firstOrNull { it.id == id }
            ?: return finishStatus(app, current, packet, WearChatStatus.NO_MODEL)
        if (recovering) {
            val request = preferences(app).getString("wear-model-request", null)
            if (packet.requestId != request || preferredModel(app) != id) {
                return finishStatus(app, current, packet, WearChatStatus.INTERRUPTED)
            }
        } else if (!rememberModel(app, current, id, packet.requestId)) {
            return finishStatus(app, current, packet, WearChatStatus.CONTEXT_CHANGED)
        }
        val title = WearChatWire.normalize(model.title, WearChatWire.CHOICE_CHARS)
        val message = w.t("Model selected · $title", "Выбрана модель · $title", "Model ales · $title")
        finish(app, current, packet.requestId, WearChatJournal.Reply(
            WearChatWire.response(packet.requestId, current.id, message, threadId = thread),
        ))
    }

    private suspend fun networkHelp(app: Context, current: Selection, packet: WearChatIncoming.Request) {
        val w = source(app).words()
        var shown = false
        if (!dispatchIfCurrent(app, current) { shown = WearInternetHelp.show(app, w.language) }) return
        val message = if (shown) w.t(
            "Open the internet settings notification on your phone.",
            "Откройте на телефоне уведомление «Настройки интернета».",
            "Deschide notificarea cu setările de internet pe telefon.",
        ) else w.t(
            "Open Android’s internet settings on your phone.",
            "Откройте настройки интернета Android на телефоне.",
            "Deschide setările de internet Android pe telefon.",
        )
        finish(app, current, packet.requestId, WearChatJournal.Reply(
            WearChatWire.response(packet.requestId, current.id, message, threadId = packet.threadId),
        ))
    }

    private suspend fun replay(app: Context, current: Selection, packet: WearChatIncoming, reply: WearChatJournal.Reply) {
        if (reply.offeredModels.isNotEmpty()) {
            val allowed = remoteFor(app, current, threaded = true) ?: return
            val source = source(app)
            val available = source.availableModels(source.words(), allowed).mapTo(mutableSetOf()) { it.id }
            if (!available.containsAll(reply.offeredModels)) return sendStatus(app, current, packet, WearChatStatus.NO_MODEL)
        }
        if (selection(app) == current) deliver(app, reply)
    }

    private fun archiveId(threadId: String?, requestId: String): String =
        threadId?.let(::wearThreadChatId) ?: wearChatId(checkNotNull(WearChatWire.createdAt(requestId)))

    private suspend fun answer(app: Context, current: Selection, packet: WearChatIncoming.Request) {
        val id = packet.requestId
        val chatId = archiveId(packet.threadId, id)
        val source = mutex.withLock {
            if (active?.id != id || selection(app) != current) return
            sendStatus(app, current, packet, WearChatStatus.RUNNING)
            source(app)
        }
        val result = try {
            withTimeoutOrNull(180_000) { source.answer(packet, chatId, current) } ?: WearChatContent.Result.Status(WearChatStatus.TIMEOUT)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w("LessonWearAi", "action=${packet.action.name} stage=request error=${error.javaClass.simpleName}")
            WearChatContent.Result.Status(WearChatStatus.FAILED)
        }
        mutex.withLock {
            if (active?.id != id || selection(app) != current) return@withLock
            try {
                when (result) {
                    is WearChatContent.Result.Status -> finishStatus(app, current, packet, result.code)
                    is WearChatContent.Result.Reply -> {
                        val frame = result.frame(id, current.id, packet.threadId)
                        if (selection(app) == current) {
                            val archive = result.turn?.let { WearChatJournal.Archive(chatId, it) }
                            finish(app, current, id, WearChatJournal.Reply(frame, result.quiz, archive = archive))
                        }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w("LessonWearAi", "action=${packet.action.name} stage=record error=${error.javaClass.simpleName}")
                sendStatus(app, current, packet, WearChatStatus.FAILED)
            } finally {
                active = null
            }
        }
    }

    private fun discardOtherWork(selection: Long) {
        val work = active ?: return
        if (work.selection == selection) return
        active = null
        work.job.cancel()
    }

    private suspend fun grade(app: Context, current: Selection, packet: WearChatIncoming.QuizAnswer, now: Long) {
        val journal = index(app)
        val quiz = journal.find(packet.quizId, now)?.takeIf {
            it.selection == current.id && it.threadId == packet.threadId
        }?.reply?.quiz ?: return finishStatus(app, current, packet, WearChatStatus.INTERRUPTED)
        if (packet.choice !in 0 until quiz.choices) return finishStatus(app, current, packet, WearChatStatus.FAILED)
        val previous = journal.grade(packet.quizId, current.id, now, packet.threadId)
        val w = Words(quiz.language)
        val verdict = if (packet.choice == quiz.correct) w.t("Correct.", "Верно.", "Corect.")
            else w.t("Incorrect.", "Неверно.", "Incorect.")
        val text = if (previous != null) JSONObject(previous.frame).getString("text")
            else listOf(verdict, quiz.explanation).filter(String::isNotBlank).joinToString(" ")
        val archive = if (previous == null) {
            val choice = packet.choice + 1
            val chatId = archiveId(packet.threadId, packet.quizId)
            val title = w.t("Quiz answer · Option $choice", "Ответ на тест · Вариант $choice", "Răspuns la test · Opțiunea $choice")
            WearChatJournal.Archive(chatId, ChatTurn("wear-${packet.requestId}", title, text))
        } else {
            if (!commitArchive(app, previous)) return
            null
        }
        val response = WearChatWire.response(packet.requestId, current.id, text, WearChatKind.EVALUATION, threadId = packet.threadId)
        finish(app, current, packet.requestId, WearChatJournal.Reply(response, gradedQuiz = packet.quizId, archive = archive))
    }

    private fun index(app: Context): WearChatJournal =
        journal ?: WearChatJournal(File(app.noBackupFilesDir, "wear-chat-requests")).also { journal = it }

    private suspend fun finishStatus(app: Context, current: Selection, packet: WearChatIncoming, status: WearChatStatus) =
        finish(app, current, packet.requestId, WearChatJournal.Reply(
            WearChatWire.status(packet.requestId, current.id, status, packet.threadId),
        ))

    private fun sendStatus(app: Context, current: Selection, packet: WearChatIncoming, status: WearChatStatus) =
        send(app, WearChatWire.status(packet.requestId, current.id, status, packet.threadId))

    private suspend fun finish(app: Context, current: Selection, id: String, reply: WearChatJournal.Reply) {
        // Persist the exact reply and its archive operation before sending. A retry never starts inference again.
        index(app).complete(id, current.id, reply)
        deliver(app, reply)
    }

    private suspend fun deliver(app: Context, reply: WearChatJournal.Reply) {
        if (commitArchive(app, reply)) send(app, reply.frame)
    }

    private suspend fun commitArchive(app: Context, reply: WearChatJournal.Reply): Boolean {
        val archive = reply.archive ?: return true
        return try {
            LessonChatStore(app).saveTurn(archive.chatId, archive.turn)
            index(app).markArchived(archive.turn.id.removePrefix("wear-"))
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w("LessonWearAi", "stage=archive error=${error.javaClass.simpleName}")
            false
        }
    }

    private fun send(app: Context, frame: String) {
        scope.launch { WearBridgeProvider.sendChatFrame(app, frame) }
    }
}
