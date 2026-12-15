package app.lesson.ui

import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
class WearScheduleStatusTest {
    private class Owner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }

    @Test fun oneConnectionSnapshotWhenOffAndImmediateRefreshOnResumeAndEnable() {
        val main = shadowOf(Looper.getMainLooper())
        val owner = Owner()
        val enabled = MutableStateFlow(false)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var reads = 0
        var oldReads = 0
        try {
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
            val observer = scope.launch {
                observeWearScheduleStatus(owner.lifecycle, enabled) { reads++ }
            }
            // The previous unconditional loop, on the same virtual clock and with zero I/O latency.
            scope.launch {
                while (isActive) {
                    oldReads++
                    delay(2_000L)
                }
            }
            main.idle()
            assertEquals(1, reads)
            main.idleFor(60, TimeUnit.SECONDS)
            assertEquals(31, oldReads)
            assertEquals(1, reads)

            enabled.value = true
            main.idle()
            assertEquals(2, reads)
            main.idleFor(6, TimeUnit.SECONDS)
            assertEquals(5, reads)
            owner.lifecycle.currentState = Lifecycle.State.CREATED
            val beforeStop = oldReads
            main.idleFor(60, TimeUnit.SECONDS)
            assertEquals(30, oldReads - beforeStop)
            assertEquals(5, reads)

            owner.lifecycle.currentState = Lifecycle.State.RESUMED
            main.idle()
            assertEquals(6, reads)
            enabled.value = false
            main.idleFor(60, TimeUnit.SECONDS)
            assertEquals(6, reads)
            owner.lifecycle.currentState = Lifecycle.State.STARTED
            main.idleFor(10, TimeUnit.SECONDS)
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
            main.idle()
            assertEquals(7, reads)
            owner.lifecycle.currentState = Lifecycle.State.DESTROYED
            main.idle()
            assertTrue(observer.isCompleted)
        } finally {
            scope.cancel()
        }
    }

    @Test fun stoppingWhileReadingCancelsStalePublication() {
        val main = shadowOf(Looper.getMainLooper())
        val owner = Owner()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var starts = 0
        var published = 0
        try {
            owner.lifecycle.currentState = Lifecycle.State.CREATED
            scope.launch {
                observeWearScheduleStatus(owner.lifecycle, MutableStateFlow(true)) {
                    starts++
                    delay(1_000L)
                    published++
                }
            }
            main.idleFor(10, TimeUnit.SECONDS)
            assertEquals(0, starts)
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
            main.idle()
            assertEquals(1, starts)
            owner.lifecycle.currentState = Lifecycle.State.CREATED
            main.idleFor(20, TimeUnit.SECONDS)
            assertEquals(0, published)
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
            main.idleFor(1, TimeUnit.SECONDS)
            assertEquals(2, starts)
            assertEquals(1, published)
        } finally {
            owner.lifecycle.currentState = Lifecycle.State.DESTROYED
            scope.cancel()
        }
    }

    @Test fun switchWinsOverAStaleWorkerReportWithoutClaimingDelivery() {
        assertEquals("disabled", wearScheduleDisplayState(false, "confirmed"))
        assertEquals("disabled", wearScheduleDisplayState(false, null))
        assertEquals("enabled", wearScheduleDisplayState(true, "disabled"))
        assertEquals("waiting-ack", wearScheduleDisplayState(true, "waiting-ack"))
        assertNull(wearScheduleDisplayState(true, null))
    }
}
