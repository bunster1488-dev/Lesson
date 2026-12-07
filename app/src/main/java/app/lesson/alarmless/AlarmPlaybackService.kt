package app.lesson.alarmless

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class AlarmPlaybackService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val ringing = linkedMapOf<String, Pair<AlarmLessEntity, AlarmOccurrenceEntity>>()
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private val soundManager by lazy { getSystemService(AudioManager::class.java) }
    private val vibrator by lazy { alarmVibrator() }
    private val system by lazy { AlarmLessSystem(this) }
    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null
    private var selected: String? = null
    private var pendingStarts = 0
    private var vibrationActive = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra(AlarmLessSystem.EXTRA_OCCURRENCE)
        val alarmId = intent?.getStringExtra(AlarmLessSystem.EXTRA_ALARM)
        if (id == null || alarmId == null) {
            if (ringing.isEmpty()) stopSelf()
            return START_NOT_STICKY
        }
        val fallback = AlarmLessEntity(id = alarmId)
        val occurrence = AlarmOccurrenceEntity(id = id, alarmId = alarmId, alarmRevision = 0, scheduledAt = System.currentTimeMillis())
        if (selected == null && !promote(fallback, occurrence)) {
            stopSelf()
            return START_NOT_STICKY
        }
        pendingStarts++
        scope.launch {
            val payload = runCatching { AlarmLessStore.get(this@AlarmPlaybackService).playbackOccurrence(id) }.getOrNull()
            if (payload != null && id !in ringing && !suppressed(id)) {
                ringing[id] = payload
                val remaining = RING_LIMIT_MS - (System.currentTimeMillis() - (payload.second.firedAt ?: 0))
                launch { delay(remaining.coerceIn(0, RING_LIMIT_MS)); expire(id, keepNotification = true) }
            }
            pendingStarts--
            chooseCurrent()
        }
        return START_NOT_STICKY
    }

    private fun promote(alarm: AlarmLessEntity, occurrence: AlarmOccurrenceEntity): Boolean = runCatching {
        ServiceCompat.startForeground(
            this, FOREGROUND_ID, system.notification(alarm, occurrence), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
        )
    }.onFailure { Log.w(AlarmLessSystem.TAG, "Could not start alarm playback", it) }.isSuccess

    private fun chooseCurrent() {
        val next = ringing.entries.firstOrNull { it.value.first.vibrate || hasAudio(it.value.first) } ?: ringing.entries.firstOrNull()
        if (next?.key == selected && next != null) return
        val previous = ringing[selected]
        releaseSignals()
        selected = next?.key
        if (previous != null) system.show(previous.first, previous.second)
        if (next == null) {
            if (pendingStarts == 0) {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return
        }
        val (alarm, occurrence) = next.value
        if (!promote(alarm, occurrence)) {
            ringing.values.forEach { (value, event) -> system.show(value, event) }
            stopSelf()
            return
        }
        system.hide(occurrence.id)
        if (alarm.vibrate) runCatching {
            if (vibrator.hasVibrator()) {
                @Suppress("DEPRECATION")
                vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 550, 700), 0), attributes)
                vibrationActive = true
            }
        }
        if (hasAudio(alarm)) requestAudio(alarm)
    }

    private fun hasAudio(alarm: AlarmLessEntity) = alarm.sound != AlarmSound.SILENT.name && alarm.volumePercent > 0

    private fun requestAudio(alarm: AlarmLessEntity) {
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener { change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_GAIN -> runCatching { player?.start() }
                    AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> runCatching { player?.pause() }
                }
            }.build()
        if (runCatching { soundManager.requestAudioFocus(request) }.getOrNull() == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            focus = request
            val custom = alarm.soundUri?.let(Uri::parse)
            val default = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            prepare(alarm, custom ?: default, if (custom != null) default else null)
        }
    }

    private fun prepare(alarm: AlarmLessEntity, uri: Uri, fallback: Uri?) {
        val media = MediaPlayer()
        player = media
        fun failed() {
            if (player != media) return
            player = null
            runCatching { media.release() }
            if (fallback != null) prepare(alarm, fallback, null)
        }
        runCatching {
            media.setAudioAttributes(attributes)
            media.setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            media.setDataSource(this, uri)
            media.isLooping = true
            val level = alarm.volumePercent / 100f
            media.setVolume(level, level)
            media.setOnPreparedListener { if (player == it) runCatching { it.start() } }
            media.setOnErrorListener { _, _, _ -> failed(); true }
            media.prepareAsync()
        }.onFailure { failed() }
    }

    private fun expire(id: String, keepNotification: Boolean) {
        val removed = ringing.remove(id) ?: return
        if (keepNotification) system.show(removed.first, removed.second)
        chooseCurrent()
    }

    private fun releaseSignals() {
        player?.let { runCatching { it.release() } }
        player = null
        focus?.let { runCatching { soundManager.abandonAudioFocusRequest(it) } }
        focus = null
        if (vibrationActive) runCatching { vibrator.cancel() }
        vibrationActive = false
    }

    private fun alarmVibrator(): Vibrator = if (Build.VERSION.SDK_INT >= 31) {
        getSystemService(VibratorManager::class.java).defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        getSystemService(Vibrator::class.java)
    }

    override fun onDestroy() {
        scope.cancel()
        releaseSignals()
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        private const val FOREGROUND_ID = 7101
        private const val RING_LIMIT_MS = 120_000L
        @Volatile private var instance: AlarmPlaybackService? = null
        private val suppressedOccurrences = ArrayDeque<String>()

        private fun suppressed(id: String): Boolean = synchronized(suppressedOccurrences) { id in suppressedOccurrences }

        internal fun start(context: Context, alarmId: String, occurrenceId: String) {
            val intent = Intent(context, AlarmPlaybackService::class.java)
                .putExtra(AlarmLessSystem.EXTRA_ALARM, alarmId).putExtra(AlarmLessSystem.EXTRA_OCCURRENCE, occurrenceId)
            runCatching { ContextCompat.startForegroundService(context, intent) }
                .onFailure { Log.w(AlarmLessSystem.TAG, "Android did not allow alarm playback to start", it) }
        }

        internal fun stop(occurrenceId: String) {
            synchronized(suppressedOccurrences) {
                if (occurrenceId !in suppressedOccurrences) suppressedOccurrences.addLast(occurrenceId)
                if (suppressedOccurrences.size > 64) suppressedOccurrences.removeFirst()
            }
            val service = instance ?: return
            service.scope.launch { service.expire(occurrenceId, keepNotification = false) }
        }
    }
}
