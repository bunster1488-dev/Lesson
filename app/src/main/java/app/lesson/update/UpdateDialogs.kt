package app.lesson.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.lesson.BuildConfig
import app.lesson.ui.LessonButton
import app.lesson.ui.LessonOutlinedButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LocalWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.File

private const val autoInterval = 12 * 60 * 60 * 1000L

internal class UpdateActions(context: Context) {
    private val prefs = context.getSharedPreferences("lesson-updates", Context.MODE_PRIVATE)
    var automatic by mutableStateOf(prefs.getBoolean("automatic", true))
        private set
    var ignoredVersion by mutableStateOf(prefs.getString("dismissed", null))
        private set
    var latest by mutableStateOf<LessonRelease?>(null)
        private set
    var current by mutableStateOf<LessonRelease?>(null)
        private set
    var checking by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var checked by mutableStateOf(false)
        private set

    fun setAuto(enabled: Boolean) {
        automatic = enabled
        prefs.edit().putBoolean("automatic", enabled).apply()
    }

    fun dismiss(version: String) {
        ignoredVersion = version
        prefs.edit().putString("dismissed", version).apply()
    }

    suspend fun check(manual: Boolean) {
        val now = System.currentTimeMillis()
        val sinceLast = now - prefs.getLong("last-attempt", 0)
        if (checking || (!manual && (!automatic || sinceLast in 0 until autoInterval))) return
        checking = true
        failed = false
        prefs.edit().putLong("last-attempt", now).apply()
        try {
            val releases = GitHubUpdates.releases()
            current = releases.find { it.version == BuildConfig.VERSION_NAME }
            latest = releases.maxWithOrNull { a, b -> compareReleaseVersions(a.version, b.version) }
            checked = true
        } catch (cancelled: CancellationException) {
            prefs.edit().remove("last-attempt").apply()
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            checking = false
        }
    }
}

@Composable
internal fun LessonUpdates(manualOpen: Boolean, onOpen: () -> Unit, onClose: () -> Unit, canPrompt: Boolean) {
    val context = LocalContext.current
    val w = LocalWords.current
    val owner = LocalLifecycleOwner.current
    val actions = remember(context.applicationContext) { UpdateActions(context.applicationContext) }
    var checkCount by remember { mutableStateOf(0) }
    var installCount by remember { mutableStateOf(0) }
    var installing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var downloaded by remember { mutableStateOf<File?>(null) }
    var neverAsk by rememberSaveable { mutableStateOf(false) }
    var installAllowed by remember { mutableStateOf(context.packageManager.canRequestPackageInstalls()) }
    DisposableEffect(owner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) installAllowed = context.packageManager.canRequestPackageInstalls()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val installedVersion = BuildConfig.VERSION_NAME
    val latest = actions.latest
    val update = latest?.takeIf { compareReleaseVersions(it.version, installedVersion) > 0 }
    val automaticPrompt = !manualOpen && canPrompt && actions.automatic && update?.apk != null &&
        actions.ignoredVersion != update.version
    val versionToInstall = update?.version
    val wChecking = w.t("Checking GitHub…", "Проверяем GitHub…", "Se verifică GitHub…")

    LaunchedEffect(owner, actions, actions.automatic) {
        if (actions.automatic) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(2300)
            actions.check(manual = false)
        }
    }
    LaunchedEffect(checkCount) {
        if (checkCount > 0) actions.check(manual = true)
    }
    LaunchedEffect(installCount, versionToInstall) {
        val release = update ?: return@LaunchedEffect
        if (installCount == 0) return@LaunchedEffect
        try {
            error = false
            if (!context.packageManager.canRequestPackageInstalls()) {
                context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
                return@LaunchedEffect
            }
            installing = true
            progress = 0f
            val local = downloaded?.takeIf { it.name == "Lesson-${release.version}.apk" && it.isFile }
                ?: GitHubUpdates.download(context.applicationContext, release) { progress = it }.also { downloaded = it }
            if (!owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", local)
            context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = true
        } finally {
            installing = false
            installCount = 0
        }
    }
    LaunchedEffect(manualOpen) {
        if (manualOpen && !actions.checked && !actions.checking) actions.check(manual = true)
    }

    if (automaticPrompt && update != null) {
        fun dismiss() {
            actions.dismiss(update.version)
            if (neverAsk) actions.setAuto(false)
            neverAsk = false
        }
        AlertDialog(
            onDismissRequest = { if (!installing) dismiss() },
            title = { Text(w.t("Lesson ${update.version} is available", "Вышел Lesson ${update.version}", "Lesson ${update.version} este disponibil")) },
            text = {
                Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(w.t("Would you like to update? Android will ask you to confirm.", "Хотите обновить приложение? Android попросит подтвердить установку.", "Vrei să actualizezi? Android va cere confirmarea instalării."))
                    ToggleUpdateRow(w.t("Never ask again", "Больше никогда не спрашивать", "Nu mai întreba niciodată"), neverAsk,
                        { neverAsk = it }, checkbox = true)
                }
            },
            confirmButton = {
                LessonTextButton(onClick = {
                    dismiss()
                    onOpen()
                }) { Text(w.t("View update", "Посмотреть обновление", "Vezi actualizarea")) }
            },
            dismissButton = { LessonTextButton(onClick = { dismiss() }) { Text(w.t("Later", "Позже", "Mai târziu")) } },
        )
    }

    if (manualOpen) {
        val bundled = remember(context) {
            runCatching { context.assets.open("updates/${BuildConfig.VERSION_NAME}.md").bufferedReader().use { it.readText() } }.getOrDefault("")
        }
        AlertDialog(
            onDismissRequest = { if (!installing) onClose() },
            title = { Text(w.t("Lesson updates", "Обновления Lesson", "Actualizări Lesson")) },
            text = {
                Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(w.t("Installed version · $installedVersion", "Установленная версия · $installedVersion", "Versiunea instalată · $installedVersion"),
                        style = MaterialTheme.typography.titleMedium)
                    Text(when {
                        actions.checking -> wChecking
                        actions.failed -> w.t("Could not check GitHub. Try again.", "Не удалось проверить GitHub. Попробуйте ещё раз.", "GitHub nu a putut fi verificat. Încearcă din nou.")
                        update != null -> w.t("Available version · ${update.version}", "Доступная версия · ${update.version}", "Versiune disponibilă · ${update.version}")
                        actions.checked -> w.t("You have the latest version.", "У вас актуальная версия.", "Ai cea mai recentă versiune.")
                        else -> w.t("Check for a new version on GitHub.", "Проверьте, вышла ли новая версия на GitHub.", "Verifică dacă există o versiune nouă pe GitHub.")
                    })
                    if (actions.checking || installing) {
                        if (installing) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                        else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    if (error) Text(w.t("The APK could not be verified or opened. Try again.", "Не удалось проверить или открыть APK. Попробуйте ещё раз.", "APK nu a putut fi verificat sau deschis. Încearcă din nou."),
                        color = MaterialTheme.colorScheme.error)
                    if (update != null) {
                        if (update.apk != null) {
                            LessonButton(onClick = { installCount++ }, enabled = !installing, modifier = Modifier.fillMaxWidth()) {
                                Text(if (installAllowed) w.t("Install update", "Установить обновление", "Instalează actualizarea")
                                else w.t("Allow installation", "Разрешить установку", "Permite instalarea"))
                            }
                        } else Text(w.t("No verified APK for this device.", "Для этого устройства нет проверенного APK.", "Nu există un APK verificat pentru acest dispozitiv."))
                    }
                    LessonOutlinedButton(onClick = { checkCount++ }, enabled = !actions.checking && !installing, modifier = Modifier.fillMaxWidth()) {
                        Text(w.t("Check for updates", "Проверить обновления", "Verifică actualizările"))
                    }
                    ToggleUpdateRow(w.t("Ask about new versions", "Предлагать новые версии", "Întreabă despre versiuni noi"), actions.automatic,
                        actions::setAuto, checkbox = false)
                    HorizontalDivider()
                    if (update != null) {
                        ReleaseNotes(w.t("What's new in ${update.version}", "Что нового в ${update.version}", "Noutăți în ${update.version}"), update.notes)
                        HorizontalDivider()
                    }
                    ReleaseNotes(w.t("What's new in $installedVersion", "Что нового в $installedVersion", "Noutăți în $installedVersion"),
                        actions.current?.notes?.ifBlank { bundled } ?: bundled)
                    LessonTextButton(onClick = {
                        try {
                            val page = (update ?: actions.current)?.page ?: "https://github.com/bunster1488-dev/Lesson/releases"
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(page)))
                        } catch (_: Exception) { error = true }
                    }) { Text(w.t("Release on GitHub", "Выпуск на GitHub", "Versiunea pe GitHub")) }
                }
            },
            confirmButton = { LessonTextButton(onClick = onClose, enabled = !installing) { Text(w.t("Close", "Закрыть", "Închide")) } },
        )
    }
}

@Composable
private fun ToggleUpdateRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, checkbox: Boolean) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .toggleable(checked, role = if (checkbox) Role.Checkbox else Role.Switch, onValueChange = onChange),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        if (checkbox) Checkbox(checked, onCheckedChange = null) else Switch(checked, onCheckedChange = null)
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
