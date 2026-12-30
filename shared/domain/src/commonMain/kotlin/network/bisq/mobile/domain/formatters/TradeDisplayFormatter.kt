package network.bisq.mobile.domain.formatters

import network.bisq.mobile.data.replicated.common.monetary.fiatToDecimal
import network.bisq.mobile.domain.utils.DateUtils

/**
 * Display formatting shared by open and closed trades, so both show the same instant and amounts
 * the same way. Formats on the viewer's device: their timezone and locale, never the node's.
 */
object TradeDisplayFormatter {
    /** @param timeZoneId IANA zone id, or null for the device zone */
    fun formatDateTime(
        epochMillis: Long,
        timeZoneId: String? = null,
    ): String = DateUtils.toMediumDateTime(epochMillis, timeZoneId)

    /** BTC amount from satoshis, 8 decimals, e.g. "0.00013283". */
    fun formatBaseAmount(sats: Long): String = NumberFormatter.btcFormat(sats)

    /** Fiat amount from its 4-decimal wire value, 2 decimals, e.g. "552.00". */
    fun formatQuoteAmount(minorUnits: Long): String = NumberFormatter.format(minorUnits.fiatToDecimal())
}
