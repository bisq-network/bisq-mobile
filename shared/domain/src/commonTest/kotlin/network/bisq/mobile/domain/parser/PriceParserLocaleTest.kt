package network.bisq.mobile.domain.parser

import network.bisq.mobile.data.utils.decimalFormatter
import network.bisq.mobile.data.utils.setDefaultLocale
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A price must parse to the same value whatever the device language: a parser that reads the
 * input with the device's separators turns "105000.00" into 10,500,000 in comma-decimal
 * languages, or rejects it.
 */
class PriceParserLocaleTest {
    private val appLanguages = listOf("en", "af-ZA", "cs", "de", "es", "fr", "hi", "id", "it", "pcm", "pt-BR", "ru", "tr", "vi")

    @AfterTest
    fun tearDown() {
        setDefaultLocale("en")
    }

    @Test
    fun `parse reads the app formatted price back in every app language`() {
        val wrong = mutableListOf<String>()
        for (language in appLanguages) {
            setDefaultLocale(language)
            for (price in listOf(105_000.0, 4_155_487.77, 99_177.87)) {
                val formatted = decimalFormatter.format(price, 2)
                val parsed = PriceParser.parseOrNull(formatted)
                if (parsed != price) wrong += "[$language] '$formatted' parsed as $parsed, expected $price"
            }
        }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }

    @Test
    fun `parse reads typed prices the same in every app language`() {
        val cases =
            listOf(
                "105000" to 105_000.0,
                "105000.00" to 105_000.0,
                "105000,00" to 105_000.0,
                "105000.50" to 105_000.5,
                "105000,50" to 105_000.5,
                "105000.5" to 105_000.5,
                "105000,5" to 105_000.5,
                "105,000.00" to 105_000.0,
                "105.000,00" to 105_000.0,
                "105 000,00" to 105_000.0,
                "105\u00A0000,00" to 105_000.0,
                "105\u202F000,00" to 105_000.0,
                "105000.000" to 105_000.0,
                "105000,000" to 105_000.0,
                "1050000.000" to 1_050_000.0,
                "4.155.487,77" to 4_155_487.77,
                "4,155,487.77" to 4_155_487.77,
                "1,05,000.00" to 105_000.0,
            )
        val wrong = mutableListOf<String>()
        for (language in appLanguages) {
            setDefaultLocale(language)
            for ((input, expected) in cases) {
                val parsed = PriceParser.parseOrNull(input)
                if (parsed != expected) wrong += "[$language] '$input' parsed as $parsed, expected $expected"
            }
        }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }

    @Test
    fun `parse reads an ambiguous separator the way the device language writes it`() {
        val cases =
            listOf(
                Triple("en", "105.000", 105.0),
                Triple("en", "105,000", 105_000.0),
                Triple("en", "1.234", 1.234),
                Triple("en", "1,234", 1_234.0),
                Triple("es", "105.000", 105_000.0),
                Triple("es", "105,000", 105.0),
                Triple("de", "1.234", 1_234.0),
                Triple("de", "1,234", 1.234),
                Triple("pt-BR", "105.000", 105_000.0),
                Triple("fr", "105,000", 105.0),
                Triple("fr", "105.000", 105_000.0),
            )
        val wrong = mutableListOf<String>()
        for ((language, input, expected) in cases) {
            setDefaultLocale(language)
            val parsed = PriceParser.parseOrNull(input)
            if (parsed != expected) wrong += "[$language] '$input' parsed as $parsed, expected $expected"
        }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }

    @Test
    fun `parse rejects malformed digit grouping in every app language`() {
        val malformed = listOf("105.0.00", "1,2.5", "10.00.0", "1.05.000,00", "1.2345,00", "12,34,5.00", "1,0000.00", "1,2.3,4", "105.000.0")
        val wellFormed =
            listOf(
                "105.000.000" to 105_000_000.0,
                "105,000,000" to 105_000_000.0,
                "1,05,000.00" to 105_000.0,
                "10,50,000" to 1_050_000.0,
                "1.234.567,89" to 1_234_567.89,
            )
        val wrong = mutableListOf<String>()
        for (language in appLanguages) {
            setDefaultLocale(language)
            for (input in malformed) {
                val parsed = PriceParser.parseOrNull(input)
                if (parsed != null) wrong += "[$language] '$input' parsed as $parsed, expected rejection"
            }
            for ((input, expected) in wellFormed) {
                val parsed = PriceParser.parseOrNull(input)
                if (parsed != expected) wrong += "[$language] '$input' parsed as $parsed, expected $expected"
            }
        }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }
}
