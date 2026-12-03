package app.lesson.system

import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.TextView
import app.lesson.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class LauncherWidgetViewsTest {
    @Test fun remoteViewsUseTheSavedBlockOrderAndReplaceOldChildrenOnUpdate() {
        val context = RuntimeEnvironment.getApplication()
        val style = LauncherWidgetStyle().copy(timer = false, details = false, subjectLimit = 2, largeText = true)
            .move(3, -1)
        style.save(context, 42)
        val saved = LauncherWidgetStyle.load(context, 42)
        assertEquals(style, saved)
        val first = RemoteViews(context.packageName, R.layout.widget_lesson).apply {
            renderLauncherBlocks(context, saved, false, "Room 10", "Lessons left: 2", "Next: History", false) { }
        }
        val root = first.apply(context, LinearLayout(context))
        val blocks = root.findViewById<LinearLayout>(R.id.widget_custom_blocks)
        fun texts() = (0 until blocks.childCount).map { (blocks.getChildAt(it) as TextView).text.toString() }
        assertEquals(listOf("Next: History", "Lessons left: 2"), texts())
        RemoteViews(context.packageName, R.layout.widget_lesson).apply {
            renderLauncherBlocks(context, saved.copy(upcoming = false), true, "", "Lessons left: 1", "", false) { }
        }.reapply(context, root)
        assertEquals(listOf("Lessons left: 1"), texts())
    }
}
