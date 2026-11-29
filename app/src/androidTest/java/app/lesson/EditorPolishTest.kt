package app.lesson

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelProvider
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.data.LessonDatabase
import app.lesson.data.SubjectEntity
import app.lesson.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class EditorPolishTest {
    @get:Rule val compose=createComposeRule()

    /** Simulate a commit whose success was lost during recreation; a retry must update one row. */
    @Test fun stableRequestIdentityPreventsDuplicateInsertAfterSavedStateRetry() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val db=Room.inMemoryDatabaseBuilder(context,LessonDatabase::class.java).build()
        val request=EditRequest("subject")
        val encoded=ByteArrayOutputStream().also{out->ObjectOutputStream(out).use{it.writeObject(request)}}.toByteArray()
        val restored=ObjectInputStream(ByteArrayInputStream(encoded)).use{it.readObject() as EditRequest}
        assertEquals(request.recordId,restored.recordId)
        assertTrue(restored.recordId in 1..9_007_199_254_740_991L)
        val writes=AtomicInteger()
        val restoration=StateRestorationTester(compose)
        try {
            restoration.setContent {
                CompositionLocalProvider(LocalWords provides Words("en")) {
                    LessonTheme(Preferences()) {
                        EditSheet(restored,emptyList(),0,{}, {value->
                            db.dao().upsertSubject(value as SubjectEntity)
                            writes.incrementAndGet()
                        },{})
                    }
                }
            }
            compose.onNodeWithText("Subject name").performTextInput("Fizică — Физика")
            compose.onNodeWithText("Save").performClick()
            compose.waitUntil(10000){writes.get()==1}
            restoration.emulateSavedInstanceStateRestore()
            compose.onNodeWithText("Save").performClick()
            compose.waitUntil(10000){writes.get()==2}
            runBlocking{assertEquals(1,db.dao().allSubjects().size);assertEquals(request.recordId,db.dao().allSubjects().single().id)}
        } finally {db.close()}
    }

    /** Real filesystem autosave/read, independent VM instances model loss of the memory cache. */
    @Test fun longUnicodeNoteRestoresFromAtomicFileWithoutPuttingBodyInBundle() {
        val application=InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val token=UUID.randomUUID().toString()
        compose.setContent {}
        val stores=listOf(ViewModelStore(),ViewModelStore())
        val factory=ViewModelProvider.AndroidViewModelFactory.getInstance(application)
        val first=ViewModelProvider(stores[0],factory)[NoteDraftViewModel::class.java]
        val second=ViewModelProvider(stores[1],factory)[NoteDraftViewModel::class.java]
        val body="Învățare — Учёба — 日本語\n".repeat(6500)
        assertTrue(body.length>100000&&body.length<=200000)
        try {
            lateinit var state:kotlinx.coroutines.flow.StateFlow<NoteDraftState>
            InstrumentationRegistry.getInstrumentation().runOnMainSync{state=first.open(token,"")}
            compose.waitUntil(10000){!state.value.loading}
            InstrumentationRegistry.getInstrumentation().runOnMainSync{first.update(token,body)}
            compose.waitUntil(10000){state.value.persistedRevision==state.value.revision&&!state.value.problem}
            lateinit var restored:kotlinx.coroutines.flow.StateFlow<NoteDraftState>
            InstrumentationRegistry.getInstrumentation().runOnMainSync{restored=second.open(token,"")}
            compose.waitUntil(10000){!restored.value.loading}
            assertFalse(restored.value.problem)
            assertEquals(body,restored.value.text)
            InstrumentationRegistry.getInstrumentation().runOnMainSync{second.discard(token)}
        }finally{
            InstrumentationRegistry.getInstrumentation().runOnMainSync{stores.forEach{it.clear()}}
            java.io.File(application.noBackupFilesDir,"editor-drafts/$token.txt").delete()
        }
    }

    @Test fun invalidGradeExplainsWhySaveIsDisabled() {
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {EditSheet(EditRequest("grade"),listOf(SubjectEntity(1,"Mathematics")),0,{}, {}, {})}
            }
        }
        compose.onNodeWithText("Grade value").performTextInput("11")
        compose.onNodeWithText("Use a number from zero to the maximum").assertExists()
        compose.onNodeWithText("Save").performScrollTo().assertIsNotEnabled()
    }
}
