package app.lesson.library

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfTextEncodingTest {
    @Test fun repairsRussianHeadingsAmongCorrectPdfText() {
        val text = "§ 3. «Ôîðìóëû ñîêðàùåííîãî óìíîæåíèÿ»\n" +
            "Ãëàâà 2. Àëãåáðàè÷åñêèå âûðàæåíèÿ — Ответ: (a + b)² = a² + 2ab + b².\n" +
            "Óðàâíåíèÿ ñ îäíèì íåèçâåñòíûì è ÷èñëà."

        assertEquals(
            "§ 3. «Формулы сокращенного умножения»\n" +
                "Глава 2. Алгебраические выражения — Ответ: (a + b)² = a² + 2ab + b².\n" +
                "Уравнения с одним неизвестным и числа.",
            LocalDocumentText.repairPdfText(text),
        )
    }

    @Test fun preservesAccentsAndMathSymbolsInMixedText() {
        val text = "În România, Ștefan învață: café, câmp, naïve, piñata, ß, æ, à. " +
            "x÷y, 2 × 3 ÷ 4, „exercițiu”, ∅, § 3 — Числа"

        assertEquals(text, LocalDocumentText.repairPdfText(text))
        assertEquals("Формулы\t$text", LocalDocumentText.repairPdfText("Ôîðìóëû\t$text"))
    }

    @Test fun repairsSupportedYoCharactersAndIsIdempotent() {
        val repaired = LocalDocumentText.repairPdfText("¨ëêà, çåë¸íûé. § ÷ ×")

        assertEquals("Ёлка, зелёный. § ÷ ×", repaired)
        assertEquals(repaired, LocalDocumentText.repairPdfText(repaired))
    }
}
