package network.bisq.mobile.domain.parser

import network.bisq.mobile.data.utils.getDecimalSeparator

/**
 * Parses a price typed or shown in any app language. The decimal separator is inferred from the
 * input itself, never from the device locale: once normalized to a dot decimal, the device's
 * number parser would read the dot as grouping in comma-decimal languages and return 100x.
 */
object PriceParser {
    private val allowedNumber = Regex("^-?[0-9.,]+$")

    fun parse(value: String): Double {
        val cleaned = value.replace("%", "").filterNot { it.isWhitespace() }
        if (cleaned.isEmpty()) {
            return 0.0
        }
        if (!allowedNumber.matches(cleaned)) {
            throw NumberFormatException("Cannot parse '$value' as a number")
        }
        return normalizeNumberFormat(cleaned).toDoubleOrNull()
            ?: throw NumberFormatException("Cannot parse '$value' as a number")
    }

    /**
     * Converts the input to a plain dot-decimal string.
     *
     * With both separators present the rightmost one is the decimal separator. With only one kind,
     * it is grouping if it repeats. A single one is the decimal separator unless it reads as a
     * thousands group: exactly three digits after it and at most three before. Only that shape is
     * ambiguous, and the device's decimal separator decides it.
     *
     * Examples:
     * "6,345,343.04" -> "6345343.04"
     * "6.345.343,04" -> "6345343.04"
     * "105000,5" -> "105000.5"
     * "105000.000" -> "105000.000"
     * "105.000" -> "105000" in a comma-decimal language, "105.000" in a dot-decimal one
     */
    private fun normalizeNumberFormat(cleaned: String): String {
        val lastSeparatorIndex = maxOf(cleaned.lastIndexOf(','), cleaned.lastIndexOf('.'))
        if (lastSeparatorIndex == -1) return cleaned

        val separator = cleaned[lastSeparatorIndex]
        val hasBothSeparators = cleaned.contains(',') && cleaned.contains('.')
        val digitsAfter = cleaned.length - lastSeparatorIndex - 1
        val digitsBefore = cleaned.substring(0, lastSeparatorIndex).count { it.isDigit() }
        val isGrouping =
            when {
                hasBothSeparators -> false
                cleaned.count { it == separator } > 1 -> true
                digitsAfter != 3 || digitsBefore > 3 -> false
                else -> separator != getDecimalSeparator()
            }

        val integerPart = cleaned.substring(0, lastSeparatorIndex).replace(",", "").replace(".", "")
        val fractionPart = cleaned.substring(lastSeparatorIndex + 1)
        return if (isGrouping) integerPart + fractionPart else "$integerPart.$fractionPart"
    }

    /**
     * Safe version of parse that returns null instead of throwing exceptions.
     */
    fun parseOrNull(value: String): Double? =
        try {
            parse(value)
        } catch (e: Exception) {
            null
        }
}
