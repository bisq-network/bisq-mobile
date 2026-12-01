package network.bisq.mobile.presentation.trade.trade_detail.states.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqText
import network.bisq.mobile.presentation.common.ui.components.atoms.CircularLoadingImage
import network.bisq.mobile.presentation.common.ui.components.atoms.layout.BisqGap
import org.jetbrains.compose.resources.DrawableResource

/** Layout of a step in which this user waits for the peer: a busy image beside the headline, the details below. */
@Composable
fun TradeWaitingStep(
    image: DrawableResource,
    headline: String,
    info: String,
) {
    Column(horizontalAlignment = Alignment.Start) {
        BisqGap.V1()
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CircularLoadingImage(
                image = image,
                isLoading = true,
            )
            BisqText.H5Light(headline)
        }
        Column {
            BisqGap.V2()
            BisqText.BaseLightGrey(info)
        }
    }
}
