package app.lesson.system

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/** Sharing settings and Bluetooth access for Lesson's direct Xiaomi connection. */
internal object WearConnection {
    private fun settings(context: Context) =
        context.getSharedPreferences("lesson-wear-export", Context.MODE_PRIVATE)

    fun scheduledEnabled(context: Context) = settings(context).getBoolean("scheduled-items", false)

    fun setScheduledEnabled(context: Context, enabled: Boolean) {
        settings(context).edit().putBoolean("scheduled-items", enabled).apply()
        if (enabled) startChatRelay(context)
    }

    fun enabled(context: Context) = settings(context).getBoolean("schedule", false)

    fun setEnabled(context: Context, enabled: Boolean) {
        settings(context).edit().putBoolean("schedule", enabled).apply()
    }

    fun receiverNeeded(context: Context): Boolean =
        WearChatPhone.enabled(context) || enabled(context) || scheduledEnabled(context)

    fun startChatRelay(context: Context): Boolean {
        if (!receiverNeeded(context) || !hasBluetoothPermission(context)) return false
        WearChatRelay.start(context)
        return WearChatRelay.canListen()
    }

    fun hasBluetoothPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < 31 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED

    fun bluetoothAvailable(context: Context): Boolean =
        hasBluetoothPermission(context) && runCatching {
            context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true
        }.getOrDefault(false)
}
