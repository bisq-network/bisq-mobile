package network.bisq.mobile.data.service.trades

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * [observeOpenTrade] is how a trade screen follows the trade of its route: it emits that one trade as
 * the open trades change, and never reads or writes the shared selection.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ObserveOpenTradeTest {
    private val tradeId = "tid"

    private fun facadeWith(openTradeItems: MutableStateFlow<List<TradeItemPresentationModel>>): TradesServiceFacade {
        val facade = mockk<TradesServiceFacade>(relaxed = true)
        every { facade.openTradeItems } returns openTradeItems
        return facade
    }

    private fun tradeItem(id: String = tradeId): TradeItemPresentationModel {
        val trade = mockk<TradeItemPresentationModel>()
        every { trade.tradeId } returns id
        return trade
    }

    private fun TestScope.collect(facade: TradesServiceFacade): List<TradeItemPresentationModel?> {
        val emissions = mutableListOf<TradeItemPresentationModel?>()
        backgroundScope.launch { facade.observeOpenTrade(tradeId).collect { emissions.add(it) } }
        runCurrent()
        return emissions
    }

    @Test
    fun `emits the trade of the id when it is open`() =
        runTest {
            val item = tradeItem()
            val facade = facadeWith(MutableStateFlow(listOf(tradeItem("other"), item)))

            assertEquals(listOf<TradeItemPresentationModel?>(item), collect(facade))
        }

    @Test
    fun `emits null while the trade is not open`() =
        runTest {
            val facade = facadeWith(MutableStateFlow(listOf(tradeItem("other"))))

            assertEquals(listOf<TradeItemPresentationModel?>(null), collect(facade))
        }

    @Test
    fun `emits the trade once it arrives`() =
        runTest {
            val openTradeItems = MutableStateFlow<List<TradeItemPresentationModel>>(emptyList())
            val emissions = collect(facadeWith(openTradeItems))

            val item = tradeItem()
            openTradeItems.value = listOf(item)
            runCurrent()

            assertEquals(listOf(null, item), emissions)
        }

    @Test
    fun `emits null once the trade leaves the open trades`() =
        runTest {
            val item = tradeItem()
            val openTradeItems = MutableStateFlow(listOf(item))
            val emissions = collect(facadeWith(openTradeItems))

            openTradeItems.value = emptyList()
            runCurrent()

            assertEquals(listOf(item, null), emissions)
        }

    @Test
    fun `changes to other trades do not emit again`() =
        runTest {
            val item = tradeItem()
            val openTradeItems = MutableStateFlow(listOf(item))
            val emissions = collect(facadeWith(openTradeItems))

            openTradeItems.value = listOf(item, tradeItem("other"))
            runCurrent()
            openTradeItems.value = listOf(tradeItem("another"), item)
            runCurrent()

            assertEquals(listOf<TradeItemPresentationModel?>(item), emissions)
        }

    @Test
    fun `never selects the trade`() =
        runTest {
            val facade = facadeWith(MutableStateFlow(listOf(tradeItem())))

            collect(facade)

            verify(exactly = 0) { facade.selectOpenTrade(any()) }
            verify(exactly = 0) { facade.selectedTrade }
        }
}
