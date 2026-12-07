package app.lesson.update

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.lesson.BuildConfig
import app.lesson.MainActivity
import app.lesson.R
import app.lesson.ui.PreferencesStore
import app.lesson.ui.Words
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

internal data class UpdateSettings(
    val automatic: Boolean = true,
    val checkMinutes: Int = defaultMinutes,
    val notifications: Boolean = true,
    val autoInstall: Boolean = false,
) {
    companion object {
        const val minMinutes = 15
        const val maxMinutes = 10080
        const val defaultMinutes = 720

        fun normalizeMinutes(minutes: Int): Int = minutes.coerceIn(minMinutes, maxMinutes)
    }
}

internal enum class UpdateInstallStatus { STAGED, PERMISSION_REQUIRED, CONFIRMATION_REQUIRED, FAILED }

internal data class UpdateInstallState(val version: String, val status: UpdateInstallStatus)

internal data class UpdateAutomationState(
    val lastCheckedAt: Long,
    val releases: List<LessonRelease>,
    val installState: UpdateInstallState?,
)

internal fun latestInstallableRelease(releases: List<LessonRelease>, installedVersion: String): LessonRelease? =
    releases.filter { it.apk != null && compareReleaseVersions(it.version, installedVersion) > 0 }
        .maxWithOrNull { a, b -> compareReleaseVersions(a.version, b.version) }

internal object UpdateAutomation {
    const val notificationAction = "app.lesson.action.SHOW_RELEASE_UPDATE"
    const val versionExtra = "app.lesson.extra.RELEASE_UPDATE_VERSION"
    const val installStatusAction = "app.lesson.action.RELEASE_INSTALL_STATUS"

    private const val workName = "lesson-release-updates"
    private const val channel = "lesson-release-updates"
    private const val notificationId = 8109
    private const val lastChecked = "last-checked"
    private const val releaseSnapshot = "release-snapshot"
    private const val notifiedVersion = "notified-release"
    private const val attemptedVersion = "attempted-release"
    private const val installVersion = "install-release"
    private const val installStatus = "install-status"
    private const val installSession = "install-session"
    private const val installStartedAt = "install-started-at"
    private const val maxPendingMillis = 60 * 60_000L
    private val releaseLock = Mutex()
    private val stateLock = Any()

    fun supported(context: Context) = context.packageName == "app.lesson"

    private fun prefs(context: Context) =
        context.getSharedPreferences("lesson-updates", Context.MODE_PRIVATE)

    fun load(context: Context): UpdateSettings = prefs(context).let {
        UpdateSettings(
            automatic = it.getBoolean("automatic", true),
            checkMinutes = UpdateSettings.normalizeMinutes(it.getInt("check-minutes", UpdateSettings.defaultMinutes)),
            notifications = it.getBoolean("notifications", true),
            autoInstall = it.getBoolean("auto-install", false),
        )
    }

    fun save(context: Context, settings: UpdateSettings): UpdateSettings = synchronized(stateLock) {
        val normalized = settings.copy(checkMinutes = UpdateSettings.normalizeMinutes(settings.checkMinutes))
        prefs(context).edit()
            .putBoolean("automatic", normalized.automatic)
            .putInt("check-minutes", normalized.checkMinutes)
            .putBoolean("notifications", normalized.notifications)
            .putBoolean("auto-install", normalized.autoInstall)
            .apply()
        reconcile(context)
        normalized
    }

    fun reconcile(context: Context): Unit = synchronized(stateLock) {
        if (!supported(context)) return
        val settings = load(context)
        val manager = WorkManager.getInstance(context.applicationContext)
        if (settings.automatic) {
            val work = PeriodicWorkRequestBuilder<LessonUpdateWorker>(settings.checkMinutes.toLong(), TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            manager.enqueueUniquePeriodicWork(workName, ExistingPeriodicWorkPolicy.UPDATE, work)
        } else {
            manager.cancelUniqueWork(workName)
        }
        val previousNotice = prefs(context).getString(notifiedVersion, null)
        if (!settings.automatic || !settings.notifications || !validNotificationVersion(previousNotice)) {
            notificationManager(context).cancel(notificationId)
        }
    }

    fun validNotificationVersion(version: String?) =
        isLessonReleaseVersion(version) && compareReleaseVersions(requireNotNull(version), BuildConfig.VERSION_NAME) > 0

    fun lastCheckedAt(context: Context): Long = prefs(context).getLong(lastChecked, 0L)

    fun cachedReleases(context: Context): List<LessonRelease> =
        prefs(context).getString(releaseSnapshot, null)?.let {
            runCatching { readLessonReleases(it, Build.SUPPORTED_ABIS.toList()) }.getOrNull()
        }.orEmpty()

    fun state(context: Context): Flow<UpdateAutomationState> = callbackFlow {
        val store = prefs(context)
        fun publish() {
            trySend(UpdateAutomationState(lastCheckedAt(context), cachedReleases(context), readInstallState(store)))
        }
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key in observedKeys) publish()
        }
        store.registerOnSharedPreferenceChangeListener(listener)
        publish()
        awaitClose { store.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    private val observedKeys = setOf(lastChecked, releaseSnapshot, installVersion, installStatus)

    suspend fun refresh(context: Context): List<LessonRelease> = releaseLock.withLock {
        check(supported(context))
        val releases = GitHubUpdates.releases()
        val current = releases.firstOrNull { it.version == BuildConfig.VERSION_NAME }
        val latest = releases.maxWithOrNull { a, b -> compareReleaseVersions(a.version, b.version) }
        val candidate = latestInstallableRelease(releases, BuildConfig.VERSION_NAME)
        val entries = JSONArray()
        listOfNotNull(current, latest, candidate).distinctBy(LessonRelease::version).forEach { release ->
            val assets = JSONArray()
            release.apk?.let { apk ->
                assets.put(JSONObject()
                    .put("name", apk.url.path.substringAfterLast('/'))
                    .put("state", "uploaded")
                    .put("size", apk.bytes)
                    .put("digest", "sha256:${apk.sha256}")
                    .put("browser_download_url", apk.url.toString()))
            }
            entries.put(JSONObject()
                .put("tag_name", "v${release.version}")
                .put("published_at", "cached")
                .put("body", release.notes)
                .put("assets", assets))
        }
        val now = System.currentTimeMillis()
        prefs(context).edit().putString(releaseSnapshot, entries.toString()).putLong(lastChecked, now).apply()
        releases
    }

    suspend fun runCheck(context: Context) {
        if (!supported(context) || !load(context).automatic) return
        val candidate = latestInstallableRelease(refresh(context), BuildConfig.VERSION_NAME) ?: return
        val settings = load(context)
        if (!settings.automatic) return
        val status = if (settings.autoInstall) {
            try {
                tryInstall(context, candidate)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                setWaitingState(context, candidate.version, UpdateInstallStatus.FAILED)
            }
        } else null
        if (status != UpdateInstallStatus.STAGED) notifyAvailable(context, candidate.version, status)
    }

    private fun readInstallState(store: SharedPreferences): UpdateInstallState? {
        val version = store.getString(installVersion, null) ?: return null
        if (!validNotificationVersion(version)) return null
        val status = store.getString(installStatus, null)?.let { raw ->
            UpdateInstallStatus.entries.firstOrNull { it.name == raw }
        } ?: return null
        return UpdateInstallState(version, status)
    }

    private fun SharedPreferences.Editor.setInstallState(version: String, status: UpdateInstallStatus) =
        putString(installVersion, version).putString(installStatus, status.name)

    private fun setWaitingState(context: Context, version: String, status: UpdateInstallStatus) = synchronized(stateLock) {
        val settings = load(context)
        if (settings.automatic && settings.autoInstall) {
            prefs(context).edit().setInstallState(version, status).apply()
        }
        status
    }

    private fun attemptedStatus(store: SharedPreferences, version: String): UpdateInstallStatus? {
        val attempted = store.getString(attemptedVersion, null)
        if (attempted == null || compareReleaseVersions(version, attempted) > 0) return null
        return readInstallState(store)?.takeIf { it.version == version }?.status
            ?: UpdateInstallStatus.CONFIRMATION_REQUIRED
    }

    private suspend fun tryInstall(context: Context, candidate: LessonRelease): UpdateInstallStatus? {
        val installer = context.packageManager.packageInstaller
        val store = prefs(context)
        val existing = readInstallState(store)
        if (existing?.status == UpdateInstallStatus.STAGED) {
            val sessionId = store.getInt(installSession, -1)
            val age = System.currentTimeMillis() - store.getLong(installStartedAt, 0)
            if (sessionId >= 0 && age in 0 until maxPendingMillis && installer.getSessionInfo(sessionId) != null) {
                return UpdateInstallStatus.STAGED
            }
            finishSession(context, existing.version, sessionId, UpdateInstallStatus.FAILED, abandon = true)
        }
        attemptedStatus(store, candidate.version)?.let { return it }
        if (Build.VERSION.SDK_INT < 31) {
            return setWaitingState(context, candidate.version, UpdateInstallStatus.CONFIRMATION_REQUIRED)
        }
        if (!context.packageManager.canRequestPackageInstalls()) {
            return setWaitingState(context, candidate.version, UpdateInstallStatus.PERMISSION_REQUIRED)
        }

        return GitHubUpdates.withVerifiedApk(context, candidate) { apk ->
            val operation = currentCoroutineContext()
            if (!load(context).let { it.automatic && it.autoInstall }) return@withVerifiedApk null
            attemptedStatus(store, candidate.version)?.let { return@withVerifiedApk it }
            if (readInstallState(store)?.status == UpdateInstallStatus.STAGED) return@withVerifiedApk UpdateInstallStatus.STAGED
            val parameters = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(apk.length())
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val sessionId = try {
                installer.createSession(parameters)
            } catch (_: Exception) {
                return@withVerifiedApk setWaitingState(context, candidate.version, UpdateInstallStatus.FAILED)
            }
            var committed = false
            try {
                installer.openSession(sessionId).use { session ->
                    session.openWrite("base.apk", 0, apk.length()).use { output ->
                        apk.inputStream().use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                operation.ensureActive()
                                val length = input.read(buffer)
                                if (length < 0) break
                                output.write(buffer, 0, length)
                            }
                        }
                        session.fsync(output)
                    }
                    synchronized(stateLock) {
                        operation.ensureActive()
                        val updated = load(context)
                        if (!updated.automatic || !updated.autoInstall) return@withVerifiedApk null
                        attemptedStatus(store, candidate.version)?.let { return@withVerifiedApk it }
                        if (!context.packageManager.canRequestPackageInstalls()) {
                            return@withVerifiedApk setWaitingState(context, candidate.version, UpdateInstallStatus.PERMISSION_REQUIRED)
                        }
                        check(store.edit().putString(attemptedVersion, candidate.version)
                            .setInstallState(candidate.version, UpdateInstallStatus.STAGED)
                            .putInt(installSession, sessionId)
                            .putLong(installStartedAt, System.currentTimeMillis())
                            .commit())
                        val result = checkNotNull(statusIntent(context, candidate.version, sessionId, PendingIntent.FLAG_UPDATE_CURRENT))
                        session.commit(result.intentSender)
                        committed = true
                    }
                }
                UpdateInstallStatus.STAGED
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (!finishSession(context, candidate.version, sessionId, UpdateInstallStatus.FAILED)) {
                    setWaitingState(context, candidate.version, UpdateInstallStatus.FAILED)
                }
                UpdateInstallStatus.FAILED
            } finally {
                if (!committed) runCatching { installer.abandonSession(sessionId) }
            }
        }
    }

    private fun statusIntent(context: Context, version: String, sessionId: Int, flag: Int): PendingIntent? =
        PendingIntent.getBroadcast(
            context,
            sessionId,
            Intent(context, UpdateInstallStatusReceiver::class.java)
                .setAction(installStatusAction)
                .putExtra(versionExtra, version),
            flag or PendingIntent.FLAG_MUTABLE,
        )

    private fun finishSession(
        context: Context,
        version: String,
        sessionId: Int,
        status: UpdateInstallStatus?,
        abandon: Boolean = false,
    ): Boolean {
        synchronized(stateLock) {
            val store = prefs(context)
            if (!store.contains(installSession) || store.getInt(installSession, -1) != sessionId ||
                store.getString(installVersion, null) != version
            ) return false
            val editor = store.edit().remove(installSession).remove(installStartedAt)
            if (status == null) {
                editor.remove(installVersion).remove(installStatus)
                val notice = store.getString(notifiedVersion, null)
                if (notice != null && compareReleaseVersions(notice, version) <= 0) {
                    notificationManager(context).cancel(notificationId)
                }
            } else {
                editor.setInstallState(version, status)
            }
            editor.apply()
        }
        statusIntent(context, version, sessionId, PendingIntent.FLAG_NO_CREATE)?.cancel()
        if (abandon) runCatching { context.packageManager.packageInstaller.abandonSession(sessionId) }
        return true
    }

    suspend fun receiveStatus(context: Context, intent: Intent) {
        if (!supported(context) || intent.action != installStatusAction) return
        val version = intent.getStringExtra(versionExtra)?.takeIf(::isLessonReleaseVersion) ?: return
        val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        if (sessionId < 0 || !intent.hasExtra(PackageInstaller.EXTRA_STATUS)) return
        val status = when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_SUCCESS -> null
            PackageInstaller.STATUS_PENDING_USER_ACTION -> UpdateInstallStatus.CONFIRMATION_REQUIRED
            else -> UpdateInstallStatus.FAILED
        }
        if (finishSession(context, version, sessionId, status, abandon = status == UpdateInstallStatus.CONFIRMATION_REQUIRED) &&
            status != null && validNotificationVersion(version)
        ) {
            notifyAvailable(context, version, status)
        }
    }

    private fun notificationManager(context: Context) = context.getSystemService(NotificationManager::class.java)

    fun notifyAllowed(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            notificationManager(context).areNotificationsEnabled()

    private suspend fun notifyAvailable(context: Context, version: String, status: UpdateInstallStatus?) {
        if (!validNotificationVersion(version) || !load(context).notifications || !notifyAllowed(context)) return
        val language = withTimeoutOrNull(3_000) { PreferencesStore(context).flow.first().language }
        val words = Words(language?.takeUnless { it == "system" } ?: Locale.getDefault().language)
        synchronized(stateLock) {
            val settings = load(context)
            val store = prefs(context)
            val lastNotified = store.getString(notifiedVersion, null)
            if (!settings.automatic || !settings.notifications || !notifyAllowed(context) ||
                (lastNotified != null && compareReleaseVersions(version, lastNotified) <= 0)
            ) return
            val manager = notificationManager(context)
            manager.createNotificationChannel(NotificationChannel(
                channel, words.t("Lesson updates", "Обновления Lesson", "Actualizări Lesson"),
                NotificationManager.IMPORTANCE_DEFAULT,
            ))
            if (manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) return
            val launch = Intent(context, MainActivity::class.java)
                .setAction(notificationAction)
                .putExtra(versionExtra, version)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val pending = PendingIntent.getActivity(context, notificationId, launch,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val body = when (status) {
                UpdateInstallStatus.PERMISSION_REQUIRED -> words.t(
                    "Open Lesson to allow APK installation.",
                    "Откройте Lesson, чтобы разрешить установку APK.",
                    "Deschide Lesson pentru a permite instalarea APK.",
                )
                UpdateInstallStatus.CONFIRMATION_REQUIRED, UpdateInstallStatus.FAILED -> words.t(
                    "Open Lesson to install the update.",
                    "Откройте Lesson, чтобы установить обновление.",
                    "Deschide Lesson pentru a instala actualizarea.",
                )
                else -> words.t("Open Lesson to view the update.", "Откройте Lesson, чтобы просмотреть обновление.",
                    "Deschide Lesson pentru a vedea actualizarea.")
            }
            manager.notify(notificationId, Notification.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_stat_lesson)
                .setContentTitle(words.t("Lesson $version is available", "Вышел Lesson $version", "Lesson $version este disponibil"))
                .setContentText(body)
                .setContentIntent(pending)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .build())
            store.edit().putString(notifiedVersion, version).apply()
        }
    }
}

class LessonUpdateWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = try {
        val completed = withTimeoutOrNull(8 * 60_000L) {
            UpdateAutomation.runCheck(applicationContext)
            true
        }
        if (completed == true || runAttemptCount >= 2) Result.success() else Result.retry()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        if (runAttemptCount < 2) Result.retry() else Result.success()
    }
}

class UpdateInstallStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != UpdateAutomation.installStatusAction) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                UpdateAutomation.receiveStatus(context.applicationContext, intent)
            } catch (_: SecurityException) {
                // Notification or installer access can change while the callback is being handled.
            } finally {
                pending.finish()
            }
        }
    }
}
