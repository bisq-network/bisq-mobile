package network.bisq.mobile.domain.parser

import network.bisq.mobile.data.utils.getDecimalSeparator

/**
 * Parses a price typed or shown in any app language. The separators are read from the input
 * itself and the result is converted locale-independently, so a dot-decimal string is never read
 * with the device's grouping rules (which returned 100x in comma-decimal languages). The device's
 * decimal separator is used only to settle the one ambiguous shape, see [normalizeNumberFormat].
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
     * Converts the input to a plain dot-decimal string, or throws when the digit grouping is
     * malformed, so a typo such as "105.0.00" is rejected instead of read as 105000.
     *
     * With both separators present the rightmost one is the decimal separator and the other one
     * groups the integer part. With only one kind, it is grouping if it repeats. A single one is
     * the decimal separator unless it reads as a thousands group: exactly three digits after it
     * and at most three before. Only that shape is ambiguous, and the device's decimal separator
     * decides it. Grouping must be in groups of three, or the Indian 2-2-3 shape with commas.
     *
     * Examples:
     * "6,345,343.04" -> "6345343.04"
     * "6.345.343,04" -> "6345343.04"
     * "1,05,000.00" -> "105000.00"
     * "105000,5" -> "105000.5"
     * "105000.000" -> "105000.000"
     * "105.000" -> "105000" in a comma-decimal language, "105.000" in a dot-decimal one
     */
    private fun normalizeNumberFormat(cleaned: String): String {
        val lastSeparatorIndex = maxOf(cleaned.lastIndexOf(','), cleaned.lastIndexOf('.'))
        if (lastSeparatorIndex == -1) return cleaned

        val separator = cleaned[lastSeparatorIndex]
        val integerPart = cleaned.substring(0, lastSeparatorIndex)
        val fractionPart = cleaned.substring(lastSeparatorIndex + 1)
        val hasBothSeparators = cleaned.contains(',') && cleaned.contains('.')

        if (hasBothSeparators) {
            val grouping = if (separator == ',') '.' else ','
            if (integerPart.contains(separator) || !isWellGrouped(integerPart, grouping)) throw malformed(cleaned)
            return "${integerPart.digitsOnly()}.$fractionPart"
        }
        if (cleaned.count { it == separator } > 1) {
            if (!isWellGrouped(cleaned, separator)) throw malformed(cleaned)
            return cleaned.digitsOnly()
        }

        val digitsBefore = integerPart.count { it.isDigit() }
        val isGrouping = fractionPart.length == 3 && digitsBefore in 1..3 && separator != getDecimalSeparator()
        return if (isGrouping) integerPart + fractionPart else "$integerPart.$fractionPart"
    }

    private fun isWellGrouped(
        number: String,
        grouping: Char,
    ): Boolean {
        if (!number.contains(grouping)) return true
        val g = Regex.escape(grouping.toString())
        val thousands = Regex("^-?[0-9]{1,3}($g[0-9]{3})+$")
        val indian = Regex("^-?[0-9]{1,2}(,[0-9]{2})*,[0-9]{3}$")
        return thousands.matches(number) || (grouping == ',' && indian.matches(number))
    }

    private fun String.digitsOnly(): String = filter { it.isDigit() || it == '-' }

    private fun malformed(input: String) = NumberFormatException("Malformed digit grouping in '$input'")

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
