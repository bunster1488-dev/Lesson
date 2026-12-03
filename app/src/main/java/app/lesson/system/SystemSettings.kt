package app.lesson.system

import app.lesson.ui.LessonSwitch
import android.Manifest
import android.content.Intent
import android.app.NotificationManager
import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.PowerManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.lesson.ui.LessonButton
import app.lesson.ui.LessonOutlinedButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LocalWords
import app.lesson.ui.SectionTitle

@Composable fun SystemSettings(hasTimetableData: Boolean = true) {
    val context=LocalContext.current
    val w=LocalWords.current
    val lifecycle=LocalLifecycleOwner.current
    var enabled by remember{mutableStateOf(SchoolReminders.enabled(context))}
    var allowed by remember{mutableStateOf(SchoolReminders.notificationsAllowed(context))}
    var denied by remember{mutableStateOf(false)}
    var failure by remember{mutableStateOf(false)}
    val supportsLiveUpdates = Build.VERSION.SDK_INT >= 36
    var liveUpdatesAllowed by remember { mutableStateOf(if (supportsLiveUpdates) runCatching {
        context.getSystemService(NotificationManager::class.java).canPostPromotedNotifications()
    }.getOrDefault(false) else false) }
    var exactAlarmsAllowed by remember { mutableStateOf(Build.VERSION.SDK_INT < 31 || runCatching { context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms() }.getOrDefault(false)) }
    var batteryUnrestricted by remember { mutableStateOf(runCatching { context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(false)) }
    fun change(value:Boolean){try{SchoolReminders.setEnabled(context,value);enabled=value;failure=false}catch(_:Exception){failure=true}}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        allowed=SchoolReminders.notificationsAllowed(context)
        denied=!granted
        if(granted&&allowed)change(true)
    }
    DisposableEffect(lifecycle,context){val observer=LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_RESUME){allowed=SchoolReminders.notificationsAllowed(context);enabled=SchoolReminders.enabled(context);exactAlarmsAllowed=Build.VERSION.SDK_INT<31||runCatching{context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()}.getOrDefault(false);batteryUnrestricted=runCatching{context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)}.getOrDefault(false);liveUpdatesAllowed=supportsLiveUpdates&&runCatching{context.getSystemService(NotificationManager::class.java).canPostPromotedNotifications()}.getOrDefault(false)}};lifecycle.lifecycle.addObserver(observer);onDispose{lifecycle.lifecycle.removeObserver(observer)}}
    Column {
        SectionTitle(w.t("Startup and background check", "Проверка запуска и фона", "Verificare pornire și fundal"))
        ListItem(headlineContent={Text(w.t("Notification permission", "Разрешение уведомлений", "Permisiune notificări"))},supportingContent={Text(if(allowed)w.t("Granted", "Разрешено", "Permis") else w.t("Missing: Lesson cannot post the Live Update or reminders.", "Не выдано: Lesson не сможет показывать Live Update и напоминания.", "Lipsește: Lesson nu poate afișa Live Update sau mementouri."))},colors=ListItemDefaults.colors(containerColor=Color.Transparent))
        ListItem(headlineContent={Text(w.t("Exact schedule alarms", "Точные сигналы расписания", "Alarme exacte pentru orar"))},supportingContent={Text(if(exactAlarmsAllowed)w.t("Allowed", "Разрешены", "Permise") else w.t("Missing: Android may delay the background lesson update to save battery.", "Не разрешены: Android может задержать фоновое обновление ради экономии батареи.", "Lipsește: Android poate întârzia actualizarea pentru a economisi bateria."))},colors=ListItemDefaults.colors(containerColor=Color.Transparent))
        if(!exactAlarmsAllowed && Build.VERSION.SDK_INT>=Build.VERSION_CODES.S) LessonOutlinedButton(onClick={runCatching{context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,android.net.Uri.parse("package:${context.packageName}"))) }},modifier=androidx.compose.ui.Modifier.fillMaxWidth()){Text(w.t("Allow exact alarms", "Разрешить точные сигналы", "Permite alarme exacte"))}
        ListItem(headlineContent={Text(w.t("Battery background access", "Фоновая работа и батарея", "Acces în fundal și baterie"))},supportingContent={Text(if(batteryUnrestricted)w.t("Unrestricted", "Без ограничений", "Fără restricții") else w.t("Battery optimization is active. Android or the phone maker may defer background alarms.", "Экономия батареи активна. Android или прошивка телефона могут отложить фоновые сигналы.", "Optimizarea bateriei este activă. Android poate amâna alarmele în fundal."))},colors=ListItemDefaults.colors(containerColor=Color.Transparent))
        if(!batteryUnrestricted) LessonOutlinedButton(onClick={runCatching{context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:${context.packageName}"))) }},modifier=androidx.compose.ui.Modifier.fillMaxWidth()){Text(w.t("Review app battery settings", "Проверить настройки батареи", "Verifică setările bateriei"))}
        ListItem(headlineContent={Text(w.t("Timetable data", "Данные расписания", "Datele orarului"))},supportingContent={Text(if(hasTimetableData)w.t("Ready", "Готово", "Pregătit") else w.t("No lessons are saved yet; Live Updates will start after you add a timetable.", "Уроки ещё не добавлены; Live Updates начнутся после сохранения расписания.", "Nu există lecții salvate; Live Updates vor începe după adăugarea orarului."))},colors=ListItemDefaults.colors(containerColor=Color.Transparent))
        SectionTitle(w.t("School reminders","Учебные напоминания","Mementouri școlare"))
        ListItem(headlineContent={Text(w.t("Homework reminder","Напомнить о заданиях","Memento pentru teme"))},supportingContent={Text(w.t("Once a day, around 18:00. Android may delay delivery to save battery. No internet required.","Раз в день, примерно в 18:00. Android может задержать напоминание для экономии заряда. Интернет не нужен.","O dată pe zi, în jurul orei 18:00. Android poate întârzia livrarea pentru a economisi bateria. Fără internet."))},trailingContent={LessonSwitch(checked=enabled,onCheckedChange={value->
            if(!value)change(false)
            else if(Build.VERSION.SDK_INT>=33&&!allowed)permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else if(allowed)change(true)
            else denied=true
        })},colors=ListItemDefaults.colors(containerColor=Color.Transparent))
        if(denied||enabled&&!allowed) {
            Text(w.t("Notifications are disabled by Android. Allow them in system settings to receive reminders.","Уведомления отключены в Android. Разрешите их в системных настройках.","Notificările sunt dezactivate în Android. Permite-le din setările sistemului."),color=MaterialTheme.colorScheme.onSurfaceVariant)
            LessonTextButton(onClick={runCatching{context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName))}.onFailure{failure=true}}){Text(w.t("Notification settings","Настройки уведомлений","Setări de notificare"))}
        }
        if(failure)Text(w.t("Could not update reminders. Please try again.","Не удалось обновить напоминания. Повторите попытку.","Mementourile nu au putut fi actualizate. Încearcă din nou."),color=MaterialTheme.colorScheme.error)
        if (supportsLiveUpdates) {
            Text(w.t("Live lesson update", "Live Update урока", "Live Update pentru lecție"), style = MaterialTheme.typography.titleSmall)
            Text(
                if (liveUpdatesAllowed) w.t("Lesson updates are allowed on the lock screen and other Android surfaces.", "Live Updates урока разрешены на экране блокировки и других экранах Android.", "Live Updates pentru lecție sunt permise pe ecranul de blocare și în alte zone Android.")
                else w.t("Allow Live Updates in Android so the active lesson can appear on the lock screen, in the notification drawer and as a status chip.", "Разрешите Live Updates в Android, чтобы текущий урок отображался на экране блокировки, в шторке уведомлений и статусным чипом.", "Permite Live Updates în Android pentru ca lecția activă să apară pe ecranul de blocare, în panoul notificărilor și ca indicator de stare."),
                color=MaterialTheme.colorScheme.onSurfaceVariant
            )
            LessonTextButton(onClick = {
                val intent = Intent("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS")
                    .putExtra("android.provider.extra.APP_PACKAGE", context.packageName)
                runCatching { context.startActivity(intent) }
                    .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) } }
            }) { Text(w.t("Open Live Updates settings", "Настройки Live Updates", "Setări Live Updates")) }
        }
        val appWidgetManager = remember(context) { AppWidgetManager.getInstance(context) }
        val canPinWidget = Build.VERSION.SDK_INT >= 26 && appWidgetManager.isRequestPinAppWidgetSupported
        var widgetAddState by remember { mutableIntStateOf(0) }
        fun pinWidget(provider: Class<out android.appwidget.AppWidgetProvider>) {
            val requested = canPinWidget && runCatching {
                appWidgetManager.requestPinAppWidget(ComponentName(context, provider), null, null)
            }.getOrDefault(false)
            widgetAddState = if (requested) 1 else 2
        }
        LessonOutlinedButton(onClick = { pinWidget(LessonWidget::class.java) }, modifier = Modifier.fillMaxWidth()) {
            Text(w.t("Add timetable to home screen", "Добавить расписание на главный экран", "Adaugă orarul pe ecranul principal"))
        }
        LessonOutlinedButton(onClick = { pinWidget(LessonTimerWidget::class.java) }, modifier = Modifier.fillMaxWidth()) {
            Text(w.t("Add lesson timer to home screen", "Добавить таймер урока на главный экран", "Adaugă cronometrul lecției pe ecranul principal"))
        }
        LessonOutlinedButton(onClick = { pinWidget(LessonCustomWidget::class.java) }, modifier = Modifier.fillMaxWidth()) {
            Text(w.t("Add custom widget", "Добавить настраиваемый виджет", "Adaugă un widget personalizat"))
        }
        Text(
            when (widgetAddState) {
                1 -> w.t("Confirm the add request in your launcher. The widget updates at lesson changes and shows the live countdown.", "Подтвердите добавление в лаунчере. Виджет показывает расписание и обновляется при смене урока.", "Confirmă adăugarea în lansator. Widgetul afișează orarul și se actualizează la schimbarea lecției.")
                2 -> w.t("This launcher can't place widgets from inside Lesson. Long-press the home screen, choose Widgets, then add Lesson.", "Этот лаунчер не позволяет добавить виджет из приложения. Удерживайте главный экран → «Виджеты» → добавьте Lesson.", "Acest lansator nu poate plasa widgeturi din Lesson. Ține apăsat pe ecranul principal, alege Widgeturi și adaugă Lesson.")
                else -> w.t("Android Live Updates appear in the notification drawer, lock screen and status chip when the system allows them. The launcher home screen uses this Lesson timetable widget.", "Системный Live Update появляется в шторке, на экране блокировки и статусным чипом, если Android разрешил продвижение. На домашнем экране лаунчера расписание показывает отдельный виджет Lesson.", "Live Updates apar în notificări, pe ecranul de blocare și ca indicator dacă Android permite promovarea. Ecranul principal al lansatorului folosește widgetul Lesson.")
            }
            , color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
