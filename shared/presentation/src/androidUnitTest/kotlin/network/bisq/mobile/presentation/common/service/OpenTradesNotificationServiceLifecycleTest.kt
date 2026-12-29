package network.bisq.mobile.presentation.common.service

import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.replicated.trade.bisq_easy.BisqEasyTradeModel
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.BisqEasyTradeStateEnum
import network.bisq.mobile.data.service.ForegroundDetector
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.data.service.user_profile.UserProfileServiceFacade
import network.bisq.mobile.presentation.common.notification.ForegroundServiceController
import network.bisq.mobile.presentation.common.notification.NotificationController
import network.bisq.mobile.test.presentation.coroutines.PresentationKoinTestBase
import kotlin.test.Test

/**
 * Direct unit tests for the foreground-service-vs-local-delivery state machine on
 * [OpenTradesNotificationService] — the seam where bisq-mobile#1450's regression lived.
 *
 * Why this lives separately from [OpenTradesNotificationServiceStateTest]: that suite
 * focuses on the trade-state notify(…) decisions; this one focuses on the lifecycle
 * decoupling between [OpenTradesNotificationService.setKeepProcessAlive] (controls the
 * Android FG service) and [OpenTradesNotificationService.setLocalDeliverySuppressed]
 * (controls whether observers post notifications). The previous regression was caused
 * by these two concerns being tangled in a single method — without a direct test for
 * the decoupled contract, only an indirect test via `ClientApplicationLifecycleService`
 * caught the bug. This suite pins the decoupled contract so a future re-tangle fails
 * a unit test rather than a manual test on device.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OpenTradesNotificationServiceLifecycleTest : PresentationKoinTestBase() {
    private val notificationController: NotificationController = mockk(relaxed = true)
    private val foregroundServiceController: ForegroundServiceController = mockk(relaxed = true)
    private val tradesServiceFacade: TradesServiceFacade = mockk(relaxed = true)
    private val userProfileServiceFacade: UserProfileServiceFacade = mockk(relaxed = true)
    private val appForegroundController: ForegroundDetector = mockk(relaxed = true)

    private lateinit var service: OpenTradesNotificationService

    override fun onSetup() {
        every { tradesServiceFacade.openTradeItems } returns MutableStateFlow(emptyList())
        every { userProfileServiceFacade.ignoredProfileIds } returns MutableStateFlow(emptySet())
        // Foreground=true at setup means the lifecycle observer won't try to register
        // background flow observers — keeps the tests focused on the FG service /
        // suppression seam rather than the BG observer-registration path.
        every { appForegroundController.isForeground } returns MutableStateFlow(true)

        service =
            OpenTradesNotificationService(
                notificationController = notificationController,
                foregroundServiceController = foregroundServiceController,
                tradesServiceFacade = tradesServiceFacade,
                tradeChatMessagesServiceFacade = mockk(relaxed = true),
                userProfileServiceFacade = userProfileServiceFacade,
                appForegroundController = appForegroundController,
            )
    }

    @Test
    fun `setKeepProcessAlive true starts the foreground service when not running`() =
        runTest {
            service.setKeepProcessAlive(true)

            verify(exactly = 1) { foregroundServiceController.startService() }
            verify(exactly = 0) { foregroundServiceController.stopService() }
        }

    @Test
    fun `setKeepProcessAlive false stops the foreground service when running`() =
        runTest {
            service.setKeepProcessAlive(true)

            service.setKeepProcessAlive(false)

            verify(exactly = 1) { foregroundServiceController.startService() }
            verify(exactly = 1) { foregroundServiceController.stopService() }
        }

    @Test
    fun `setKeepProcessAlive is idempotent — repeated same-value calls are no-ops`() =
        runTest {
            // True → true → true should call startService exactly once.
            service.setKeepProcessAlive(true)
            service.setKeepProcessAlive(true)
            service.setKeepProcessAlive(true)
            verify(exactly = 1) { foregroundServiceController.startService() }
            verify(exactly = 0) { foregroundServiceController.stopService() }

            // False → false → false (after returning to stopped) should call stopService
            // exactly once total, not three times.
            service.setKeepProcessAlive(false)
            service.setKeepProcessAlive(false)
            verify(exactly = 1) { foregroundServiceController.stopService() }
        }

    @Test
    fun `setLocalDeliverySuppressed does NOT touch the foreground service`() =
        runTest {
            // This is the regression-pin for bisq-mobile#1450. Before the fix,
            // `setLocalDeliverySuppressed(true)` ALSO stopped the FG service. That
            // killed the keep-connected-in-background mode for users running
            // relayed+keepConnected=on. The decoupled contract: suppression only
            // gates `notify(…)` / observer registration. FG lifecycle is owned
            // by `setKeepProcessAlive`.
            service.setKeepProcessAlive(true)

            service.setLocalDeliverySuppressed(true)
            service.setLocalDeliverySuppressed(false)
            service.setLocalDeliverySuppressed(true)

            verify(exactly = 1) { foregroundServiceController.startService() }
            verify(exactly = 0) { foregroundServiceController.stopService() }
        }

    @Test
    fun `startService is a backward-compatible alias for setKeepProcessAlive true`() =
        runTest {
            // `startService()` is still called by the nodeApp's lifecycle service
            // (which doesn't differentiate between FG lifecycle and local notification
            // posting — local IS the only path on the node app). Verify it stays
            // wired to FG-start so the nodeApp keeps working without changes.
            service.startService()

            verify(exactly = 1) { foregroundServiceController.startService() }
            verify(exactly = 0) { foregroundServiceController.stopService() }
        }

    @Test
    fun `refreshServiceNotification delegates to the controller`() =
        runTest {
            // Used after a POST_NOTIFICATIONS grant to re-post the FG notification that
            // Android dropped while the permission was denied (issue #1749). The
            // running/not-running guard lives in the controller, so this is a plain
            // pass-through regardless of service state.
            service.refreshServiceNotification()

            verify(exactly = 1) { foregroundServiceController.refreshNotification() }
        }

    /**
     * Android 14+ lets the user swipe the foreground notification away, which also hides its shut down
     * action. Coming back to the app puts it back.
     */
    @Test
    fun `returning to the foreground re-posts the service notification`() =
        runTest {
            val isForeground = MutableStateFlow(false)
            every { appForegroundController.isForeground } returns isForeground
            val restartable =
                OpenTradesNotificationService(
                    notificationController = notificationController,
                    foregroundServiceController = foregroundServiceController,
                    tradesServiceFacade = tradesServiceFacade,
                    tradeChatMessagesServiceFacade = mockk(relaxed = true),
                    userProfileServiceFacade = userProfileServiceFacade,
                    appForegroundController = appForegroundController,
                    dispatcher = testDispatcher,
                )
            restartable.setKeepProcessAlive(true)
            advanceUntilIdle()
            verify(exactly = 0) { foregroundServiceController.refreshNotification() }

            isForeground.value = true
            advanceUntilIdle()

            verify(exactly = 1) { foregroundServiceController.refreshNotification() }
        }

    /** Every re-pairing stops the service and starts it again, and background notifications must still arm. */
    @Test
    fun `observers arm on the next background transition after a stop and start`() =
        runTest {
            val isForeground = MutableStateFlow(true)
            every { appForegroundController.isForeground } returns isForeground
            val restartable =
                OpenTradesNotificationService(
                    notificationController = notificationController,
                    foregroundServiceController = foregroundServiceController,
                    tradesServiceFacade = tradesServiceFacade,
                    tradeChatMessagesServiceFacade = mockk(relaxed = true),
                    userProfileServiceFacade = userProfileServiceFacade,
                    appForegroundController = appForegroundController,
                    dispatcher = testDispatcher,
                )
            advanceUntilIdle()

            restartable.stopNotificationService()
            restartable.setKeepProcessAlive(true)
            isForeground.value = false
            advanceUntilIdle()

            val openTrades = tradesServiceFacade.openTradeItems
            verify(exactly = 1) { foregroundServiceController.registerObserver(openTrades, any()) }
        }

    /** In relayed mode the foreground service stays off, but foregrounding must still clear the shown notifications. */
    @Test
    fun `foregrounding clears notifications after a stop and a relayed-mode start`() =
        runTest {
            val isForeground = MutableStateFlow(false)
            every { appForegroundController.isForeground } returns isForeground
            val restartable =
                OpenTradesNotificationService(
                    notificationController = notificationController,
                    foregroundServiceController = foregroundServiceController,
                    tradesServiceFacade = tradesServiceFacade,
                    tradeChatMessagesServiceFacade = mockk(relaxed = true),
                    userProfileServiceFacade = userProfileServiceFacade,
                    appForegroundController = appForegroundController,
                    dispatcher = testDispatcher,
                )
            advanceUntilIdle()

            restartable.stopNotificationService()
            restartable.setLocalDeliverySuppressed(true)
            isForeground.value = true
            advanceUntilIdle()

            verify(exactly = 1) { notificationController.clearPreRenderedNotifications() }
        }

    /**
     * A stop cancels the trades callback, but it runs on until it suspends: it must not register past the cancel,
     * nor mark the trade as observed, which would make the next live callback skip it.
     */
    @Test
    fun `a trades callback cancelled by a stop registers no trade observers`() =
        runTest {
            val openTrades = MutableStateFlow<List<TradeItemPresentationModel>>(emptyList())
            every { tradesServiceFacade.openTradeItems } returns openTrades
            every { appForegroundController.isForeground } returns MutableStateFlow(false)
            val onTrades = slot<suspend (List<TradeItemPresentationModel>) -> Unit>()
            every { foregroundServiceController.registerObserver(openTrades, capture(onTrades)) } just Runs
            OpenTradesNotificationService(
                notificationController = notificationController,
                foregroundServiceController = foregroundServiceController,
                tradesServiceFacade = tradesServiceFacade,
                tradeChatMessagesServiceFacade = mockk(relaxed = true),
                userProfileServiceFacade = userProfileServiceFacade,
                appForegroundController = appForegroundController,
                dispatcher = testDispatcher,
            )
            advanceUntilIdle()
            val trade = trade("trade-1")
            openTrades.value = listOf(trade)

            // When - the callback's job is cancelled before it reaches a suspension point
            launch {
                coroutineContext.job.cancel()
                onTrades.captured(listOf(trade))
            }
            advanceUntilIdle()

            // Then - only the trades observer itself, none for the trade
            verify(exactly = 1) { foregroundServiceController.registerObserver<Any?>(any(), any()) }

            // And the next live callback still observes the trade
            onTrades.captured(listOf(trade))
            verify(atLeast = 2) { foregroundServiceController.registerObserver<Any?>(any(), any()) }
        }

    private fun trade(tradeId: String): TradeItemPresentationModel {
        val tradeModel = mockk<BisqEasyTradeModel>(relaxed = true)
        every { tradeModel.takeOfferDate } returns 0L
        every { tradeModel.tradeState } returns MutableStateFlow(BisqEasyTradeStateEnum.INIT)
        val trade = mockk<TradeItemPresentationModel>(relaxed = true)
        every { trade.shortTradeId } returns tradeId
        every { trade.bisqEasyTradeModel } returns tradeModel
        return trade
    }
}
