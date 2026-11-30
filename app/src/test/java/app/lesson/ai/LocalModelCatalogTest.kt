package app.lesson.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalModelCatalogTest {
    @Test fun recommendsMediaPipeModelOnlyWhenDeviceThresholdsPass() {
        val qwen = LocalModelCatalog.qwen05b
        assertEquals(listOf(qwen), LocalModelCatalog.recommended(qwen.minimumRamBytes, qwen.minimumFreeBytes, true))
        assertTrue(LocalModelCatalog.recommended(qwen.minimumRamBytes - 1, qwen.minimumFreeBytes, true).isEmpty())
        assertTrue(LocalModelCatalog.recommended(qwen.minimumRamBytes, qwen.minimumFreeBytes - 1, true).isEmpty())
        assertTrue(LocalModelCatalog.recommended(qwen.minimumRamBytes * 2, qwen.minimumFreeBytes * 2, false).isEmpty())
    }

    @Test fun catalogHasPinnedDigestAndCompatibleTaskAsset() {
        val model = LocalModelCatalog.qwen05b
        assertEquals(64, model.sha256.length)
        assertTrue(model.url.endsWith(".task"))
        assertEquals("Apache-2.0", model.license)
    }
}
