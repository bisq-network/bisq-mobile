package network.bisq.mobile.presentation.trade.trade_detail.states.common

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.withTimeout
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.components.organisms.SnackbarType
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.test.presentation.coroutines.PresentationKoinTestBase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The one rule every trade step follows for its trade: the open trade of the id it was built for, never
 * another trade. Its actions run on that same id, behind one guard rule.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TradeStepPresenterTest : PresentationKoinTestBase() {
    private val mainPresenter: MainPresenter = mockk(relaxed = true)
    private val tradesServiceFacade: TradesServiceFacade = mockk(relaxed = true)
    private val openTradeItems = MutableStateFlow<List<TradeItemPresentationModel>>(emptyList())

    private class TestStepPresenter(
        mainPresenter: MainPresenter,
        tradesServiceFacade: TradesServiceFacade,
        tradeId: String,
    ) : TradeStepPresenter(mainPresenter, tradesServiceFacade, tradeId) {
        val shownTrade: TradeItemPresentationModel? get() = trade.value
        val isActionEnabled = MutableStateFlow(true)

        fun act(action: suspend (String) -> Result<Unit>): Job? = runTradeAction(isActionEnabled, "act", action = action)

        fun act(
            onFailure: (Throwable) -> Unit,
            action: suspend (String) -> Result<Unit>,
        ): Job? = runTradeAction(isActionEnabled, "act", onFailure, action)

        fun onTradeAvailable(block: (TradeItemPresentationModel) -> Unit) = whenTradeAvailable(block)
    }

    private fun createPresenter(): TestStepPresenter {
        every { tradesServiceFacade.openTradeItems } returns openTradeItems
        return TestStepPresenter(mainPresenter, tradesServiceFacade, "trade-a")
    }

    @Test
    fun `starts with the open trade of its id before the view attaches`() =
        runTest {
            val tradeA = trade("trade-a")
            openTradeItems.value = listOf(trade("trade-b"), tradeA)

            val presenter = createPresenter()

            assertSame(tradeA, presenter.shownTrade)
        }

    @Test
    fun `takes its trade once it arrives after the view attaches`() =
        runTest {
            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()
            assertNull(presenter.shownTrade)

            val tradeA = trade("trade-a")
            openTradeItems.value = listOf(tradeA)
            advanceUntilIdle()

            assertSame(tradeA, presenter.shownTrade)
            presenter.onViewUnattaching()
        }

    @Test
    fun `follows a new model of its own trade`() =
        runTest {
            openTradeItems.value = listOf(trade("trade-a"))
            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            val updatedA = trade("trade-a")
            openTradeItems.value = listOf(updatedA)
            advanceUntilIdle()

            assertSame(updatedA, presenter.shownTrade)
            presenter.onViewUnattaching()
        }

    @Test
    fun `ignores other trades`() =
        runTest {
            val tradeA = trade("trade-a")
            openTradeItems.value = listOf(tradeA)
            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            val tradeB = trade("trade-b")
            openTradeItems.value = listOf(tradeA, tradeB)
            advanceUntilIdle()

            assertSame(tradeA, presenter.shownTrade)
            presenter.onViewUnattaching()
        }

    @Test
    fun `keeps its last trade after the trade leaves the open trades`() =
        runTest {
            val tradeA = trade("trade-a")
            openTradeItems.value = listOf(tradeA)
            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            openTradeItems.value = emptyList()
            advanceUntilIdle()

            assertSame(tradeA, presenter.shownTrade)
            presenter.onViewUnattaching()
        }

    @Test
    fun `runTradeAction acts on the step's own trade even after another trade opens`() =
        runTest {
            val tradeA = trade("trade-a")
            openTradeItems.value = listOf(tradeA)
            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()
            val tradeB = trade("trade-b")
            openTradeItems.value = listOf(tradeA, tradeB)
            advanceUntilIdle()

            val targets = mutableListOf<String>()
            presenter.act { id ->
                targets.add(id)
                Result.success(Unit)
            }
            advanceUntilIdle()

            assertEquals(listOf("trade-a"), targets)
            presenter.onViewUnattaching()
        }

    @Test
    fun `runTradeAction keeps the action disabled after it succeeds`() =
        runTest {
            val presenter = createPresenter()

            presenter.act { Result.success(Unit) }
            advanceUntilIdle()

            assertFalse(presenter.isActionEnabled.value)
        }

    @Test
    fun `runTradeAction enables the action again after it fails`() =
        runTest {
            val presenter = createPresenter()

            presenter.act { Result.failure(IllegalStateException("rejected")) }
            advanceUntilIdle()

            assertTrue(presenter.isActionEnabled.value)
        }

    @Test
    fun `runTradeAction treats a thrown exception as a failure and enables the action again`() =
        runTest {
            val presenter = createPresenter()

            presenter.act { throw IllegalStateException("boom") }
            advanceUntilIdle()

            assertTrue(presenter.isActionEnabled.value)
        }

    @Test
    fun `runTradeAction shows a failure to the user`() =
        runTest {
            val presenter = createPresenter()

            presenter.act { Result.failure(RuntimeException("network error")) }
            advanceUntilIdle()

            verify(exactly = 1) { globalUiManager.showSnackbar("mobile.error.generic".i18n(), SnackbarType.ERROR, any(), any()) }
        }

    @Test
    fun `runTradeAction shows a thrown exception to the user`() =
        runTest {
            val presenter = createPresenter()

            presenter.act { throw IllegalStateException("boom") }
            advanceUntilIdle()

            verify(exactly = 1) { globalUiManager.showSnackbar("mobile.error.generic".i18n(), SnackbarType.ERROR, any(), any()) }
        }

    /** A timeout throws a CancellationException, but the request failed: nothing cancelled the action itself. */
    @Test
    fun `runTradeAction shows a timed out request to the user and enables the action again`() =
        runTest {
            val presenter = createPresenter()

            presenter.act { withTimeout(1_000) { awaitCancellation() } }
            advanceUntilIdle()

            assertTrue(presenter.isActionEnabled.value)
            verify(exactly = 1) { globalUiManager.showSnackbar("mobile.error.requestTimedOut".i18n(), SnackbarType.ERROR, any(), any()) }
        }

    @Test
    fun `runTradeAction hands a failure to the step's own handler instead`() =
        runTest {
            val presenter = createPresenter()
            val failure = RuntimeException("rejected")
            val handled = mutableListOf<Throwable>()

            presenter.act(onFailure = { handled.add(it) }) { Result.failure(failure) }
            advanceUntilIdle()

            assertEquals(listOf<Throwable>(failure), handled)
            assertTrue(presenter.isActionEnabled.value)
            verify(exactly = 0) { globalUiManager.showSnackbar(any(), any(), any(), any()) }
        }

    @Test
    fun `runTradeAction shows nothing after a success or a cancellation`() =
        runTest {
            val presenter = createPresenter()
            presenter.act { Result.success(Unit) }
            advanceUntilIdle()
            presenter.isActionEnabled.value = true

            presenter.act { awaitCancellation() }?.cancel()
            advanceUntilIdle()

            verify(exactly = 0) { globalUiManager.showSnackbar(any(), any(), any(), any()) }
        }

    @Test
    fun `runTradeAction enables the action again when it is cancelled`() =
        runTest {
            val presenter = createPresenter()

            val job =
                presenter.act {
                    awaitCancellation()
                }
            advanceUntilIdle()
            assertFalse(presenter.isActionEnabled.value)

            job?.cancel()
            advanceUntilIdle()

            assertTrue(presenter.isActionEnabled.value)
        }

    @Test
    fun `runTradeAction ignores a second tap while the first is running`() =
        runTest {
            val presenter = createPresenter()
            var calls = 0

            presenter.act {
                calls++
                awaitCancellation()
            }
            val second =
                presenter.act {
                    calls++
                    Result.success(Unit)
                }
            advanceUntilIdle()

            assertNull(second)
            assertEquals(1, calls)
        }

    @Test
    fun `whenTradeAvailable runs at once when its trade is already known`() =
        runTest {
            val tradeA = trade("trade-a")
            openTradeItems.value = listOf(tradeA)
            val presenter = createPresenter()
            presenter.onViewAttached()
            val received = mutableListOf<TradeItemPresentationModel>()

            presenter.onTradeAvailable { received.add(it) }

            assertEquals(listOf(tradeA), received)
            presenter.onViewUnattaching()
        }

    @Test
    fun `whenTradeAvailable runs once when its trade arrives later`() =
        runTest {
            val presenter = createPresenter()
            presenter.onViewAttached()
            val received = mutableListOf<TradeItemPresentationModel>()
            presenter.onTradeAvailable { received.add(it) }
            advanceUntilIdle()
            assertEquals(emptyList(), received)

            val tradeA = trade("trade-a")
            openTradeItems.value = listOf(tradeA)
            advanceUntilIdle()
            openTradeItems.value = listOf(trade("trade-a"))
            advanceUntilIdle()

            assertEquals(listOf(tradeA), received)
            presenter.onViewUnattaching()
        }

    private fun trade(id: String): TradeItemPresentationModel = mockk(relaxed = true) { every { tradeId } returns id }
}
