package app.lesson.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.lifecycleScope
import app.lesson.system.WearBridgeProvider
import app.lesson.system.WearChatReceiverService
import app.lesson.system.WearChatRelay
import app.lesson.system.WearPresence
import app.lesson.system.WearScheduleWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Starts Xiaomi authorization and Android's optional device-presence consent while Lesson is visible. */
class WearConnectActivity : ComponentActivity() {
    private var askedForPermissions = false
    private var starting = false
    private var authorized by mutableStateOf<Boolean?>(null)
    private var requestingAssociation by mutableStateOf(false)
    private var presenceConfigured by mutableStateOf(false)
    private var associationFailed by mutableStateOf(false)
    private val chatSession get() = intent.getBooleanExtra(WEAR_CHAT_SESSION, false)
    private val local get() = packageName == WearBridgeProvider.MAIN
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (WearChatReceiverService.hasPermission(this)) authorize()
        else if (local) authorized = false
    }
    private val picker = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        completeAssociation(result.resultCode == Activity.RESULT_OK && WearPresence.accept(this, result.data))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        askedForPermissions = savedInstanceState?.getBoolean("askedForPermissions") == true
        presenceConfigured = WearPresence.configured(this)
        enableEdgeToEdge()
        setContent {
            WearCompanionApp(
                connectOnOpen = true,
                language = intent.getStringExtra(WEAR_CONNECT_LANGUAGE),
                onCloseConnection = ::finish,
                chatSession = chatSession,
                localConnection = if (local) ({ LocalConnection() }) else null,
            )
        }
    }

    override fun onStart() {
        super.onStart()
        WearChatRelay.setVisible(this, this, true)
    }

    override fun onResume() {
        super.onResume()
        if ((!local && !chatSession) || (local && authorized != null)) return
        beginAuthorization()
    }

    override fun onStop() {
        WearChatRelay.setVisible(this, this, false)
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("askedForPermissions", askedForPermissions)
        super.onSaveInstanceState(outState)
    }

    private fun beginAuthorization() {
        val missing = buildList {
            if (!WearChatReceiverService.hasPermission(this@WearConnectActivity)) add(Manifest.permission.BLUETOOTH_CONNECT)
            if (!local && Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (missing.isNotEmpty() && !askedForPermissions) {
            askedForPermissions = true
            permissions.launch(missing.toTypedArray())
        } else if (WearChatReceiverService.hasPermission(this)) authorize()
        else if (local) authorized = false
    }

    private fun authorize() {
        if (starting) return
        starting = true
        lifecycleScope.launch {
            try {
                val granted = WearScheduleWorker.authorize(this@WearConnectActivity, sendTimetable = false)
                authorized = granted && (!local || WearBridgeProvider.selectTransport(this@WearConnectActivity, useLegacy = false))
                if (authorized == true) {
                    WearBridgeProvider.startChatRelay(this@WearConnectActivity)
                    if (local && WearBridgeProvider.enabled(this@WearConnectActivity)) {
                        WearScheduleWorker.refresh(this@WearConnectActivity, force = true)
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                authorized = false
            } finally {
                starting = false
            }
        }
    }

    private fun chooseAssociation() {
        requestingAssociation = true
        associationFailed = false
        WearPresence.choose(this, onPicker = { sender ->
            if (!isFinishing && !isDestroyed) {
                runCatching { picker.launch(IntentSenderRequest.Builder(sender).build()) }
                    .onFailure { completeAssociation(false) }
            }
        }, onComplete = ::completeAssociation)
    }

    private fun completeAssociation(success: Boolean) {
        requestingAssociation = false
        presenceConfigured = success || WearPresence.configured(this)
        associationFailed = !presenceConfigured
    }

    @Composable
    private fun LocalConnection() {
        val w = LocalWords.current
        Text(when (authorized) {
            true -> w.t("Lesson has access to your band.", "Lesson получил доступ к браслету.", "Lesson are acces la brățară.")
            false -> w.t(
                "Allow Nearby devices and check that the band is connected in Mi Fitness and has the matching Lesson Wear app.",
                "Разрешите доступ к устройствам поблизости. Проверьте подключение в Mi Fitness и версию Lesson Wear на браслете.",
                "Permite accesul la dispozitivele din apropiere. Verifică legătura în Mi Fitness și versiunea Lesson Wear de pe brățară.",
            )
            null -> w.t("Requesting band access…", "Запрашиваем доступ к браслету…", "Se solicită accesul la brățară…")
        }, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (authorized == false) {
            LessonButton(modifier = Modifier.fillMaxWidth(), onClick = {
                askedForPermissions = false
                authorized = null
                beginAuthorization()
            }) {
                Text(w.t("Try again", "Попробовать снова", "Încearcă din nou"))
            }
        }
        if (authorized == true) {
            Text(w.t("Background access", "Фоновый доступ", "Acces în fundal"), style = MaterialTheme.typography.titleMedium)
            if (WearPresence.supported(this)) {
                Text(w.t(
                    "Select your band in Android to receive requests while the band is nearby, with no waiting notification. Reopen Lesson after a force stop.",
                    "Выберите браслет в Android, чтобы получать запросы поблизости без уведомления об ожидании. После принудительной остановки откройте Lesson снова.",
                    "Selectează brățara în Android pentru a primi cereri când este aproape, fără notificare de așteptare. Redeschide Lesson după o oprire forțată.",
                ))
                LessonOutlinedButton(enabled = !requestingAssociation, modifier = Modifier.fillMaxWidth(), onClick = {
                    if (presenceConfigured) {
                        WearPresence.disable(this)
                        presenceConfigured = false
                        associationFailed = false
                    } else chooseAssociation()
                }) {
                    Text(if (presenceConfigured) w.t("Turn off background access", "Выключить фоновый доступ", "Oprește accesul în fundal")
                        else w.t("Set up background access", "Настроить фоновый доступ", "Configurează accesul în fundal"))
                }
                if (associationFailed) Text(w.t("Android could not set up background access. You can try again.",
                    "Android не настроил фоновый доступ. Можно повторить попытку.",
                    "Android nu a putut configura accesul în fundal. Poți încerca din nou."))
            } else {
                Text(w.t("On this device, keep Lesson open to receive requests from the band.",
                    "На этом телефоне держите Lesson открытым для приёма запросов с браслета.",
                    "Pe acest telefon, ține Lesson deschis pentru a primi cereri de pe brățară."))
            }
        }
        LessonOutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = ::finish) {
            Text(w.t("Back to Lesson", "Вернуться в Lesson", "Înapoi la Lesson"))
        }
    }
}
