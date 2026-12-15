package app.lesson.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class PdfCyrillicFastPathTest {
    @Test fun cleanMultilingualTextAndIsolatedShortRunsStayUnchanged() {
        val text = "În țară, învățăm: școală, câmp, naïve, café. Русский текст, English. " +
            "§ 3: 2 × 3 ÷ 4; déjà vu, æ, ß, ÀÉ, ì¸\nä, ăîșț, x² + y², 🧮"
        assertSame(text, repairPdfCyrillic(text))
        assertEquals(text, repairPdfCyrillic(repairPdfCyrillic(text)))
    }

    @Test fun shortestValidWordsStillTriggerRepairIncludingYoAndMultiplicationSign() {
        // Each page has only one possible three-letter trigger. Neighbouring short words depend on it.
        val pages = mapOf(
            "×àé ñ сахаром." to "Чай с сахаром.",
            "Пример: è ì¸ä!" to "Пример: и мёд!",
            "Рыба: ¨ðø." to "Рыба: Ёрш.",
        )
        pages.forEach { (page, expected) ->
            val repaired = repairPdfCyrillic(page)
            assertEquals(expected, repaired)
            assertEquals(repaired, repairPdfCyrillic(repaired))
        }
    }
}
