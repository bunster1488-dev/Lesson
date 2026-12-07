package app.lesson.system

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.util.AtomicFile
import app.lesson.system.WearStudyStore.Result
import java.io.File
import java.nio.charset.CharacterCodingException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class WearStudyStoreTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private var transferRequests = 0
    private fun store() = WearStudyStore(context) { transferRequests++ }

    @Before fun reset() {
        AtomicFile(File(context.noBackupFilesDir, "lesson-wear-study-v1.json")).delete()
        WearBridgeProvider.setEnabled(context, false)
        context.getSharedPreferences("lesson-wear-schedule-relay", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun localEditsDoNotChangePublishedCopiesUntilTheUserSends() {
        val writer = store()
        assertEquals(Result.SAVED, writer.save("Test review", "Line one\nLinia doi"))
        assertEquals(0, store().snapshot().length())
        assertEquals(Result.SHARING_OFF, writer.sendToBand())
        assertEquals(0, transferRequests)

        WearBridgeProvider.setEnabled(context, true)
        assertEquals(Result.QUEUED, writer.sendToBand())
        val saved = store().shelf().items.single()
        assertEquals("Line one\nLinia doi", store().snapshot().getJSONObject(0).getString("text"))
        assertFalse(store().shelf().hasChanges)

        assertEquals(Result.SAVED, writer.save("Updated", "Private change", id = saved.id))
        assertEquals("Test review", store().snapshot().getJSONObject(0).getString("title"))
        assertTrue(store().shelf().hasChanges)

        assertEquals(Result.SAVED, writer.remove(saved.id))
        assertTrue(store().shelf().hasPublishedItems)
        assertEquals(1, store().snapshot().length())
        assertEquals(Result.QUEUED, writer.sendToBand())
        assertEquals(0, store().snapshot().length())
        assertEquals(2, transferRequests)
    }

    @Test fun shelfRejectsBlankOrOversizedInputWithoutDiscardingSavedNotes() {
        val store = store()
        assertEquals(Result.INVALID, store.save("Unfinished", " "))
        assertEquals(Result.INVALID, store.save("", "No title"))
        assertEquals(Result.INVALID, store.save("Broken photo", "", "PGl4Pg=="))
        repeat(WearStudyStore.MAX_ITEMS) { n -> assertEquals(Result.SAVED, store.save("Note $n", "0".repeat(500))) }
        assertEquals(Result.FULL, store.save("One more", "No room"))
        assertEquals(WearStudyStore.MAX_ITEMS, store.shelf().items.size)
        assertTrue(store.shelf().items.all { it.text.length == WearStudyStore.MAX_TEXT })
        assertEquals("a".repeat(39), WearStudyStore.limitText("a".repeat(39) + "😊", 40))
    }

    @Test fun deliveryRequiresMatchingSavedShelfAndExplicitClearHasAnOutgoingBody() {
        val writer = store()
        assertNull(writer.outgoingBody())
        assertEquals(WearStudyStore.Delivery.NONE, writer.shelf().delivery)
        assertEquals(Result.SAVED, writer.save("Test review", "Offline notes"))
        WearBridgeProvider.setEnabled(context, true)
        assertEquals(Result.QUEUED, writer.sendToBand())
        assertEquals(WearStudyStore.Delivery.QUEUED, store().shelf().delivery)
        val digest = WearScheduleWire.checksum(checkNotNull(writer.outgoingBody()))
        val relay = context.getSharedPreferences("lesson-wear-schedule-relay", Context.MODE_PRIVATE)
        relay.edit().putLong("study-confirmed-at", 123L).putString("study-confirmed-digest", "other").commit()
        assertNull(store().shelf().confirmedAt)
        relay.edit().putString("study-confirmed-digest", digest).commit()
        assertEquals(WearStudyStore.Delivery.DELIVERED, store().shelf().delivery)
        assertEquals(123L, store().shelf().confirmedAt)
        assertEquals(Result.SAVED, writer.remove(writer.shelf().items.single().id))
        assertEquals(Result.QUEUED, writer.sendToBand())
        assertEquals("[]", store().outgoingBody())
        assertEquals(WearStudyStore.Delivery.QUEUED, store().shelf().delivery)
    }

    @Test fun individualSendPublishesOnlyTheSelectedDraftAndReplacesItOnResend() {
        val writer = store()
        assertEquals(Result.SAVED, writer.save("Keep private", "Private text"))
        assertEquals(Result.SAVED, writer.save("Share", "More practice"))
        val id = writer.shelf().items.first().id
        WearBridgeProvider.setEnabled(context, true)
        assertEquals(Result.QUEUED, writer.sendItem(id))
        assertEquals("Share", writer.snapshot().getJSONObject(0).getString("title"))
        assertEquals(Result.SAVED, writer.save("Revised", "Updated examples", id = id))
        assertEquals(Result.QUEUED, writer.sendItem(id))
        assertEquals(1, writer.snapshot().length())
        assertEquals("Revised", writer.snapshot().getJSONObject(0).getString("title"))
        assertTrue(writer.shelf().hasChanges)
    }

    @Test fun textImportRequiresShortValidUtf8AndPreservesLineBreaks() {
        val file = File(context.cacheDir, "summary.md")
        val uri = Uri.fromFile(file)
        try {
            file.writeText("\uFEFF# Recap\r\nПривет bună 😊\r\n")
            assertEquals("# Recap\nПривет bună 😊", store().textFromUri(uri)?.text)
            file.writeText("x".repeat(WearStudyStore.MAX_TEXT + 1))
            assertNull(store().textFromUri(uri))
            file.writeBytes(byteArrayOf(0xc3.toByte(), 0x28))
            assertThrows(CharacterCodingException::class.java) { store().textFromUri(uri) }
            file.writeText("x\u0000y")
            assertNull(store().textFromUri(uri))
        } finally {
            file.delete()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun sceneTransferQueuesABoundedJpegAndKeepsOtherDraftsPrivate() {
        val store = store()
        assertEquals(Result.SAVED, store.save("Private", "Private note"))
        WearBridgeProvider.setEnabled(context, true)
        val source = Bitmap.createBitmap(600, 320, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            for (line in 0 until height step 16) {
                for (x in 24 until width - 24) setPixel(x, line, Color.BLACK)
            }
        }
        try {
            assertEquals(Result.QUEUED, store.sendBitmap("Scene", "Geometry", source))
            val published = store.snapshot().getJSONObject(0)
            assertEquals(1, store.snapshot().length())
            assertEquals("Scene", published.getString("title"))
            val encoded = published.getString("image")
            assertTrue(encoded.length <= 14_400)
            val decoded = WearStudyStore.photoPreview(encoded)
            assertNotNull(decoded)
            try {
                assertEquals(480, decoded!!.width)
                assertEquals(256, decoded.height)
            } finally {
                decoded?.recycle()
            }
            assertTrue(store.shelf().hasChanges)
            assertEquals(1, transferRequests)
        } finally {
            source.recycle()
        }
    }
}
