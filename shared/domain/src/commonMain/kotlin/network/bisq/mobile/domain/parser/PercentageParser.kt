package network.bisq.mobile.domain.parser

/**
 * Parses a percentage typed or shown in any app language into a fraction ("5,5" -> 0.055). It reads
 * separators like [PriceParser], so the app's own formatted percentage ("10.400,00") reads back.
 */
object PercentageParser {
    /** The fraction, or 0.0 when the input is blank or not a number. */
    fun parse(value: String): Double = parseOrNull(value) ?: 0.0

    /** The fraction, or null when the input is blank or not a number. */
    fun parseOrNull(value: String): Double? =
        value
            .takeIf { it.replace("%", "").isNotBlank() }
            ?.let { PriceParser.parseOrNull(it) }
            ?.div(100)
}
