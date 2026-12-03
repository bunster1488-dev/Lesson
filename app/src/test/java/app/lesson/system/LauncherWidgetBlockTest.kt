package app.lesson.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class LauncherWidgetBlockTest {
    @Test fun blocksCanMoveAndKeepVisibilityIndependent() {
        val style = LauncherWidgetStyle().show(LauncherWidgetBlock.DETAILS, false).move(3, -1)
        assertEquals(
            listOf(LauncherWidgetBlock.TIMER, LauncherWidgetBlock.UPCOMING, LauncherWidgetBlock.COUNT),
            style.order.filter(style::includes),
        )
        assertFalse(style.includes(LauncherWidgetBlock.DETAILS))
        assertEquals(style, style.move(0, -1))
    }
}
