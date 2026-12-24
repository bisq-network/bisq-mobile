package network.bisq.mobile.domain.parser

/**
 * Parses a percentage typed or shown in any app language into a fraction ("5,5" -> 0.055).
 *
 * A single separator is always the decimal point: a percentage in the allowed range never needs
 * thousands grouping, and reading "0,005" as grouping would commit 5% instead of 0.005%. Input
 * with both separators is the app's own formatted percentage ("10.400,00") and is read like a price.
 */
object PercentageParser {
    private val plainDecimal = Regex("^-?(?:[0-9]+(?:[.,][0-9]*)?|[.,][0-9]+)$")

    /** The fraction, or 0.0 when the input is blank or not a number. */
    fun parse(value: String): Double = parseOrNull(value) ?: 0.0

    /** The fraction, or null when the input is blank or not a number. */
    fun parseOrNull(value: String): Double? {
        val cleaned = value.replace("%", "").filterNot { it.isWhitespace() }
        if (cleaned.none { it.isDigit() }) return null
        val separators = cleaned.count { it == '.' || it == ',' }
        val number =
            if (separators <= 1) {
                cleaned.takeIf { plainDecimal.matches(it) }?.replace(',', '.')?.toDoubleOrNull()
            } else {
                PriceParser.parseOrNull(cleaned)
            }
        return number?.div(100)
    }
}
