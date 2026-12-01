package network.bisq.mobile.data.service.trades

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The waiting itself is [awaitOpenTrade]'s, covered by `AwaitOpenTradeTest`; these cover the selection on top. */
@OptIn(ExperimentalCoroutinesApi::class)
class SelectOpenTradeWhenSyncedTest {
    private val tradeId = "tid"

    private fun facadeSyncing(
        openTradeItems: MutableStateFlow<List<TradeItemPresentationModel>>,
        openTradesSynced: MutableStateFlow<Boolean> = MutableStateFlow(false),
    ): TradesServiceFacade {
        val facade = mockk<TradesServiceFacade>(relaxed = true)
        every { facade.openTradeItems } returns openTradeItems
        every { facade.openTradesSynced } returns openTradesSynced
        every { facade.openTradesSyncFailed } returns MutableStateFlow(false)
        return facade
    }

    private fun tradeItem(id: String = tradeId): TradeItemPresentationModel {
        val trade = mockk<TradeItemPresentationModel>()
        every { trade.tradeId } returns id
        return trade
    }

    @Test
    fun `a trade already in the list is selected once`() =
        runTest {
            val item = tradeItem()
            val facade = facadeSyncing(MutableStateFlow(listOf(item)))

            assertEquals(item, facade.selectOpenTradeWhenSynced(tradeId))
            verify(exactly = 1) { facade.selectOpenTrade(tradeId) }
        }

    /**
     * Two screens can wait on different trades at once (a deep link and a chat notification). Selecting
     * on every emission would have them overwrite each other's shared selection with null on every miss.
     */
    @Test
    fun `waiting does not touch the shared selection`() =
        runTest {
            val openTradeItems = MutableStateFlow<List<TradeItemPresentationModel>>(emptyList())
            val facade = facadeSyncing(openTradeItems)

            val result = async { facade.selectOpenTradeWhenSynced(tradeId) }
            runCurrent()
            openTradeItems.value = listOf(tradeItem(id = "other"))
            runCurrent()

            assertTrue(result.isActive, "Still waiting for the trade")
            verify(exactly = 0) { facade.selectOpenTrade(any()) }
            result.cancel()
        }

    @Test
    fun `a trade missing from a synced list is never selected`() =
        runTest {
            val facade = facadeSyncing(MutableStateFlow(emptyList()), MutableStateFlow(true))

            assertNull(facade.selectOpenTradeWhenSynced(tradeId))
            verify(exactly = 0) { facade.selectOpenTrade(any()) }
        }
}
