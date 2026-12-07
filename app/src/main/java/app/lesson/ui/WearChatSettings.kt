package app.lesson.ui

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lesson.ai.RemoteAiConfigStore
import app.lesson.system.WearBridgeProvider
import app.lesson.system.WearChatPhone
import app.lesson.system.WearChatRelay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val WEAR_CHAT_SESSION = "app.lesson.ui.WEAR_CHAT_SESSION"

@Composable
internal fun WearChatSettings() {
    val context = LocalContext.current
    val app = context.applicationContext
    val w = LocalWords.current
    var enabled by remember(app) { mutableStateOf(WearChatPhone.enabled(app)) }
    var remote by remember(app) { mutableStateOf(WearChatPhone.remoteEnabled(app)) }
    var customRemote by remember(app) { mutableStateOf(WearChatPhone.customRemoteEnabled(app)) }
    var automaticWebSearch by remember(app) { mutableStateOf(WearChatPhone.automaticWebSearchEnabled(app)) }
    var globalCloud by remember(app) { mutableStateOf(RemoteAiConfigStore.isEnabled(app)) }
    var savedProvider by remember(app) { mutableStateOf(RemoteAiConfigStore.hasSavedChatProvider(app)) }
    var cloudSetupFailed by remember { mutableStateOf(false) }
    var cloudUpdating by remember { mutableStateOf(false) }
    var unavailable by remember { mutableStateOf(false) }
    var accessReady by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(app, enabled) {
        globalCloud = RemoteAiConfigStore.isEnabled(app)
        savedProvider = RemoteAiConfigStore.hasSavedChatProvider(app)
        cloudSetupFailed = false
        val monitor = if (enabled) scope.launch {
            while (true) {
                val status = withContext(Dispatchers.IO) { WearBridgeProvider.companionChatStatus(app) }
                accessReady = status?.getBoolean("permission-granted") == true &&
                    status.getString("state") in setOf("CONNECTING", "LISTENING")
                delay(1_500)
            }
        } else null
        onPauseOrDispose { monitor?.cancel() }
    }
    fun openSetup() {
        val intent = Intent().setComponent(ComponentName(WearBridgeProvider.selectedPackage(app), WearConnectActivity::class.java.name))
            .putExtra(WEAR_CONNECT_LANGUAGE, w.language).putExtra(WEAR_CHAT_SESSION, true)
        unavailable = try {
            context.startActivity(intent)
            false
        } catch (_: ActivityNotFoundException) {
            true
        } catch (_: SecurityException) {
            true
        }
    }
    WearSettingSwitch(
        w.t("AI chat on the band", "ИИ-чат на браслете", "Chat IA pe brățară"),
        enabled,
        description = w.t("Answers are saved in Chats from the band.", "Ответы сохраняются в «Чатах с часов».",
            "Răspunsurile se salvează în Chaturi de pe brățară."),
    ) { allow ->
        if (WearChatPhone.setEnabled(app, allow)) enabled = allow
        remote = WearChatPhone.remoteEnabled(app)
        customRemote = WearChatPhone.customRemoteEnabled(app)
        if (enabled && !WearBridgeProvider.startChatRelay(context)) openSetup()
    }
    if (!enabled) return

    WearSettingSwitch(
        w.t("Cloud AI in Lesson", "Облачный ИИ в Lesson", "IA în cloud în Lesson"),
        globalCloud,
        enabled = !cloudUpdating && (globalCloud || savedProvider),
        description = if (!savedProvider || cloudSetupFailed) w.t(
            "Set up a provider and model in Lesson’s AI settings.",
            "Сохраните рабочий профиль с моделью в настройках ИИ Lesson.",
            "Configurează un furnizor și un model în setările IA Lesson.",
        ) else null,
    ) { allow ->
        cloudUpdating = true
        scope.launch {
            cloudSetupFailed = withContext(Dispatchers.IO) {
                runCatching { RemoteAiConfigStore.setEnabled(app, allow) }.isFailure
            }
            globalCloud = RemoteAiConfigStore.isEnabled(app)
            cloudUpdating = false
        }
    }
    WearSettingSwitch(
        w.t("Allow cloud AI from the band", "Разрешить облачный ИИ с браслета", "Permite IA în cloud de pe brățară"),
        globalCloud && remote,
        enabled = globalCloud && !cloudUpdating,
        description = w.t("Allows quick requests to use the selected provider.",
            "Разрешает отправлять быстрые команды выбранному провайдеру.",
            "Permite cererilor rapide să folosească furnizorul ales."),
    ) { allow ->
        WearChatPhone.setRemoteEnabled(app, allow)
        remote = WearChatPhone.remoteEnabled(app)
        customRemote = WearChatPhone.customRemoteEnabled(app)
    }
    WearSettingSwitch(
        w.t("Allow cloud AI in new chats", "Разрешить облако в новых чатах", "Permite IA în cloud în chaturile noi"),
        globalCloud && customRemote,
        enabled = globalCloud && remote && !cloudUpdating,
        description = w.t("Sends the question and up to four exchanges already sent to this provider.",
            "Провайдер получает вопрос и до четырёх обменов из чата, уже отправленных ему.",
            "Furnizorul primește întrebarea și până la patru schimburi trimise anterior către el."),
    ) { allow ->
        WearChatPhone.setCustomRemoteEnabled(app, allow)
        customRemote = WearChatPhone.customRemoteEnabled(app)
    }
    WearSettingSwitch(
        w.t("Automatic web search from the band", "Автоматический веб-поиск с браслета", "Căutare web automată de pe brățară"),
        automaticWebSearch,
        description = w.t("When a question needs current information, Lesson may send it to the phone’s search provider.",
            "Если вопрос требует свежих данных, Lesson может отправить его поисковому сервису телефона.",
            "Când o întrebare cere informații actuale, Lesson o poate trimite serviciului de căutare de pe telefon."),
    ) { allow ->
        WearChatPhone.setAutomaticWebSearchEnabled(app, allow)
        automaticWebSearch = allow
    }
    if (globalCloud && customRemote) {
        Text(w.t("On the band clock, swipe down three times. Open Model and Refresh models.",
            "На часах трижды смахните вниз. Откройте «Модель» → «Обновить список».",
            "Pe ceas glisează în jos de trei ori. Deschide Model → Actualizează lista."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (!accessReady) {
        LessonOutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = ::openSetup) {
            Text(w.t("Set up band access", "Настроить доступ к браслету", "Configurează accesul la brățară"))
        }
    }
    if (unavailable) Text(w.t("Could not open band setup.",
        "Не удалось открыть настройку браслета.", "Configurarea brățării nu s-a putut deschide."))
}

@Composable
internal fun WearSettingSwitch(
    title: String,
    checked: Boolean,
    enabled: Boolean = true,
    description: String? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (description != null) Text(description, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LessonSwitch(checked, onCheckedChange, enabled = enabled,
            modifier = Modifier.semantics { contentDescription = title })
    }
}

@Composable
internal fun WearChatReceiver(onClose: (() -> Unit)? = null) {
    val w = LocalWords.current
    val state by WearChatRelay.state.collectAsStateWithLifecycle()
    val delivery by WearChatRelay.sharedDelivery.collectAsStateWithLifecycle()
    Text(w.t("Wear AI Chat", "ИИ-чат на браслете", "Chat IA pe brățară"),
        style = MaterialTheme.typography.titleMedium)
    Text(when (state) {
        WearChatRelay.State.OFF -> w.t(
            "Allow Nearby devices to set up automatic reception on this phone.",
            "Разрешите доступ к устройствам поблизости для автоматического приёма.",
            "Permite accesul la dispozitivele din apropiere pentru recepția automată.")
        WearChatRelay.State.CONNECTING -> w.t("Connecting to the band…", "Подключаемся к браслету…", "Se conectează la brățară…")
        WearChatRelay.State.LISTENING -> w.t("Waiting for requests from the band", "Ждём запросов с браслета", "Se așteaptă cereri de la brățară")
        WearChatRelay.State.NOT_ENABLED -> w.t("Turn on Wear chat in Lesson settings.",
            "Включите чат на браслете в настройках Lesson.", "Activează chatul pe brățară în setările Lesson.")
        WearChatRelay.State.UNAVAILABLE -> w.t("Waiting to reconnect to the band", "Ждём переподключения браслета",
            "Se așteaptă reconectarea brățării")
    }, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    if (delivery != WearChatRelay.SharedDelivery.NONE) {
        Text(when (delivery) {
            WearChatRelay.SharedDelivery.SENDING -> w.t("Sending a shared answer…", "Отправляем выбранный ответ…", "Se trimite răspunsul ales…")
            WearChatRelay.SharedDelivery.CONFIRMED -> w.t("The band received the shared answer.", "Браслет принял выбранный ответ.", "Brățara a primit răspunsul ales.")
            WearChatRelay.SharedDelivery.NO_ACK -> w.t("The band did not confirm the shared answer.", "Браслет не подтвердил выбранный ответ.", "Brățara nu a confirmat răspunsul ales.")
            WearChatRelay.SharedDelivery.NONE -> ""
        }, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
    if (onClose != null) LessonOutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = onClose) {
        Text(w.t("Back to Lesson", "Вернуться в Lesson", "Înapoi la Lesson"))
    }
}
