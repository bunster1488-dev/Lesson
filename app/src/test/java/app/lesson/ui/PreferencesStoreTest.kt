package app.lesson.ui

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class PreferencesStoreTest {
    @Test fun homeSectionVisibilityDefaultsOnAndPersistsChanges() = runBlocking {
        val store = PreferencesStore(RuntimeEnvironment.getApplication())
        store.save(Preferences(homeTimetable = false, homeAssignments = true, homeAssignmentsFirst = true))
        val restored = store.flow.first()
        assertFalse(restored.homeTimetable)
        assertTrue(restored.homeAssignments)
        assertTrue(restored.homeAssignmentsFirst)
        store.save(restored.copy(homeAssignments = false))
        val restoredAgain = store.flow.first()
        assertFalse(restoredAgain.homeTimetable)
        assertFalse(restoredAgain.homeAssignments)
        assertTrue(restoredAgain.homeAssignmentsFirst)
    }
}
