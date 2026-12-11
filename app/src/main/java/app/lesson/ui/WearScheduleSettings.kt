package app.lesson.ui

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Watch
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.lesson.system.WearBridgeProvider
import app.lesson.system.WearPresence
import app.lesson.system.WearProbeOutcome
import app.lesson.system.WearScheduleWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date
import java.util.Locale

internal const val WEAR_CONNECT_LANGUAGE = "app.lesson.ui.WEAR_CONNECT_LANGUAGE"

@Composable
internal fun WearScheduleSettings(
    onOpenTimetable: (() -> Unit)? = null,
    connectOnOpen: Boolean = false,
    onCloseConnection: (() -> Unit)? = null,
    showChat: Boolean = true,
) {
    val context = LocalContext.current
    val app = context.applicationContext
    val w = LocalWords.current
    val companion = app.packageName == WearBridgeProvider.COMPANION
    if (companion && connectOnOpen) {
        WearBandConnection(onCloseConnection)
        return
    }
    if (showChat) {
        if (companion) WearChatReceiver() else WearChatSettings()
    }
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(WearBridgeProvider.enabled(app)) }
    var connectUnavailable by rememberSaveable { mutableStateOf(false) }
    var authorizing by remember { mutableStateOf(false) }
    var authorizationFailed by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var probeReport by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<Bundle?>(null) }
    var statusRead by remember { mutableStateOf(false) }
    var legacy by remember(app) { mutableStateOf(WearBridgeProvider.usesLegacy(app)) }
    var legacyAvailable by remember(app) { mutableStateOf(WearBridgeProvider.legacyAvailable(app)) }
    var background by remember(app) { mutableStateOf(WearPresence.configured(app)) }
    LifecycleResumeEffect(app) {
        legacy = WearBridgeProvider.usesLegacy(app)
        legacyAvailable = WearBridgeProvider.legacyAvailable(app)
        background = WearPresence.configured(app)
        onPauseOrDispose {}
    }
    fun openConnection(packageName: String) {
        val intent = Intent()
            .setComponent(ComponentName(packageName, WearConnectActivity::class.java.name))
            .putExtra(WEAR_CONNECT_LANGUAGE, w.language)
        connectUnavailable = try {
            context.startActivity(intent)
            false
        } catch (_: ActivityNotFoundException) {
            true
        } catch (_: SecurityException) {
            true
        }
    }
    LaunchedEffect(app, companion, enabled, legacy) {
        while (true) {
            status = withContext(Dispatchers.IO) {
                if (companion) WearScheduleWorker.status(app) else WearBridgeProvider.companionStatus(app)
            }
            statusRead = true
            delay(2_000)
        }
    }
    if (companion) {
        Text(w.t("Enable sharing in the normal Lesson. Turn on sync on the band and leave Timetable open.",
            "Включите передачу в обычном Lesson. На браслете включите обмен и оставьте «Расписание» открытым.",
            "Activează partajarea în Lesson. Pornește sincronizarea pe brățară și lasă deschis ecranul Orar."))
        LessonOutlinedButton(enabled = !authorizing && !testing, modifier = Modifier.fillMaxWidth(), onClick = {
            authorizing = true
            authorizationFailed = false
            scope.launch {
                try {
                    authorizationFailed = !WearScheduleWorker.authorize(app)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    authorizationFailed = true
                } finally {
                    authorizing = false
                }
            }
        }) {
            Text(if (authorizing) w.t("Connecting…", "Подключаемся…", "Se conectează…")
                else w.t("Send timetable", "Отправить расписание", "Trimite orarul"))
        }
        if (authorizationFailed) Text(w.t("No authorized band found in Mi Fitness.",
            "Нет браслета с разрешением в Mi Fitness.", "Nu s-a găsit o brățară autorizată în Mi Fitness."))
        Text(w.t("For the connection test, open Connection test on the band and tap Start.",
            "Для теста откройте на браслете «Проверка связи» и нажмите «Начать».",
            "Pentru test, deschide Test conexiune pe brățară și apasă Începe."),
            style = MaterialTheme.typography.bodySmall)
        LessonOutlinedButton(enabled = !authorizing && !testing, modifier = Modifier.fillMaxWidth(), onClick = {
            testing = true
            probeReport = ""
            scope.launch {
                try {
                    val result = WearScheduleWorker.diagnose(app) { event ->
                        probeReport = "${event.stage} · ${event.code}"
                    }
                    probeReport = if (result.outcome == WearProbeOutcome.BUSY) {
                        w.t("Timetable transfer is running. Retry in a moment.", "Идёт передача расписания. Повторите проверку чуть позже.",
                            "Orarul se transmite. Reîncearcă în scurt timp.")
                    } else result.diagnosticsText()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    probeReport = w.t("Could not run the connection test", "Не удалось запустить проверку связи", "Testul conexiunii nu a putut porni")
                } finally {
                    testing = false
                }
            }
        }) {
            Text(if (testing) w.t("Testing…", "Проверяем…", "Se testează…")
                else w.t("Test connection (PING)", "Проверить связь (PING)", "Testează conexiunea (PING)"))
        }
        if (probeReport.isNotBlank()) Text(probeReport, style = MaterialTheme.typography.bodySmall)
    } else {
        val authorizedAt = status?.getLong("authorized-at") ?: 0L
        WearConnectionOverview(
            if (legacy) "Lesson Wear XMS" else w.t("Direct connection", "Прямое подключение", "Conexiune directă"),
            if (background) w.t("Background access configured", "Фоновый доступ настроен", "Acces în fundal configurat")
            else w.t("Via Bluetooth and Mi Fitness", "Через Bluetooth и Mi Fitness", "Prin Bluetooth și Mi Fitness"),
            background,
        )
        if (authorizedAt == 0L && !background) {
            Text(w.t("Pair the band in Mi Fitness, then connect Lesson.",
                "Сначала подключите браслет в Mi Fitness. Затем подключите Lesson.",
                "Asociază brățara în Mi Fitness, apoi conectează Lesson."),
                style = MaterialTheme.typography.bodyMedium)
            LessonButton(onClick = { openConnection(WearBridgeProvider.selectedPackage(app)) }) {
                Text(w.t("Connect band", "Подключить браслет", "Conectează brățara"))
            }
        } else {
            LessonTextButton(onClick = { openConnection(WearBridgeProvider.selectedPackage(app)) }) {
                Text(w.t("Connection settings", "Настроить подключение", "Setările conexiunii"))
            }
        }
        if (legacy) {
            Text(w.t("Lesson Wear XMS is selected. Its receiver uses a waiting notification.",
                "Выбран Lesson Wear XMS. Его приёмник показывает уведомление об ожидании.",
                "Este selectat Lesson Wear XMS. Receptorul său afișează o notificare de așteptare."),
                style = MaterialTheme.typography.bodySmall)
            LessonOutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { openConnection(WearBridgeProvider.MAIN) }) {
                Text(w.t("Connect directly in Lesson", "Подключить напрямую в Lesson", "Conectează direct în Lesson"))
            }
        } else {
            if (WearPresence.supported(app) && !background) Text(
                w.t("To receive band requests while Lesson is closed, set up background access in Connect band.",
                    "Для приёма запросов при закрытом Lesson настройте фоновый доступ в «Подключить браслет».",
                    "Pentru a primi cereri cu Lesson închis, configurează accesul în fundal din Conectează brățara."),
                style = MaterialTheme.typography.bodySmall)
            if (legacyAvailable) {
                LessonOutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    if (WearBridgeProvider.selectTransport(context, useLegacy = true)) {
                        legacy = true
                        openConnection(WearBridgeProvider.COMPANION)
                    }
                }) {
                    Text(w.t("Use installed Lesson Wear XMS", "Использовать установленный Lesson Wear XMS",
                        "Folosește Lesson Wear XMS instalat"))
                }
            }
        }
        if (connectUnavailable) {
            Text(
                w.t(
                    "Could not open band setup.",
                    "Не удалось открыть настройку браслета.",
                    "Configurarea brățării nu s-a putut deschide.",
                ),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        } else if (authorizedAt > 0) {
            val time = formatWearTimestamp(app, authorizedAt)
            Text(
                w.t(
                    "Band access last confirmed · $time",
                    "Доступ к браслету подтверждён · $time",
                    "Ultima confirmare a accesului la brățară · $time",
                ),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (onOpenTimetable != null) {
            LessonTextButton(onClick = onOpenTimetable) {
                Text(w.t("Open timetable", "Открыть расписание", "Deschide orarul"))
            }
        }
        WearSettingSwitch(
            w.t("Sync timetable", "Синхронизировать расписание", "Sincronizează orarul"),
            enabled,
            description = w.t("Shares the next seven days via Bluetooth.", "Передаёт ближайшие семь дней по Bluetooth.",
                "Trimite următoarele șapte zile prin Bluetooth."),
        ) { allow ->
            enabled = allow
            WearBridgeProvider.setEnabled(app, allow)
            scope.launch(Dispatchers.IO) { WearBridgeProvider.applyEnabledState(app) }
        }
        if (!enabled) return
        Text(
            w.t(
                "On the band, turn on sync and leave Timetable open.",
                "На браслете включите синхронизацию и оставьте «Расписание» открытым.",
                "Pe brățară, pornește sincronizarea și lasă deschis ecranul Orar.",
            ),
            style = MaterialTheme.typography.bodySmall,
        )
        LessonTextButton(onClick = {
            scope.launch(Dispatchers.IO) { WearBridgeProvider.refreshCompanion(app, force = true) }
        }) {
            Text(w.t("Send timetable", "Отправить расписание", "Trimite orarul"))
        }
    }
    val reported = status
    val state = reported?.getString("state")
    Text(when (state) {
        "disabled" -> w.t("Timetable sharing is off in the normal Lesson", "Передача расписания выключена в обычном Lesson",
            "Partajarea orarului este oprită în Lesson")
        "queued" -> w.t("Timetable queued for delivery", "Расписание в очереди на отправку", "Orarul este în coadă pentru trimitere")
        "connecting" -> w.t("Looking for the band…", "Ищем браслет…", "Se caută brățara…")
        "watch-unavailable", "discovery-timeout" -> w.t("Band unavailable", "Браслет недоступен", "Brățara este indisponibilă")
        "sending" -> w.t("Sending timetable…", "Передаём расписание…", "Se trimite orarul…")
        "permission", "permission-timeout" -> if (companion) {
            w.t("Tap Send timetable to grant access.", "Нажмите «Отправить расписание», чтобы дать доступ.",
                "Apasă Trimite orarul pentru a acorda acces.")
        } else {
            w.t("Tap Connect band to grant access.", "Нажмите «Подключить браслет», чтобы дать доступ.",
                "Apasă Conectează brățara pentru a acorda acces.")
        }
        "waiting-ack" -> w.t("Waiting for the band to save the timetable…", "Ждём сохранения расписания на браслете…", "Se așteaptă salvarea orarului pe brățară…")
        "no-ack" -> w.t("No confirmation. Leave Timetable open on the band.", "Нет подтверждения. Оставьте «Расписание» открытым на браслете.",
            "Nu există confirmare. Lasă deschis ecranul Orar pe brățară.")
        "listener-busy", "listener-timeout", "send-timeout" -> w.t("Bluetooth transfer interrupted. Try again.", "Передача по Bluetooth прервалась. Попробуйте снова.",
            "Transferul Bluetooth a fost întrerupt. Încearcă din nou.")
        "confirmed" -> w.t("Timetable confirmed by the band", "Браслет подтвердил расписание", "Orarul a fost confirmat de brățară")
        "error" -> w.t("Could not send the timetable", "Не удалось отправить расписание", "Orarul nu a putut fi trimis")
        else -> when {
            !statusRead -> w.t("Checking timetable status…", "Проверяем статус расписания…", "Verificăm starea orarului…")
            reported == null && legacy -> w.t("Lesson Wear XMS unavailable", "Lesson Wear XMS недоступен", "Lesson Wear XMS este indisponibil")
            else -> w.t("Waiting for the first sync", "Ожидаем первую синхронизацию", "Se așteaptă prima sincronizare")
        }
    }, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    if (state in setOf("no-ack", "confirmed") && reported?.containsKey("ack-same-node") == true) {
        val received = reported.getInt("ack-same-node")
        val matched = reported.getInt("ack-matched")
        Text(
            w.t("Last transfer · $received band messages, $matched matching confirmations",
                "Последняя отправка · сообщений от браслета $received, совпавших подтверждений $matched",
                "Ultimul transfer · $received mesaje de la brățară, $matched confirmări valide"),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    val confirmedAt = reported?.getLong("confirmed-at") ?: 0L
    if (confirmedAt > 0) {
        val whenText = formatWearTimestamp(app, confirmedAt)
        Text(w.t("Last confirmation", "Последнее подтверждение", "Ultima confirmare") + " · " + whenText)
    }
}

@Composable
private fun WearConnectionOverview(title: String, status: String, backgroundAccess: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = lessonTabShape(22.dp), color = colors.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.lessonFeatureDrawing(LessonFeature.Devices).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.PhoneAndroid, contentDescription = null, tint = colors.onSurfaceVariant)
                Icon(Icons.Outlined.Bluetooth, contentDescription = null,
                    tint = if (backgroundAccess) colors.primary else colors.onSurfaceVariant)
                Icon(Icons.Outlined.Watch, contentDescription = null, tint = colors.onSurfaceVariant)
                Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            }
            Text(status, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

private fun formatWearTimestamp(context: Context, time: Long): String {
    val date = Date(time)
    return DateFormat.getDateFormat(context).format(date) + " " + DateFormat.getTimeFormat(context).format(date)
}

@Composable
private fun WearBandConnection(onClose: (() -> Unit)?) {
    val app = LocalContext.current.applicationContext
    val w = LocalWords.current
    var resumed by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }
    var authorized by rememberSaveable { mutableStateOf<Boolean?>(null) }

    LifecycleResumeEffect(app) {
        resumed = true
        onPauseOrDispose {}
    }
    LaunchedEffect(app, resumed, attempt) {
        if (!resumed || authorized != null) return@LaunchedEffect
        authorized = try {
            WearScheduleWorker.authorize(app, sendTimetable = false)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            false
        }
    }
    Text(
        when (authorized) {
            true -> w.t(
                "Lesson Wear XMS has access to your band.",
                "Lesson Wear XMS получил доступ к браслету.",
                "Lesson Wear XMS are acces la brățară.",
            )
            false -> w.t(
                "Could not get access. Check that your band is connected in Mi Fitness and Lesson Wear is installed on the band.",
                "Не удалось получить доступ. Проверьте, что браслет подключён в Mi Fitness и на нём установлен Lesson Wear.",
                "Nu s-a putut obține accesul. Verifică dacă brățara este conectată în Mi Fitness și dacă Lesson Wear este instalat pe brățară.",
            )
            null -> w.t(
                "Requesting access to the band…",
                "Запрашиваем доступ к браслету…",
                "Se solicită acces la brățară…",
            )
        },
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
    if (authorized == false) {
        LessonButton(modifier = Modifier.fillMaxWidth(), onClick = {
            authorized = null
            attempt++
        }) {
            Text(w.t("Try again", "Попробовать снова", "Încearcă din nou"))
        }
    }
    if (onClose != null) {
        LessonOutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = onClose) {
            Text(w.t("Back to Lesson", "Вернуться в Lesson", "Înapoi la Lesson"))
        }
    }
}

@Composable
internal fun WearCompanionApp(
    connectOnOpen: Boolean = false,
    language: String? = null,
    onCloseConnection: (() -> Unit)? = null,
    chatSession: Boolean = false,
    localConnection: (@Composable () -> Unit)? = null,
) {
    val app = LocalContext.current.applicationContext
    if (!connectOnOpen && !chatSession) {
        LifecycleResumeEffect(app) {
            WearScheduleWorker.refresh(app)
            onPauseOrDispose {}
        }
    }
    CompositionLocalProvider(LocalWords provides Words(language ?: Locale.getDefault().language)) {
        LessonTheme(Preferences()) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(if (localConnection != null) "Lesson Wear" else "Lesson Wear XMS", style = MaterialTheme.typography.headlineMedium)
                    if (localConnection != null) localConnection()
                    else if (chatSession) WearChatReceiver(onCloseConnection)
                    else WearScheduleSettings(connectOnOpen = connectOnOpen, onCloseConnection = onCloseConnection)
                }
            }
        }
    }
}
