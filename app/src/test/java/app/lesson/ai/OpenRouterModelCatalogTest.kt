package app.lesson.ai

import org.junit.Assert.assertEquals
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
    @Test fun pricingMetadataControlsFreeFirstOrderWithoutGuessingUnknownPrices() {
        assertEquals(true, ApiChatModelCatalog.freeTier("zero", listOf("0.00", "0")))
        assertEquals(true, ApiChatModelCatalog.freeTier("model:free", emptyList()))
        assertEquals(false, ApiChatModelCatalog.freeTier("paid", listOf("0", "0.001")))
        assertEquals(null, ApiChatModelCatalog.freeTier("unlisted", emptyList()))
        assertEquals(null, ApiChatModelCatalog.freeTier("variable", listOf("-1")))
        val models = listOf(
            ApiChatModel("unknown", "A", null, null),
            ApiChatModel("paid", "B", false, false),
            ApiChatModel("free", "C", true, true),
        )
        assertEquals(listOf("free", "paid", "unknown"), ApiChatModelCatalog.order(models).map { it.id })
    }
}
