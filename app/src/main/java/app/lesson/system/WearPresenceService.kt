package app.lesson.system

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanResult
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.BluetoothLeDeviceFilter
import android.companion.CompanionDeviceManager
import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent
import android.companion.ObservingDevicePresenceRequest
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Parcelable
import androidx.annotation.RequiresApi
import java.util.regex.Pattern

/** Uses Android's companion association only for process lifetime. Mi Fitness still owns XMS. */
@Suppress("DEPRECATION")
internal object WearPresence {
    private const val ASSOCIATION = "presence-association"
    private const val ADDRESS = "presence-address"
    private val bandName = Pattern.compile("(?ius).*(?:band|手环)\\s*9\\s*pro.*")

    private fun preferences(context: Context) = context.getSharedPreferences("lesson-wear-export", Context.MODE_PRIVATE)

    fun supported(context: Context): Boolean = Build.VERSION.SDK_INT >= 31 &&
        context.packageName == WearBridgeProvider.MAIN &&
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP)

    fun configured(context: Context): Boolean {
        if (!supported(context) || WearBridgeProvider.usesLegacy(context)) return false
        val manager = context.getSystemService(CompanionDeviceManager::class.java) ?: return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= 33) manager.myAssociations.any { matches(context, it.id) }
            else manager.associations.any { matches(context, it) }
        }.getOrDefault(false)
    }

    fun choose(
        context: Context,
        onPicker: (IntentSender) -> Unit,
        onComplete: (Boolean) -> Unit,
    ) {
        if (!supported(context) || WearBridgeProvider.usesLegacy(context)) return onComplete(false)
        val manager = context.getSystemService(CompanionDeviceManager::class.java) ?: return onComplete(false)
        val callback = object : CompanionDeviceManager.Callback() {
            override fun onDeviceFound(chooserLauncher: IntentSender) = onPicker(chooserLauncher)
            override fun onAssociationPending(intentSender: IntentSender) = onPicker(intentSender)
            override fun onAssociationCreated(associationInfo: AssociationInfo) {
                if (Build.VERSION.SDK_INT >= 33) onComplete(observe(context, associationInfo.id, associationInfo.deviceMacAddress?.toString()))
            }
            override fun onFailure(error: CharSequence?) = onComplete(false)
        }
        runCatching { manager.associate(associationRequest(context), callback, Handler(Looper.getMainLooper())) }
            .onFailure { onComplete(false) }
    }

    private fun associationRequest(context: Context): AssociationRequest {
        val bondedBand = try {
            context.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices
                ?.singleOrNull { bandName.matcher(it.name.orEmpty()).matches() }
        } catch (_: SecurityException) {
            // The system chooser can still find an advertising band without app Bluetooth access.
            null
        }
        val request = AssociationRequest.Builder()
        if (bondedBand != null) {
            // The system can offer a bonded device by address even when it is not advertising over BLE.
            request.setSingleDevice(true)
                .addDeviceFilter(BluetoothDeviceFilter.Builder().setAddress(bondedBand.address).build())
        } else {
            request.addDeviceFilter(BluetoothLeDeviceFilter.Builder().setNamePattern(bandName).build())
        }
        return request.build()
    }

    fun accept(context: Context, data: Intent?): Boolean {
        if (data == null || !supported(context)) return false
        if (Build.VERSION.SDK_INT >= 33) {
            val info = data.getParcelableExtra(CompanionDeviceManager.EXTRA_ASSOCIATION, AssociationInfo::class.java)
                ?: return false
            return observe(context, info.id, info.deviceMacAddress?.toString())
        }
        val device = when (val result = data.getParcelableExtra<Parcelable>(CompanionDeviceManager.EXTRA_DEVICE)) {
            is BluetoothDevice -> result
            is ScanResult -> result.device
            else -> null
        }
        return observe(context, 0, device?.address)
    }

    private fun observe(context: Context, id: Int, address: String?): Boolean {
        if (!supported(context) || WearBridgeProvider.usesLegacy(context)) return false
        if (address == null || (Build.VERSION.SDK_INT >= 33 && id <= 0)) return false
        val manager = context.getSystemService(CompanionDeviceManager::class.java) ?: return false
        if (configured(context)) return if (Build.VERSION.SDK_INT >= 33) matches(context, id) else matches(context, address)
        val prefs = preferences(context)
        if (!prefs.edit().putInt(ASSOCIATION, id).putString(ADDRESS, address).commit()) return false
        val registered = runCatching {
            if (Build.VERSION.SDK_INT >= 36) manager.startObservingDevicePresence(request(id))
            else manager.startObservingDevicePresence(address)
        }.isSuccess
        if (!registered) disable(context)
        return registered
    }

    fun disable(context: Context) {
        if (Build.VERSION.SDK_INT < 31 || !supported(context)) return
        val prefs = preferences(context)
        val id = prefs.getInt(ASSOCIATION, 0)
        val address = prefs.getString(ADDRESS, null)
        prefs.edit().remove(ASSOCIATION).remove(ADDRESS).commit()
        WearChatRelay.setPresent(context, false)
        val manager = context.getSystemService(CompanionDeviceManager::class.java) ?: return
        if (address != null) runCatching {
            if (Build.VERSION.SDK_INT >= 36 && id > 0) manager.stopObservingDevicePresence(request(id))
            else manager.stopObservingDevicePresence(address)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 33 && id > 0) manager.disassociate(id)
            else if (address != null) manager.disassociate(address)
        }
    }

    fun matches(context: Context, id: Int): Boolean =
        id > 0 && preferences(context).getInt(ASSOCIATION, 0) == id

    fun matches(context: Context, address: String): Boolean =
        address.equals(preferences(context).getString(ADDRESS, null), ignoreCase = true)

    @RequiresApi(36)
    private fun request(id: Int): ObservingDevicePresenceRequest =
        ObservingDevicePresenceRequest.Builder().setAssociationId(id).build()
}

@RequiresApi(31)
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
class WearPresenceService : CompanionDeviceService() {
    private var signals = 0
    private var present = false

    override fun onCreate() {
        super.onCreate()
        // Android can rebind an already connected association after an app update.
        // Start the relay from the binding even if there is no new appearance event.
        if (WearPresence.configured(this)) {
            present = true
            WearChatRelay.setPresent(this, true)
        }
    }

    override fun onDeviceAppeared(address: String) {
        if (WearPresence.matches(this, address)) update(PresenceSignal.AGGREGATE, true)
    }

    override fun onDeviceDisappeared(address: String) {
        if (WearPresence.matches(this, address)) update(PresenceSignal.AGGREGATE, false)
    }

    @RequiresApi(33)
    override fun onDeviceAppeared(associationInfo: AssociationInfo) {
        if (WearPresence.matches(this, associationInfo.id)) update(PresenceSignal.AGGREGATE, true)
    }

    @RequiresApi(33)
    override fun onDeviceDisappeared(associationInfo: AssociationInfo) {
        if (WearPresence.matches(this, associationInfo.id)) update(PresenceSignal.AGGREGATE, false)
    }

    @RequiresApi(36)
    override fun onDevicePresenceEvent(event: DevicePresenceEvent) {
        if (!WearPresence.matches(this, event.associationId)) return
        when (event.event) {
            DevicePresenceEvent.EVENT_BLE_APPEARED -> update(PresenceSignal.BLE, true)
            DevicePresenceEvent.EVENT_BLE_DISAPPEARED -> update(PresenceSignal.BLE, false)
            DevicePresenceEvent.EVENT_BT_CONNECTED -> update(PresenceSignal.BLUETOOTH, true)
            DevicePresenceEvent.EVENT_BT_DISCONNECTED -> update(PresenceSignal.BLUETOOTH, false)
        }
    }

    private fun update(signal: PresenceSignal, available: Boolean) {
        val previous = signals
        signals = signal.next(signals, available)
        val detected = signals != 0
        if (present != detected) {
            present = detected
            WearChatRelay.setPresent(this, detected)
        }
        if (previous == 0 && detected && WearBridgeProvider.mainSharingEnabled(this) == true) {
            WearScheduleWorker.refresh(this, force = true)
        }
    }

    override fun onDestroy() {
        WearChatRelay.setPresent(this, false)
        super.onDestroy()
    }
}

internal enum class PresenceSignal(private val bit: Int) {
    AGGREGATE(1), BLE(2), BLUETOOTH(4);

    fun next(signals: Int, available: Boolean): Int =
        if (available) signals or bit else signals and bit.inv()
}
