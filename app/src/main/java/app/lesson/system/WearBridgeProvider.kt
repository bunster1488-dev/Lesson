package app.lesson.system

import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/** Same-signature bridge between the user's normal Lesson and the XMS companion. */
class WearBridgeProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val app = requireNotNull(context)
        val own = app.packageName
        val target = if (own == MAIN) COMPANION else MAIN
        app.enforceCallingPermission("$own.permission.LESSON_BRIDGE", "Lesson Wear bridge")
        if (callingPackage != target) throw SecurityException("Unexpected Lesson Wear caller")
        if (own == MAIN && !usesLegacy(app)) return null
        return when {
            own == MAIN && method == "sharing" -> Bundle().apply { putBoolean("enabled", enabled(app)) }
            own == MAIN && method == "study-snapshot" -> {
                if (!enabled(app)) return null
                Bundle().apply { putString("snapshot", WearStudyStore(app).outgoingBody()) }
            }
            own == MAIN && method == "snapshot" -> {
                if (!enabled(app)) return null
                Bundle().apply {
                    putString("snapshot", runBlocking(Dispatchers.IO) { WearScheduleSync.snapshot(app) })
                }
            }
            own == MAIN && method == "chat-selection" -> {
                val current = WearChatPhone.selection(app)
                Bundle().apply {
                    putBoolean("enabled", current.enabled)
                    putLong("selectionId", current.id)
                }
            }
            own == MAIN && method == "receiver-needed" -> Bundle().apply {
                putBoolean("enabled", configuredReceiver(app))
            }
            own == MAIN && method == "device-sync" -> {
                val frame = extras?.getByteArray("frame") ?: return null
                val request = WearDeviceSync.decode(frame) ?: return null
                Bundle().apply { putString("response", runBlocking(Dispatchers.IO) { WearDeviceSync.reply(app, request) }) }
            }
            own == MAIN && method == "schedule-edit" -> {
                val frame = extras?.getByteArray("frame") ?: return null
                val request = WearScheduleEdit.decode(frame) ?: return null
                val result = runBlocking(Dispatchers.IO) { WearScheduleEdit.apply(app, request) }
                Bundle().apply { putString("response", WearScheduleEdit.response(request, result)) }
            }
            own == MAIN && method == "chat-incoming" -> {
                val bytes = extras?.getByteArray("frame") ?: return null
                val packet = WearChatWire.decodeIncoming(bytes) ?: return null
                WearChatPhone.receive(app, packet)
                Bundle.EMPTY
            }
            own == COMPANION && method == "chat-outgoing" -> {
                val frame = extras?.getString("frame") ?: return null
                Bundle().apply { putBoolean("queued", WearChatRelay.send(app, frame)) }
            }
            own == COMPANION && method == "chat-status" -> chatStatus(app)
            own == COMPANION && method == "chat-stop" -> {
                val selection = extras?.getLong("selectionId") ?: return null
                WearChatRelay.disable(app, selection)
                Bundle.EMPTY
            }
            own == COMPANION && method in setOf("refresh", "refresh-force") -> {
                WearScheduleWorker.refresh(app, force = method == "refresh-force")
                Bundle.EMPTY
            }
            own == COMPANION && method == "refresh-study" -> {
                WearScheduleWorker.refreshStudy(app)
                Bundle.EMPTY
            }
            own == COMPANION && method == "pause" -> {
                WearScheduleWorker.pause(app)
                Bundle.EMPTY
            }
            own == COMPANION && method == "status" -> WearScheduleWorker.status(app)
            else -> null
        }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun getType(uri: Uri): String? = null

    companion object {
        internal const val MAIN = "app.lesson"
        internal const val COMPANION = "app.lesson.wearxms"
        private fun uri(packageName: String) = Uri.parse("content://$packageName.wear-bridge")
        private fun settings(context: Context) = context.getSharedPreferences("lesson-wear-export", Context.MODE_PRIVATE)
        internal fun scheduledEnabled(context: Context) = settings(context).getBoolean("scheduled-items", false)
        internal fun setScheduledEnabled(context: Context, enabled: Boolean) {
            settings(context).edit().putBoolean("scheduled-items", enabled).apply()
            if (enabled) startChatRelay(context)
        }

        internal fun enabled(context: Context) = settings(context).getBoolean("schedule", false)
        internal fun setEnabled(context: Context, enabled: Boolean) {
            settings(context).edit().putBoolean("schedule", enabled).apply()
        }

        internal fun legacyAvailable(context: Context): Boolean =
            context.packageManager.checkSignatures(MAIN, COMPANION) == PackageManager.SIGNATURE_MATCH

        internal fun usesLegacy(context: Context): Boolean = when (context.packageName) {
            COMPANION -> true
            MAIN -> selectLegacy(settings(context).getString("transport", null), legacyAvailable(context))
            else -> false
        }

        internal fun selectLegacy(savedTransport: String?, legacyAvailable: Boolean): Boolean =
            legacyAvailable && savedTransport != MAIN

        internal fun selectedPackage(context: Context): String = if (usesLegacy(context)) COMPANION else MAIN

        /** Call only after the local XMS identity is authorized, or on explicit legacy selection. */
        internal fun selectTransport(context: Context, useLegacy: Boolean): Boolean {
            if (context.packageName != MAIN || (useLegacy && !legacyAvailable(context))) return false
            val previous = usesLegacy(context)
            val selected = if (useLegacy) COMPANION else MAIN
            if (!settings(context).edit().putString("transport", selected).commit()) return false
            if (previous == useLegacy) return true
            if (useLegacy) {
                WearPresence.disable(context)
                WearChatRelay.stop()
                WearScheduleWorker.pause(context)
            } else {
                runCatching { context.stopService(Intent().setComponent(ComponentName(COMPANION, WearChatReceiverService::class.java.name))) }
                callChat(context, COMPANION, "pause")
            }
            if (enabled(context)) refreshCompanion(context, force = true)
            startChatRelay(context)
            return true
        }

        internal fun applyEnabledState(context: Context) {
            if (enabled(context)) refreshCompanion(context)
            else if (usesLegacy(context)) callChat(context, COMPANION, "pause")
            else WearScheduleWorker.pause(context)
        }

        internal fun mainSharingEnabled(context: Context): Boolean? =
            if (context.packageName == MAIN) !usesLegacy(context) && enabled(context)
            else callChat(context, MAIN, "sharing")?.getBoolean("enabled")

        internal fun refreshCompanion(context: Context, force: Boolean = false) {
            if (usesLegacy(context)) callChat(context, COMPANION, if (force) "refresh-force" else "refresh")
            else WearScheduleWorker.refresh(context, force)
        }

        internal fun refreshStudy(context: Context) {
            if (usesLegacy(context)) callChat(context, COMPANION, "refresh-study")
            else WearScheduleWorker.refreshStudy(context)
        }

        internal fun mainStudySnapshot(context: Context): String? =
            if (mainSharingEnabled(context) != true) null
            else if (context.packageName == MAIN) WearStudyStore(context).outgoingBody()
            else callChat(context, MAIN, "study-snapshot")?.getString("snapshot")

        internal fun companionStatus(context: Context): Bundle? =
            if (usesLegacy(context)) callChat(context, COMPANION, "status")
            else WearScheduleWorker.status(context)

        internal suspend fun mainSnapshot(context: Context): String? =
            if (mainSharingEnabled(context) != true) null
            else if (context.packageName == MAIN) WearScheduleSync.snapshot(context)
            else callChat(context, MAIN, "snapshot")?.getString("snapshot")

        private fun configuredReceiver(context: Context): Boolean =
            WearChatPhone.enabled(context) || enabled(context) || scheduledEnabled(context)

        internal fun receiverNeeded(context: Context): Boolean = when (context.packageName) {
            MAIN -> !usesLegacy(context) && configuredReceiver(context)
            COMPANION -> callChat(context, MAIN, "receiver-needed")?.getBoolean("enabled")
                ?: mainChatEnabled(context)
            else -> false
        }

        internal suspend fun replyToDevice(context: Context, request: WearDeviceSync.Request, frame: ByteArray): String? =
            when (context.packageName) {
                MAIN -> if (!usesLegacy(context)) WearDeviceSync.reply(context, request) else null
                COMPANION -> callChat(context, MAIN, "device-sync", Bundle().apply { putByteArray("frame", frame) })
                    ?.getString("response")
                else -> null
            }

        internal suspend fun applyScheduleEdit(context: Context, frame: ByteArray): String? =
            when (context.packageName) {
                MAIN -> if (!usesLegacy(context)) WearScheduleEdit.decode(frame)?.let { request ->
                    WearScheduleEdit.response(request, WearScheduleEdit.apply(context, request))
                } else null
                COMPANION -> callChat(context, MAIN, "schedule-edit", Bundle().apply { putByteArray("frame", frame) })
                    ?.getString("response")
                else -> null
            }

        internal fun startChatRelay(context: Context): Boolean {
            if (!usesLegacy(context)) {
                if (!receiverNeeded(context) || !WearChatReceiverService.hasPermission(context)) return false
                WearChatRelay.start(context)
                return WearChatRelay.canListen(context)
            }
            val permissionGranted = when (context.packageName) {
                MAIN -> configuredReceiver(context) && companionChatStatus(context)?.getBoolean("permission-granted") == true
                COMPANION -> WearChatReceiverService.hasPermission(context)
                else -> false
            }
            if (!permissionGranted) return false
            val intent = Intent().setComponent(ComponentName(COMPANION, WearChatReceiverService::class.java.name))
            // The visible caller starts the legacy service so Android can evaluate its foreground eligibility.
            return runCatching { context.startForegroundService(intent) != null }.getOrDefault(false)
        }

        internal fun companionChatStatus(context: Context): Bundle? =
            if (context.packageName == MAIN && usesLegacy(context)) callChat(context, COMPANION, "chat-status")
            else chatStatus(context)

        private fun chatStatus(context: Context) = Bundle().apply {
            putString("state", WearChatRelay.state.value.name)
            putBoolean("permission-granted", WearChatReceiverService.hasPermission(context))
            putBoolean("running", WearChatRelay.canListen(context))
        }

        private fun chatSelection(context: Context): WearChatPhone.Selection? = when (context.packageName) {
            MAIN -> WearChatPhone.selection(context).takeUnless { usesLegacy(context) }
            COMPANION -> callChat(context, MAIN, "chat-selection")?.let {
                WearChatPhone.Selection(it.getLong("selectionId"), it.getBoolean("enabled"))
            }
            else -> null
        }

        internal fun mainChatSelection(context: Context): Long? =
            chatSelection(context)?.takeIf { it.enabled }?.id?.takeIf(WearChatWire::validSelection)

        internal fun mainChatEnabled(context: Context): Boolean = mainChatSelection(context) != null

        internal fun mainChatSelectionMatches(context: Context, selection: Long, enabled: Boolean): Boolean =
            chatSelection(context) == WearChatPhone.Selection(selection, enabled)

        internal fun receiveChatFrame(context: Context, frame: ByteArray) {
            if (context.packageName == MAIN && !usesLegacy(context)) {
                WearChatWire.decodeIncoming(frame)?.let { WearChatPhone.receive(context, it) }
            } else if (context.packageName == COMPANION) {
                callChat(context, MAIN, "chat-incoming", Bundle().apply { putByteArray("frame", frame) })
            }
        }

        internal fun sendChatFrame(context: Context, frame: String): Boolean =
            if (usesLegacy(context)) {
                callChat(context, COMPANION, "chat-outgoing", Bundle().apply { putString("frame", frame) })
                    ?.getBoolean("queued") == true
            } else WearChatRelay.send(context, frame)

        internal fun stopChatRelay(context: Context, selection: Long) {
            if (usesLegacy(context)) callChat(context, COMPANION, "chat-stop", Bundle().apply { putLong("selectionId", selection) })
            else WearChatRelay.disable(context, selection)
        }

        private fun callChat(context: Context, target: String, method: String, extras: Bundle? = null): Bundle? =
            runCatching { context.contentResolver.call(uri(target), method, null, extras) }.getOrNull()
    }
}
