package app.lesson.ai

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ThreadContextElement
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class SmartTodayStoreDispatchTest {
    // Observe the actual dispatcher switch rather than guessing from thread names.
    private class OnDefault(private val observe: () -> Unit) :
        AbstractCoroutineContextElement(Key), ThreadContextElement<Unit> {
        companion object Key : CoroutineContext.Key<OnDefault>
        override fun updateThreadContext(context: CoroutineContext) {
            if (context[ContinuationInterceptor] === Dispatchers.Default) observe()
        }
        override fun restoreThreadContext(context: CoroutineContext, oldState: Unit) = Unit
    }

    @Test fun onlyStoredSnapshotsMoveOffMainAndCancellationDoesNotReplaceTheSnapshot() = runBlocking {
        val store = SmartTodayStore(RuntimeEnvironment.getApplication())
        val caller = Thread.currentThread()
        val seen = AtomicReference<Thread>()
        val probe = OnDefault { seen.set(Thread.currentThread()) }
        assertEquals(SmartTodayState(), async(probe) { store.load() }.await())
        assertNull(seen.get())

        val snapshot = SmartTodayState(options = SmartOptions(25), hidden = true, useStudyMemory = false)
        store.save(snapshot, null)
        assertEquals(snapshot, async(probe) { store.load() }.await())
        assertNotNull(seen.get())
        assertNotSame(caller, seen.get())

        val entered = CompletableDeferred<Unit>()
        val resume = CountDownLatch(1)
        var delivered = false
        val pending = launch(OnDefault {
            entered.complete(Unit)
            resume.await(5, TimeUnit.SECONDS)
        }) {
            store.load()
            delivered = true
        }
        try {
            withTimeout(5_000) { entered.await() }
            pending.cancel()
        } finally {
            resume.countDown()
        }
        pending.join()
        assertTrue(pending.isCancelled && !delivered)
        assertEquals(snapshot, store.load())
    }
}
