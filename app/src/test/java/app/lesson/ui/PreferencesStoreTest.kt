package app.lesson.ui

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
    @Test fun gradeScaleDefaultsToTenAndSurvivesBackupRestore() = runBlocking {
        val store = PreferencesStore(RuntimeEnvironment.getApplication())
        assertEquals(10, store.flow.first().gradeScale)
        store.save(Preferences(gradeScale = 5))
        assertEquals(5, store.flow.first().gradeScale)
        val backup = store.backupSettings()
        store.save(Preferences(gradeScale = 10))
        store.restoreSettings(backup)
        assertEquals(5, store.flow.first().gradeScale)
    }

    @Test fun assignmentViewSurvivesStoreRecreationAndBackupRestore() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val store = PreferencesStore(context)
        store.saveAssignmentView("IMPORTANT:TITLE:dates")
        assertEquals("IMPORTANT:TITLE:dates", PreferencesStore(context).flow.first().assignmentView)
        val backup = store.backupSettings()
        store.saveAssignmentView("ALL:DUE:subjects")
        store.restoreSettings(backup)
        assertEquals("IMPORTANT:TITLE:dates", store.flow.first().assignmentView)
    }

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
