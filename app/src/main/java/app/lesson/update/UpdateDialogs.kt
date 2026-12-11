package app.lesson.update

import app.lesson.ui.LessonDialog
import app.lesson.ui.LessonSwitch
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.KeyboardType
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lesson.BuildConfig
import app.lesson.ui.LessonButton
import app.lesson.ui.LessonOutlinedButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LessonTextField
import app.lesson.ui.LocalWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun LessonUpdates(onClose: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val w = LocalWords.current
    val owner = LocalLifecycleOwner.current
    val state: UpdateAutomationState? by remember(app) { UpdateAutomation.state(app) }
        .collectAsStateWithLifecycle(initialValue = null)
    var settings by remember(app) { mutableStateOf(UpdateAutomation.load(app)) }
    var interval by rememberSaveable(settings.checkMinutes) { mutableStateOf(settings.checkMinutes.toString()) }
    val validInterval = interval.toIntOrNull()?.takeIf { it in UpdateSettings.minMinutes..UpdateSettings.maxMinutes }
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var checkError by remember { mutableStateOf(false) }
    var installing by remember { mutableStateOf(false) }
    var installError by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var installAllowed by remember { mutableStateOf(context.packageManager.canRequestPackageInstalls()) }
    var noticeAllowed by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    val askForNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        noticeAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
    DisposableEffect(owner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                installAllowed = context.packageManager.canRequestPackageInstalls()
                noticeAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    fun save(value: UpdateSettings) {
        settings = UpdateAutomation.save(app, value)
    }

    fun allowInstall() {
        try {
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
        } catch (_: Exception) {
            installError = true
        }
    }

    val installedVersion = BuildConfig.VERSION_NAME
    val releases = state?.releases.orEmpty()
    val newer = releases.filter { compareReleaseVersions(it.version, installedVersion) > 0 }
    val newest = Comparator<LessonRelease> { a, b -> compareReleaseVersions(a.version, b.version) }
    val update = newer.filter { it.apk != null }.maxWithOrNull(newest) ?: newer.maxWithOrNull(newest)
    val current = releases.firstOrNull { it.version == installedVersion }
    val lastCheck = state?.lastCheckedAt?.takeIf { it > 0 }?.let { millis ->
        java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.SHORT).withLocale(w.locale)
            .format(java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()))
    }
    val stage = state?.installState?.takeIf { compareReleaseVersions(it.version, installedVersion) > 0 }
    val stageLabel = stage?.let {
        when (it.status) {
            UpdateInstallStatus.STAGED -> w.t("Android is processing the update.", "Android обрабатывает обновление.",
                "Android procesează actualizarea.")
            UpdateInstallStatus.PERMISSION_REQUIRED -> w.t("Allow this app to install updates in Android settings.",
                "Разрешите Lesson устанавливать обновления в настройках Android.", "Permite actualizările Lesson în setările Android.")
            UpdateInstallStatus.CONFIRMATION_REQUIRED -> w.t("Android needs confirmation. Tap Install update.",
                "Android требует подтверждение. Нажмите «Установить обновление».", "Android cere confirmarea. Apasă «Instalează actualizarea».")
            UpdateInstallStatus.FAILED -> w.t("Automatic installation failed. Try the manual button.",
                "Автоматическая установка не удалась. Попробуйте установить вручную.", "Instalarea automată a eșuat. Încearcă manual.")
        }
    }
    val bundled = remember(context) {
        runCatching { context.assets.open("updates/$installedVersion.md").bufferedReader().use { it.readText() } }.getOrDefault("")
    }

    LessonDialog(
        scrollBody = false,
        onDismissRequest = { if (!installing) onClose() },
        title = { Text(w.t("Lesson updates", "Обновления Lesson", "Actualizări Lesson")) },
        text = {
            Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(w.t("Installed version · $installedVersion", "Установленная версия · $installedVersion", "Versiunea instalată · $installedVersion"),
                    style = MaterialTheme.typography.titleMedium)
                Text(when {
                    checking -> w.t("Checking GitHub…", "Проверяем GitHub…", "Se verifică GitHub…")
                    checkError -> w.t("Could not check GitHub. Try again.", "Не удалось проверить GitHub. Попробуйте ещё раз.",
                        "GitHub nu a putut fi verificat. Încearcă din nou.")
                    update != null -> w.t("Available version · ${update.version}", "Доступная версия · ${update.version}",
                        "Versiune disponibilă · ${update.version}")
                    lastCheck != null -> w.t("You have the latest version.", "У вас актуальная версия.", "Ai cea mai recentă versiune.")
                    else -> w.t("Check for a new version on GitHub.", "Проверьте, вышла ли новая версия на GitHub.",
                        "Verifică dacă există o versiune nouă pe GitHub.")
                })
                if (lastCheck != null) Text(w.t("Last checked · $lastCheck", "Последняя проверка · $lastCheck",
                    "Ultima verificare · $lastCheck"), style = MaterialTheme.typography.bodySmall)
                stageLabel?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                if (installing) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                else if (checking) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (installError) Text(w.t("The APK could not be verified or opened. Try again.",
                    "Не удалось проверить или открыть APK. Попробуйте ещё раз.", "APK nu a putut fi verificat sau deschis."),
                    color = MaterialTheme.colorScheme.error)
                if (update?.apk != null) {
                    LessonButton(enabled = !installing, modifier = Modifier.fillMaxWidth(), onClick = {
                        if (!installAllowed) allowInstall()
                        else {
                            installing = true
                            installError = false
                            progress = 0f
                            scope.launch {
                                try {
                                    val file = GitHubUpdates.download(app, update) { progress = it }
                                    if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                                        context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(uri, "application/vnd.android.package-archive")
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        })
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    installError = true
                                } finally {
                                    installing = false
                                }
                            }
                        }
                    }) { Text(if (installAllowed) w.t("Install update", "Установить обновление", "Instalează actualizarea")
                        else w.t("Allow installation", "Разрешить установку", "Permite instalarea")) }
                } else if (update != null) Text(w.t("No verified APK for this device.", "Для этого устройства нет проверенного APK.",
                    "Nu există un APK verificat pentru acest dispozitiv."))
                LessonOutlinedButton(enabled = !checking && !installing, modifier = Modifier.fillMaxWidth(), onClick = {
                    checking = true
                    checkError = false
                    scope.launch {
                        try {
                            UpdateAutomation.refresh(app)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            checkError = true
                        } finally {
                            checking = false
                        }
                    }
                }) { Text(w.t("Check for updates", "Проверить обновления", "Verifică actualizările")) }

                HorizontalDivider()
                Text(w.t("Automatic updates", "Автообновление", "Actualizări automate"), style = MaterialTheme.typography.titleMedium)
                ToggleUpdateRow(w.t("Check in the background", "Проверять в фоне", "Verifică în fundal"), settings.automatic) {
                    save(settings.copy(automatic = it))
                }
                if (settings.automatic) {
                    LessonTextField(
                        interval, { if (it.length <= 5 && it.all { digit -> digit in '0'..'9' }) interval = it },
                        Modifier.fillMaxWidth(),
                        label = { Text(w.t("Minutes between checks", "Минут между проверками", "Minute între verificări")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        isError = validInterval == null,
                        supportingText = { Text(w.t("15–10,080 min. Android may delay checks.", "15–10 080 мин. Android может отложить проверку.",
                            "15–10 080 min. Android poate amâna verificarea.")) },
                    )
                    if (validInterval != null && validInterval != settings.checkMinutes) {
                        LessonTextButton(onClick = { save(settings.copy(checkMinutes = validInterval)) }) {
                            Text(w.t("Save interval", "Сохранить интервал", "Salvează intervalul"))
                        }
                    }
                    ToggleUpdateRow(w.t("Notify about updates", "Присылать уведомления", "Notifică despre actualizări"), settings.notifications) {
                        save(settings.copy(notifications = it))
                        if (it && !noticeAllowed && Build.VERSION.SDK_INT >= 33) {
                            askForNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    if (settings.notifications && !noticeAllowed) {
                        LessonTextButton(onClick = {
                            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                        }) { Text(w.t("Allow notifications in Android", "Разрешить уведомления в Android", "Permite notificările în Android")) }
                    }
                    ToggleUpdateRow(w.t("Install automatically", "Устанавливать автоматически", "Instalează automat"), settings.autoInstall) {
                        save(settings.copy(autoInstall = it))
                    }
                    if (settings.autoInstall) {
                        Text(w.t("Android may ask you to confirm the installation.",
                            "Android может попросить подтвердить установку.", "Android poate cere confirmarea instalării."),
                            style = MaterialTheme.typography.bodySmall)
                        if (!installAllowed) LessonTextButton(onClick = ::allowInstall) {
                            Text(w.t("Allow installation in Android", "Разрешить установку в Android", "Permite instalarea în Android"))
                        }
                    }
                }

                HorizontalDivider()
                if (update != null) {
                    ReleaseNotes(w.t("What's new in ${update.version}", "Что нового в ${update.version}",
                        "Noutăți în ${update.version}"), update.notes)
                    HorizontalDivider()
                }
                ReleaseNotes(w.t("What's new in $installedVersion", "Что нового в $installedVersion", "Noutăți în $installedVersion"),
                    current?.notes?.ifBlank { bundled } ?: bundled)
                LessonTextButton(onClick = {
                    try {
                        val page = (update ?: current)?.page ?: "https://github.com/bunster1488-dev/Lesson/releases"
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(page)))
                    } catch (_: Exception) { installError = true }
                }) { Text(w.t("Release on GitHub", "Выпуск на GitHub", "Versiunea pe GitHub")) }
            }
        },
        confirmButton = {
            LessonTextButton(onClick = onClose, enabled = !installing) { Text(w.t("Close", "Закрыть", "Închide")) }
        },
    )
}

@Composable
private fun ToggleUpdateRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .toggleable(checked, role = Role.Switch, onValueChange = onChange),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        LessonSwitch(checked, onCheckedChange = null)
    }
}

@Composable
private fun ReleaseNotes(title: String, notes: String) {
    val w = LocalWords.current
    Text(title, style = MaterialTheme.typography.titleMedium)
    if (notes.isBlank()) Text(w.t("Release notes are unavailable.", "Описание выпуска недоступно.", "Notele versiunii nu sunt disponibile."))
    notes.lineSequence().map(String::trim).filter(String::isNotEmpty).take(120).forEach { line ->
        val text = line.trimStart('#').trimStart().removePrefix("- ").replace("**", "").replace("`", "")
        if (text.isNotEmpty()) Text(if (line.startsWith("- ")) "• $text" else text,
            style = if (line.startsWith("#")) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
    }
}
