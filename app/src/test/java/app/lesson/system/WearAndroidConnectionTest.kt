package app.lesson.system

import org.junit.Assert.assertEquals
import org.junit.Test

class WearAndroidConnectionTest {
    @Test
    fun losingOnePresenceSignalLeavesTheOtherActive() {
        val ble = PresenceSignal.BLE.next(0, available = true)
        val both = PresenceSignal.BLUETOOTH.next(ble, available = true)
        val bluetooth = PresenceSignal.BLE.next(both, available = false)
        assertEquals(PresenceSignal.BLUETOOTH.next(0, available = true), bluetooth)
        assertEquals(0, PresenceSignal.BLUETOOTH.next(bluetooth, available = false))
    }
}
