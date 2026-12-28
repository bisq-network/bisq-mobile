package network.bisq.mobile.domain.parser

import network.bisq.mobile.data.utils.setDefaultLocale
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PercentageParserTest {
    private val tolerance = 1e-9

    @Test
    fun `parse returns 0 for empty string`() {
        assertEquals(0.0, PercentageParser.parse(""), tolerance)
    }

    @Test
    fun `parse returns 0 for whitespace only`() {
        assertEquals(0.0, PercentageParser.parse("   "), tolerance)
    }

    @Test
    fun `parse handles simple percentage`() {
        assertEquals(0.5, PercentageParser.parse("50"), tolerance)
    }

    @Test
    fun `parse handles percentage with percent sign`() {
        assertEquals(0.25, PercentageParser.parse("25%"), tolerance)
    }

    @Test
    fun `parse handles percentage with spaces and percent sign`() {
        assertEquals(0.1, PercentageParser.parse("  10 %  "), tolerance)
    }

    @Test
    fun `parse handles decimal percentage`() {
        assertEquals(0.125, PercentageParser.parse("12.5"), tolerance)
    }

    @Test
    fun `parse handles comma as decimal separator`() {
        assertEquals(0.125, PercentageParser.parse("12,5"), tolerance)
    }

    @Test
    fun `parse handles negative percentage`() {
        assertEquals(-0.05, PercentageParser.parse("-5"), tolerance)
    }

    @Test
    fun `parse handles zero`() {
        assertEquals(0.0, PercentageParser.parse("0"), tolerance)
    }

    @Test
    fun `parse handles 100 percent`() {
        assertEquals(1.0, PercentageParser.parse("100"), tolerance)
    }

    @Test
    fun `parse returns 0 for invalid input`() {
        assertEquals(0.0, PercentageParser.parse("abc"), tolerance)
    }

    @Test
    fun `parse returns 0 for special characters`() {
        assertEquals(0.0, PercentageParser.parse("!@#"), tolerance)
    }

    @Test
    fun `parseOrNull reads what parse reads`() {
        assertEquals(0.055, PercentageParser.parseOrNull("5,5")!!, tolerance)
        assertEquals(0.055, PercentageParser.parseOrNull("5.5")!!, tolerance)
        assertEquals(0.05, PercentageParser.parseOrNull("5%")!!, tolerance)
        assertEquals(-0.1, PercentageParser.parseOrNull(" -10 % ")!!, tolerance)
        assertEquals(0.0, PercentageParser.parseOrNull("0")!!, tolerance)
    }

    @Test
    fun `parseOrNull returns null for input that is not a number`() {
        assertNull(PercentageParser.parseOrNull(""))
        assertNull(PercentageParser.parseOrNull("   "))
        assertNull(PercentageParser.parseOrNull("abc"))
        assertNull(PercentageParser.parseOrNull("-"))
        assertNull(PercentageParser.parseOrNull("5..5"))
    }

    @Test
    fun `parseOrNull reads the app formatted percentage with grouping`() {
        assertEquals(104.0, PercentageParser.parseOrNull("10,400.00")!!, tolerance)
        assertEquals(104.0, PercentageParser.parseOrNull("10.400,00")!!, tolerance)
        assertEquals(104.0, PercentageParser.parseOrNull("10\u202F400,00")!!, tolerance)
    }

    @Test
    fun `parseOrNull reads a single separator as the decimal point in any language`() {
        val wrong = mutableListOf<String>()
        for (language in listOf("en", "es", "de", "fr")) {
            setDefaultLocale(language)
            for ((input, expected) in listOf("0,005" to 0.00005, "0.005" to 0.00005, "1,234" to 0.01234, "1.234" to 0.01234, "12,5" to 0.125)) {
                val parsed = PercentageParser.parseOrNull(input)
                if (parsed == null || abs(parsed - expected) > tolerance) wrong += "[$language] '$input' parsed as $parsed, expected $expected"
            }
        }
        setDefaultLocale("en")
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }
}
