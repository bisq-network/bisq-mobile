package network.bisq.mobile.presentation.common.ui.components.atoms

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import network.bisq.mobile.data.utils.getDecimalSeparator
import network.bisq.mobile.domain.formatters.TradeDisplayFormatter
import network.bisq.mobile.presentation.common.ui.components.atoms.layout.BisqGap
import network.bisq.mobile.presentation.common.ui.theme.BisqTheme
import network.bisq.mobile.presentation.common.ui.theme.BisqUIConstants
import network.bisq.mobile.presentation.common.ui.utils.ExcludeFromCoverage

enum class BtcSatsStyle {
    Default, // Regular text
    TextField, // Full width, text field style
}

@Composable
fun BtcSatsText(
    formattedBtcAmountValue: String, // Expect this to be in btc format (Eg: 0.001112222)
    modifier: Modifier = Modifier,
    label: String? = null,
    textStyle: TextStyle = BisqTheme.typography.baseLight,
    style: BtcSatsStyle = BtcSatsStyle.Default,
    noCode: Boolean = false,
) {
    if (formattedBtcAmountValue.isEmpty()) {
        return
    }

    val formattedValue = formatSatsToDisplay(formattedBtcAmountValue, noCode)

    if (style == BtcSatsStyle.Default) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // BtcLogo()

            BisqText.StyledText(
                text = formattedValue,
                style = textStyle,
            )
        }
    } else if (style == BtcSatsStyle.TextField) {
        val grey2Color = BisqTheme.colors.mid_grey20

        if (label?.isNotEmpty() == true) {
            BisqText.BaseLight(
                text = label,
                color = grey2Color,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 2.dp),
            )
            BisqGap.VQuarter()
        }
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(shape = RoundedCornerShape(6.dp))
                    .background(BisqTheme.colors.secondaryDisabled)
                    .drawBehind {
                        drawLine(
                            color = grey2Color,
                            start = Offset(0f, size.height),
                            end = Offset(size.width, size.height),
                            strokeWidth = 4.dp.toPx(),
                        )
                    }.padding(BisqUIConstants.ScreenPadding),
        ) {
            // BtcLogo()
            BisqText.StyledText(
                text = formattedValue,
                style = textStyle,
            )
        }
    }
}

/**
 * A BTC amount split for display: the integer part and leading fractional zeros are dimmed when the
 * amount is below 1 BTC, and the fraction is grouped in threes ("0.0001 3283" reads as sats).
 */
internal data class BtcSatsParts(
    val integerPart: String,
    /** Empty when the amount has no fractional part, so nothing dangles after the integer. */
    val decimalSeparator: String,
    val leadingZeros: String,
    val significantDigits: String,
    val isPositive: Boolean,
)

/**
 * @param formattedBtcAmount a BTC amount formatted on this device, e.g. "0.00013283"
 * @param decimalSeparator the device's decimal separator
 */
internal fun btcSatsParts(
    formattedBtcAmount: String,
    decimalSeparator: Char,
): BtcSatsParts {
    val separatorIndex = formattedBtcAmount.indexOf(decimalSeparator)
    val integerPart = if (separatorIndex < 0) formattedBtcAmount else formattedBtcAmount.substring(0, separatorIndex)
    val fractionalPart = if (separatorIndex < 0) "" else formattedBtcAmount.substring(separatorIndex + 1)

    val groupedFractional =
        fractionalPart
            .reversed()
            .chunked(3)
            .joinToString(" ")
            .reversed()

    return BtcSatsParts(
        integerPart = integerPart,
        decimalSeparator = if (separatorIndex < 0) "" else decimalSeparator.toString(),
        leadingZeros = groupedFractional.takeWhile { it == '0' || it == ' ' },
        significantDigits = groupedFractional.dropWhile { it == '0' || it == ' ' },
        // The integer part may hold a grouping separator ("1,234") or be empty (".5"), so scan
        // digits instead of parsing: locale-agnostic and crash-safe.
        isPositive = integerPart.any { it in '1'..'9' },
    )
}

@Composable
private fun formatSatsToDisplay(
    formattedBtcAmountValue: String,
    noCode: Boolean,
): AnnotatedString {
    val parts = btcSatsParts(formattedBtcAmountValue, getDecimalSeparator())
    val prefixColor = if (parts.isPositive) BisqTheme.colors.white else BisqTheme.colors.mid_grey20
    return buildAnnotatedString {
        withStyle(style = SpanStyle(color = prefixColor)) {
            append(parts.integerPart)
            append(parts.decimalSeparator)
            append(parts.leadingZeros)
        }
        withStyle(style = SpanStyle(color = BisqTheme.colors.white)) {
            append(parts.significantDigits)
            if (!noCode) {
                append(" BTC")
            }
        }
    }
}

@ExcludeFromCoverage
@Preview
@Composable
private fun BtcSatsText_BelowOneBtcPreview() {
    BisqTheme.Preview {
        BtcSatsText(TradeDisplayFormatter.formatBaseAmount(13_283L))
    }
}

@ExcludeFromCoverage
@Preview
@Composable
private fun BtcSatsText_AboveOneBtcPreview() {
    BisqTheme.Preview {
        BtcSatsText(TradeDisplayFormatter.formatBaseAmount(123_450_000_000L))
    }
}

/** No fractional part: nothing may dangle after the integer. */
@ExcludeFromCoverage
@Preview
@Composable
private fun BtcSatsText_WholeAmountPreview() {
    BisqTheme.Preview {
        BtcSatsText("1")
    }
}

@ExcludeFromCoverage
@Preview
@Composable
private fun BtcSatsText_TextFieldPreview() {
    BisqTheme.Preview {
        BtcSatsText(
            TradeDisplayFormatter.formatBaseAmount(13_283L),
            label = "Amount to send",
            style = BtcSatsStyle.TextField,
        )
    }
}
