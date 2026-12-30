package network.bisq.mobile.presentation.common.ui.components.atoms

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BtcSatsPartsTest {
    @Test
    fun `a dot amount splits into integer, leading zeros and significant digits grouped in sats`() {
        val parts = btcSatsParts("0.00013283", '.')

        assertEquals("0", parts.integerPart)
        assertEquals(".", parts.decimalSeparator)
        assertEquals("00 0", parts.leadingZeros)
        assertEquals("13 283", parts.significantDigits)
        assertFalse(parts.isPositive)
    }

    @Test
    fun `a comma amount splits on the comma`() {
        val parts = btcSatsParts("0,00013283", ',')

        assertEquals("0", parts.integerPart)
        assertEquals(",", parts.decimalSeparator)
        assertEquals("00 0", parts.leadingZeros)
        assertEquals("13 283", parts.significantDigits)
    }

    @Test
    fun `a grouped integer part is kept and counts as positive`() {
        val parts = btcSatsParts("1.234,50000000", ',')

        assertEquals("1.234", parts.integerPart)
        assertEquals("50 000 000", parts.significantDigits)
        assertTrue(parts.isPositive)
    }

    @Test
    fun `no separator after an amount without a fractional part`() {
        val parts = btcSatsParts("1", ',')

        assertEquals("1", parts.integerPart)
        assertEquals("", parts.decimalSeparator)
        assertEquals("", parts.leadingZeros)
        assertEquals("", parts.significantDigits)
    }

    @Test
    fun `an amount in another locale's format does not gain a stray separator`() {
        // A dot amount on a comma device: shown as is, not as "0.00013283,"
        val parts = btcSatsParts("0.00013283", ',')

        assertEquals("0.00013283", parts.integerPart + parts.decimalSeparator + parts.leadingZeros + parts.significantDigits)
    }
}
