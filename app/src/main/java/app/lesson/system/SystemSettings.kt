package app.lesson.system

import android.Manifest
import android.content.Intent
import android.app.NotificationManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.lesson.ui.LocalWords
import app.lesson.ui.SectionTitle

@Composable fun SystemSettings() {
    val context=LocalContext.current
    val w=LocalWords.current
    val lifecycle=LocalLifecycleOwner.current
    var enabled by remember{mutableStateOf(SchoolReminders.enabled(context))}
    var allowed by remember{mutableStateOf(SchoolReminders.notificationsAllowed(context))}
    var denied by remember{mutableStateOf(false)}
    var failure by remember{mutableStateOf(false)}
    val supportsLiveUpdates = Build.VERSION.SDK_INT >= 36
    val liveUpdatesAllowed = remember { if (supportsLiveUpdates) runCatching {
        context.getSystemService(NotificationManager::class.java).canPostPromotedNotifications()
    }.getOrDefault(false) else false }
    fun change(value:Boolean){try{SchoolReminders.setEnabled(context,value);enabled=value;failure=false}catch(_:Exception){failure=true}}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        allowed=SchoolReminders.notificationsAllowed(context)
        denied=!granted
        if(granted&&allowed)change(true)
    }
    DisposableEffect(lifecycle,context){val observer=LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_RESUME){allowed=SchoolReminders.notificationsAllowed(context);enabled=SchoolReminders.enabled(context)}};lifecycle.lifecycle.addObserver(observer);onDispose{lifecycle.lifecycle.removeObserver(observer)}}
    Column {
        SectionTitle(w.t("School reminders","Учебные напоминания","Mementouri școlare"))
        ListItem(headlineContent={Text(w.t("Homework reminder","Напомнить о заданиях","Memento pentru teme"))},supportingContent={Text(w.t("Once a day, around 18:00. Android may delay delivery to save battery. No internet required.","Раз в день, примерно в 18:00. Android может задержать напоминание для экономии заряда. Интернет не нужен.","O dată pe zi, în jurul orei 18:00. Android poate întârzia livrarea pentru a economisi bateria. Fără internet."))},trailingContent={Switch(checked=enabled,onCheckedChange={value->
            if(!value)change(false)
            else if(Build.VERSION.SDK_INT>=33&&!allowed)permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else if(allowed)change(true)
            else denied=true
        })},colors=ListItemDefaults.colors(containerColor=Color.Transparent))
        if(denied||enabled&&!allowed) {
            Text(w.t("Notifications are disabled by Android. Allow them in system settings to receive reminders.","Уведомления отключены в Android. Разрешите их в системных настройках.","Notificările sunt dezactivate în Android. Permite-le din setările sistemului."),color=MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick={runCatching{context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName))}.onFailure{failure=true}}){Text(w.t("Notification settings","Настройки уведомлений","Setări de notificare"))}
        }
        if(failure)Text(w.t("Could not update reminders. Please try again.","Не удалось обновить напоминания. Повторите попытку.","Mementourile nu au putut fi actualizate. Încearcă din nou."),color=MaterialTheme.colorScheme.error)
        if (supportsLiveUpdates) {
            Text(w.t("Live lesson update", "Live Update урока", "Live Update pentru lecție"), style = MaterialTheme.typography.titleSmall)
            Text(
                if (liveUpdatesAllowed) w.t("Android allows promoted lesson updates.", "Android разрешает Live Updates урока.", "Android permite Live Updates pentru lecție.")
                else w.t("Allow Live Updates in Android so the current subject, next lesson and break appear on the lock screen.", "Разрешите Live Updates в Android, чтобы видеть текущий урок, следующий предмет и перемену на экране блокировки.", "Permite Live Updates în Android pentru a vedea lecția curentă, următoarea disciplină și pauza pe ecranul de blocare."),
                color=MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(onClick = {
                val intent = Intent("android.settings.MANAGE_APP_PROMOTED_NOTIFICATIONS")
                    .putExtra("android.provider.extra.APP_PACKAGE", context.packageName)
                runCatching { context.startActivity(intent) }
                    .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) } }
            }) { Text(w.t("Open Live Updates settings", "Настройки Live Updates", "Setări Live Updates")) }
        }
        Text(w.t("Home screen: add the Lesson widget using your launcher's widget picker. Tap its refresh icon after changing your timetable. Notifications may appear on a connected band if its companion app forwards Lesson notifications.","На главном экране добавьте виджет Lesson через меню виджетов лаунчера. После изменения расписания нажмите значок обновления. Уведомления могут появляться на браслете, если его приложение пересылает уведомления Lesson.","Adaugă widgetul Lesson din meniul de widgeturi al lansatorului. După modificarea orarului, apasă reîmprospătare. Notificările pot apărea pe o brățară dacă aplicația ei redirecționează notificările Lesson."),color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
