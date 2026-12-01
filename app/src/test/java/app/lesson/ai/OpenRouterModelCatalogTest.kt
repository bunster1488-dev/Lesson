package app.lesson.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenRouterModelCatalogTest {
    @Test fun officialImageModalityIsRecognizedCaseInsensitively() {
        assertTrue(OpenRouterModelCatalog.acceptsImageInput(listOf("text", "image")))
        assertTrue(OpenRouterModelCatalog.acceptsImageInput(listOf("IMAGE")))
        assertFalse(OpenRouterModelCatalog.acceptsImageInput(listOf("text", "audio")))
        assertFalse(OpenRouterModelCatalog.acceptsImageInput(emptyList()))
    }
}
