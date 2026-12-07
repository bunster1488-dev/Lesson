package app.lesson.system

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.lesson.MainActivity
import app.lesson.R
import app.lesson.ui.Words
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Keeps the XMS callback registered independently of the companion's visible screen. */
class WearChatReceiverService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var checkingConsent: Job? = null
    private var bound = false
    private var connected = false
    private val host = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            connected = true
            startRelay()
        }

        override fun onServiceDisconnected(name: ComponentName) = disconnectHost()

        override fun onBindingDied(name: ComponentName) {
            disconnectHost()
            unbindHost()
            // A later visible Lesson launch can bind the replacement package.
        }

        override fun onNullBinding(name: ComponentName) {
            disconnectHost()
            unbindHost()
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (packageName != WearBridgeProvider.COMPANION || !hasPermission(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!running) {
            try {
                val notification = receiverNotification()
                if (Build.VERSION.SDK_INT >= 29) {
                    startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
                running = true
            } catch (_: RuntimeException) {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        if (!bound) {
            val target = Intent().setComponent(ComponentName(WearBridgeProvider.MAIN, WearChatHostService::class.java.name))
            bound = runCatching { bindService(target, host, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
            if (!bound) {
                stopSelf()
                return START_NOT_STICKY
            }
        } else if (connected) {
            startRelay()
        }
        return START_STICKY
    }

    private fun startRelay() {
        checkingConsent?.cancel()
        checkingConsent = scope.launch {
            val enabled = withContext(Dispatchers.IO) { WearBridgeProvider.receiverNeeded(this@WearChatReceiverService) }
            if (!connected) return@launch
            if (enabled) WearChatRelay.start(this@WearChatReceiverService)
            else stopSelf()
        }
    }

    private fun disconnectHost() {
        connected = false
        checkingConsent?.cancel()
        WearChatRelay.stop()
    }

    private fun unbindHost() {
        if (bound) unbindService(host)
        bound = false
    }

    private fun receiverNotification(): Notification {
        val words = Words(resources.configuration.locales[0].language)
        val title = words.t("Lesson Wear", "Lesson Wear", "Lesson Wear")
        val text = words.t("Waiting for requests from your band", "Ожидаем запросы с браслета", "Se așteaptă cereri de la brățară")
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, title, NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_lesson)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    override fun onDestroy() {
        running = false
        disconnectHost()
        unbindHost()
        scope.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "lesson-wear-chat-receiver"
        private const val NOTIFICATION_ID = 9_027

        @Volatile internal var running = false
            private set

        internal fun hasPermission(context: Context): Boolean =
            Build.VERSION.SDK_INT < 31 || ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED

        internal fun bluetoothAvailable(context: Context): Boolean =
            hasPermission(context) && runCatching {
                context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true
            }.getOrDefault(false)

        internal fun stop(context: Context) {
            context.stopService(Intent(context, WearChatReceiverService::class.java))
        }
    }
}

/** An opt-in companion binding gives the process that owns Lesson's model a service-level lifetime. */
class WearChatHostService : Service() {
    private val token = Binder()

    override fun onBind(intent: Intent?): IBinder? =
        token.takeIf { packageName == WearBridgeProvider.MAIN && WearBridgeProvider.usesLegacy(this) &&
            (WearChatPhone.enabled(this) || (WearBridgeProvider.enabled(this) && WearScheduleEdit.enabled(this))) }
}
