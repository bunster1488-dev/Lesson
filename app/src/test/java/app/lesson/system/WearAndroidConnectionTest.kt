package app.lesson.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WearAndroidConnectionTest {
    @Test
    fun existingSignedCompanionRemainsSelectedUntilDirectSetupSucceeds() {
        assertTrue(WearBridgeProvider.selectLegacy(savedTransport = null, legacyAvailable = true))
        assertFalse(WearBridgeProvider.selectLegacy(WearBridgeProvider.MAIN, legacyAvailable = true))
        assertTrue(WearBridgeProvider.selectLegacy(WearBridgeProvider.COMPANION, legacyAvailable = true))
    }

    @Test
    fun unavailableLegacyCompanionFallsBackToLesson() {
        assertFalse(WearBridgeProvider.selectLegacy(savedTransport = null, legacyAvailable = false))
        assertFalse(WearBridgeProvider.selectLegacy(WearBridgeProvider.COMPANION, legacyAvailable = false))
    }

    @Test
    fun losingOnePresenceSignalLeavesTheOtherActive() {
        val ble = PresenceSignal.BLE.next(0, available = true)
        val both = PresenceSignal.BLUETOOTH.next(ble, available = true)
        val bluetooth = PresenceSignal.BLE.next(both, available = false)
        assertEquals(PresenceSignal.BLUETOOTH.next(0, available = true), bluetooth)
        assertEquals(0, PresenceSignal.BLUETOOTH.next(bluetooth, available = false))
    }
}
