package app.lesson.update

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewTreeObserver
import app.lesson.lessupdate.LessUpdateStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/** Runs startup reconciliation after the first app frame, with a fallback for windows that never draw. */
internal object StartupMaintenance {
    private const val DRAW_FALLBACK_MILLIS = 1_000L
    private val mainHandler = Handler(Looper.getMainLooper())
    private val startupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val scheduled = AtomicBoolean(false)

    fun scheduleAfterDisplay(view: View, context: Context) {
        if (scheduled.get()) return
        val appContext = context.applicationContext
        val observer = view.viewTreeObserver
        var dispatched = false
        lateinit var listener: ViewTreeObserver.OnDrawListener
        lateinit var fallback: Runnable

        fun dispatch() {
            if (dispatched) return
            dispatched = true
            mainHandler.removeCallbacks(fallback)
            mainHandler.post {
                val currentObserver = if (observer.isAlive) observer else view.viewTreeObserver
                if (currentObserver.isAlive) currentObserver.removeOnDrawListener(listener)
                if (scheduled.compareAndSet(false, true)) run(appContext)
            }
        }

        listener = ViewTreeObserver.OnDrawListener { dispatch() }
        fallback = Runnable { dispatch() }
        if (observer.isAlive) observer.addOnDrawListener(listener)
        mainHandler.postDelayed(fallback, DRAW_FALLBACK_MILLIS)
    }

    private fun run(context: Context) {
        startupScope.launch {
            try {
                UpdateAutomation.reconcile(context)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Log.w("LessonStartup", "Could not reconcile update checks")
            }
            try {
                LessUpdateStore.get(context).refresh()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Log.w("LessUpdate", "Could not restore scheduled reminders")
            }
        }
    }
}
