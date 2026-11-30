package app.lesson.diary

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CloudVisionOcrTest {
    @Test fun apiKeyIsEncryptedOnDeviceAndCanBeRemoved() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val key = "lesson-test-key-not-real-1234567890"
        CloudVisionOcr.clearKey(context)
        assertFalse(CloudVisionOcr.hasKey(context))

        CloudVisionOcr.saveKey(context, key)
        assertTrue(CloudVisionOcr.hasKey(context))
        val ciphertext = context.getSharedPreferences("cloud_vision_ocr", 0).getString("key", null)
        assertNotNull(ciphertext)
        assertFalse(ciphertext!!.contains(key))

        CloudVisionOcr.clearKey(context)
        assertFalse(CloudVisionOcr.hasKey(context))
    }
}
