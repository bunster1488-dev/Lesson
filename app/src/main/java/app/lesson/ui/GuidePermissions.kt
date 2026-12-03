package app.lesson.ui

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.lesson.system.SchoolReminders

@Composable
internal fun GuidePermissions() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val w = LocalWords.current
    var refresh by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var notificationRequested by remember { mutableStateOf(false) }
    val packageUri = Uri.fromParts("package", context.packageName, null)
    val appDetails = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
    val notificationSettings = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    fun open(intent: Intent, fallback: Intent = appDetails) {
        failed = runCatching { context.startActivity(intent) }
            .recoverCatching { context.startActivity(fallback) }.isFailure
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh++ }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val notifications = remember(refresh) { SchoolReminders.notificationsAllowed(context) }
    val exact = remember(refresh) {
        Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    }
    val unrestricted = remember(refresh) { context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName) }
    val live = remember(refresh) {
        Build.VERSION.SDK_INT >= 36 && context.getSystemService(NotificationManager::class.java).canPostPromotedNotifications()
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GuidePermissionRow(
            w.t("Notifications", "Уведомления", "Notificări"), notifications,
            w.t("Allow notifications", "Разрешить уведомления", "Permite notificările"),
        ) {
            if (Build.VERSION.SDK_INT >= 33 && !notificationRequested &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationRequested = true
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else open(notificationSettings)
        }
        if (Build.VERSION.SDK_INT >= 36) GuidePermissionRow(
            "Live Updates", notifications && live,
            w.t("Open Live Updates settings", "Настроить Live Updates", "Configurează Live Updates"),
        ) {
            open(Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName), notificationSettings)
        }
        if (Build.VERSION.SDK_INT >= 31) GuidePermissionRow(
            w.t("Exact timetable alarms", "Точные сигналы расписания", "Alarme exacte pentru orar"), exact,
            w.t("Allow exact alarms", "Разрешить точные сигналы", "Permite alarme exacte"),
        ) { open(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri)) }
        GuidePermissionRow(
            w.t("Background activity", "Работа в фоне", "Activitate în fundal"), unrestricted,
            w.t("Open battery settings", "Открыть настройки батареи", "Deschide setările bateriei"),
        ) { open(appDetails, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        Text(
            w.t("In app info, open Battery and check the background activity option.",
                "В сведениях о Lesson открой раздел «Батарея» и проверь настройку фоновой работы.",
                "În detaliile aplicației, deschide Baterie și verifică activitatea în fundal."),
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
        )
        if (failed) Text(
            w.t("Android could not open this page.", "Android не смог открыть этот раздел.", "Android nu a putut deschide această pagină."),
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun GuidePermissionRow(title: String, ready: Boolean, action: String, open: () -> Unit) {
    val w = LocalWords.current
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (ready) Text(w.t("Allowed", "Разрешено", "Permis"), color = MaterialTheme.colorScheme.primary)
            else LessonTextButton(onClick = open) { Text(action) }
        }
    }
}
