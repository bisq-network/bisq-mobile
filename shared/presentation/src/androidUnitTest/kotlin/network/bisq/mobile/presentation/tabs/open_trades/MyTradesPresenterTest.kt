package network.bisq.mobile.presentation.tabs.open_trades

import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import network.bisq.mobile.presentation.common.ui.base.GlobalUiManager
import network.bisq.mobile.presentation.common.ui.error.GenericErrorHandler
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.presentation.tabs.my_trades.MyTradesPresenter
import network.bisq.mobile.presentation.tabs.my_trades.MyTradesUiAction
import network.bisq.mobile.test.presentation.coroutines.PresentationKoinTestBase
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class MyTradesPresenterTest : PresentationKoinTestBase() {
    override val testDispatcher: TestDispatcher = UnconfinedTestDispatcher()

    private val mainPresenter: MainPresenter = mockk(relaxed = true)

    private lateinit var presenter: MyTradesPresenter

    override fun beforeStartKoin() {
        super.beforeStartKoin()
        globalUiManager = GlobalUiManager(testDispatcher)
    }

    override fun onKoinReady() {
        GenericErrorHandler.clearGenericError()
        presenter = MyTradesPresenter(mainPresenter)
        presenter.onViewAttached()
    }

    override fun onTearDown() {
        try {
            presenter.onViewUnattaching()
            GenericErrorHandler.clearGenericError()
        } finally {
            super.onTearDown()
        }
    }

    @Test
    fun `initial state selectedTab is 0`() {
        assertEquals(0, presenter.uiState.value.selectedTab)
    }

    @Test
    fun `setInitialTab with valid index updates selectedTab`() {
        presenter.setInitialTab(1)
        assertEquals(1, presenter.uiState.value.selectedTab)
    }

    @Test
    fun `setInitialTab with index above LAST_TAB clamps to LAST_TAB`() {
        presenter.setInitialTab(99)
        assertEquals(1, presenter.uiState.value.selectedTab)
    }

    @Test
    fun `setInitialTab with negative index clamps to 0`() {
        presenter.setInitialTab(-1)
        assertEquals(0, presenter.uiState.value.selectedTab)
    }

    @Test
    fun `OnSelectTab action with valid index updates selectedTab`() {
        presenter.onAction(MyTradesUiAction.OnSelectTab(1))
        assertEquals(1, presenter.uiState.value.selectedTab)
    }

    @Test
    fun `OnSelectTab action above LAST_TAB clamps to LAST_TAB`() {
        presenter.onAction(MyTradesUiAction.OnSelectTab(99))
        assertEquals(1, presenter.uiState.value.selectedTab)
    }

    @Test
    fun `OnSelectTab action with negative index clamps to 0`() {
        presenter.onAction(MyTradesUiAction.OnSelectTab(1))
        presenter.onAction(MyTradesUiAction.OnSelectTab(-1))
        assertEquals(0, presenter.uiState.value.selectedTab)
    }
}
