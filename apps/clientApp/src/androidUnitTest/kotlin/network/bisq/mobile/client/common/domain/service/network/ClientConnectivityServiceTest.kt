package network.bisq.mobile.client.common.domain.service.network

import io.mockk.Runs
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import network.bisq.mobile.client.common.domain.httpclient.exception.UnauthorizedApiAccessException
import network.bisq.mobile.client.common.domain.websocket.ConnectionState
import network.bisq.mobile.client.common.domain.websocket.WebSocketClientService
import network.bisq.mobile.client.common.domain.websocket.exception.IncompatibleHttpApiVersionException
import network.bisq.mobile.client.common.domain.websocket.subscription.Topic
import network.bisq.mobile.client.common.test_utils.ClientKoinIntegrationTestBase
import network.bisq.mobile.data.service.network.ConnectivityService
import network.bisq.mobile.domain.model.PlatformInfo
import network.bisq.mobile.domain.model.PlatformType
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ClientConnectivityServiceTest : ClientKoinIntegrationTestBase() {
    private val webSocketClientService: WebSocketClientService = mockk(relaxed = true)
    private val connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Connected)

    private lateinit var clientConnectivityService: ClientConnectivityService

    override fun onSetup() {
        // Default: health check passes when connected
        coEvery { webSocketClientService.sendHealthCheck() } returns true
        every { webSocketClientService.isSubscriptionsPending } returns MutableStateFlow(false)
        every { webSocketClientService.failedSubscriptionTopics } returns MutableStateFlow(emptySet())
        every { webSocketClientService.isAwaitingPairingCredentials } returns MutableStateFlow(false)
        connectionState.value = ConnectionState.Connected
        every { webSocketClientService.connectionState } returns connectionState
        clientConnectivityService = ClientConnectivityService(webSocketClientService, androidPlatformInfo)
        // Reset static averageTripTime via public API: the averaging formula
        // (current + new) / 2 converges quickly to 0, ensuring isSlow() returns false.
        repeat(20) { ClientConnectivityService.newRequestRoundTripTime(0) }
    }

    private val androidPlatformInfo =
        object : PlatformInfo {
            override val name = "Android Test"
            override val type = PlatformType.ANDROID
        }

    private val iosPlatformInfo =
        object : PlatformInfo {
            override val name = "iOS Test"
            override val type = PlatformType.IOS
        }

    private class TestClientConnectivityService(
        webSocket: WebSocketClientService,
        platform: PlatformInfo,
    ) : ClientConnectivityService(webSocket, platform) {
        override val maxReconnectingDurationMs: Long
            get() = 400L
    }

    private class ResumeTestConnectivityService(
        webSocket: WebSocketClientService,
        platform: PlatformInfo,
        override val resumeReverifyMinAwayMs: Long,
    ) : ClientConnectivityService(webSocket, platform) {
        override val resumeStartDelayMs: Long
            get() = 0L
    }

    /**
     * Monitoring runs on Dispatchers.Default and launches into the Main-backed service scope.
     * Cancelling alone leaves that thread running, so teardown's resetMain could race it.
     */
    private suspend fun ClientConnectivityService.stopMonitoringAndAwait() {
        val monitoringJob = job
        stopMonitoring()
        monitoringJob?.join()
    }

    private suspend fun ClientConnectivityService.deactivateAndAwait() {
        val monitoringJob = job
        deactivate()
        monitoringJob?.join()
    }

    override fun onTearDown() {
        try {
            try {
                runBlocking { clientConnectivityService.stopMonitoringAndAwait() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            // Reset static state to prevent cross-test interference
            ClientConnectivityService.resetAverageTripTime()
        } finally {
            super.onTearDown()
        }
    }

    @Test
    fun `checkConnectivity calls triggerReconnect when not connected`() =
        runBlocking {
            every { webSocketClientService.isConnected() } returns false
            coEvery { webSocketClientService.triggerReconnect() } just Runs

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 100, startDelay = 0)
            delay(300)

            coVerify(atLeast = 1) { webSocketClientService.triggerReconnect() }
        }

    @Test
    fun `checkConnectivity returns RECONNECTING when not connected`() =
        runBlocking {
            every { webSocketClientService.isConnected() } returns false
            coEvery { webSocketClientService.triggerReconnect() } just Runs

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 100, startDelay = 0)
            delay(300)

            assertEquals(ConnectivityService.ConnectivityStatus.RECONNECTING, clientConnectivityService.status.value)
        }

    @Test
    fun `checkConnectivity returns DISCONNECTED and skips reconnect when awaiting pairing credentials`() =
        runBlocking {
            every { webSocketClientService.isConnected() } returns false
            every { webSocketClientService.isAwaitingPairingCredentials } returns MutableStateFlow(true)
            coEvery { webSocketClientService.triggerReconnect() } just Runs

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 100, startDelay = 0)
            delay(300)

            assertEquals(ConnectivityService.ConnectivityStatus.DISCONNECTED, clientConnectivityService.status.value)
            coVerify(exactly = 0) { webSocketClientService.triggerReconnect() }
        }

    @Test
    fun `checkConnectivity returns DISCONNECTED and never reconnects after an incompatible node API version`() =
        runBlocking {
            every { webSocketClientService.isConnected() } returns false
            connectionState.value = ConnectionState.Disconnected(IncompatibleHttpApiVersionException("1.0.0"))
            coEvery { webSocketClientService.triggerReconnect() } just Runs
            coEvery { webSocketClientService.forceClientRecreation() } just Runs

            clientConnectivityService.activate()
            // Past the forced recreation threshold (12 cycles)
            clientConnectivityService.startMonitoring(period = 50, startDelay = 0)
            delay(50 * 15)

            assertEquals(ConnectivityService.ConnectivityStatus.DISCONNECTED, clientConnectivityService.status.value)
            coVerify(exactly = 0) { webSocketClientService.triggerReconnect() }
            coVerify(exactly = 0) { webSocketClientService.forceClientRecreation() }
        }

    @Test
    fun `incompatibleNodeApiVersion follows the websocket connection state`() =
        runBlocking {
            connectionState.value = ConnectionState.Disconnected(IncompatibleHttpApiVersionException("1.0.0"))
            assertEquals("1.0.0", clientConnectivityService.incompatibleNodeApiVersion.first())

            connectionState.value = ConnectionState.Connected
            assertNull(clientConnectivityService.incompatibleNodeApiVersion.first())
        }

    @Test
    fun `checkConnectivity returns CONNECTED_AND_DATA_RECEIVED when connected and health check passes`() =
        runBlocking {
            every { webSocketClientService.isConnected() } returns true

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 100, startDelay = 0)
            delay(300)

            assertEquals(
                ConnectivityService.ConnectivityStatus.CONNECTED_AND_DATA_RECEIVED,
                clientConnectivityService.status.value,
            )
        }

    @Test
    fun `checkConnectivity does not call triggerReconnect when connected and healthy`() =
        runBlocking {
            every { webSocketClientService.isConnected() } returns true
            coEvery { webSocketClientService.triggerReconnect() } just Runs

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 100, startDelay = 0)
            delay(300)

            coVerify(exactly = 0) { webSocketClientService.triggerReconnect() }
        }

    @Test
    fun `checkConnectivity transitions from RECONNECTING to CONNECTED_AND_DATA_RECEIVED`() =
        runBlocking {
            var isConnected = false
            every { webSocketClientService.isConnected() } answers { isConnected }
            coEvery { webSocketClientService.triggerReconnect() } just Runs

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 100, startDelay = 0)
            delay(300)

            assertEquals(ConnectivityService.ConnectivityStatus.RECONNECTING, clientConnectivityService.status.value)

            isConnected = true
            delay(300)

            assertEquals(
                ConnectivityService.ConnectivityStatus.CONNECTED_AND_DATA_RECEIVED,
                clientConnectivityService.status.value,
            )
        }

    @Test
    fun `monitoringStartDelay is 5s for non-Tor connections`() {
        every { webSocketClientService.isTorProxy } returns false
        assertEquals(ClientConnectivityService.START_DELAY, clientConnectivityService.monitoringStartDelay())
    }

    @Test
    fun `monitoringStartDelay is 20s for Tor connections`() {
        every { webSocketClientService.isTorProxy } returns true
        assertEquals(ClientConnectivityService.START_DELAY_TOR, clientConnectivityService.monitoringStartDelay())
    }

    @Test
    fun `startMonitoring does not read isTorProxy synchronously at call time`() =
        runBlocking {
            // Regression test for the startup race: previously startMonitoring() called
            // monitoringStartDelay() synchronously, reading isTorProxy before
            // WebSocketClientService.currentClientSettings was applied.
            // The fix defers the read to inside the monitoring coroutine after the base delay.
            var isTorProxyQueried = false
            every { webSocketClientService.isTorProxy } answers {
                isTorProxyQueried = true
                false
            }

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring() // no explicit startDelay

            // isTorProxy must not have been read yet — the monitoring coroutine is scheduled
            // but hasn't started executing (it first waits START_DELAY ms).
            assertFalse(
                isTorProxyQueried,
                "isTorProxy must not be queried synchronously in startMonitoring() — " +
                    "it must be deferred until after the base delay so settings have time to load",
            )
            clientConnectivityService.stopMonitoringAndAwait()
        }

    @Test
    fun `startMonitoring calls checkConnectivity periodically`() =
        runBlocking {
            var healthCheckCount = 0
            every { webSocketClientService.isConnected() } returns true
            coEvery { webSocketClientService.sendHealthCheck() } answers {
                healthCheckCount++
                true
            }

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 100, startDelay = 0)
            delay(500)

            assertTrue(healthCheckCount >= 3, "Expected at least 3 health checks, got $healthCheckCount")
        }

    @Test
    fun `stopMonitoring cancels periodic checks`() =
        runBlocking {
            var healthCheckCount = 0
            every { webSocketClientService.isConnected() } returns true
            coEvery { webSocketClientService.sendHealthCheck() } answers {
                healthCheckCount++
                true
            }

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 100, startDelay = 0)
            delay(300)

            val checksBeforeStop = healthCheckCount
            clientConnectivityService.stopMonitoringAndAwait()
            delay(500)

            assertTrue(healthCheckCount <= checksBeforeStop + 1, "Checks continued after stopMonitoring")
        }

    @Test
    fun `initial status is BOOTSTRAPPING`() {
        val initialStatus = clientConnectivityService.status.value
        assertEquals(ConnectivityService.ConnectivityStatus.BOOTSTRAPPING, initialStatus)
    }

    @Test
    fun `isSlow returns false when sessionTotalRequests is low`() =
        runBlocking {
            every { webSocketClientService.isConnected() } returns true

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 100, startDelay = 0)
            delay(300)

            assertEquals(
                ConnectivityService.ConnectivityStatus.CONNECTED_AND_DATA_RECEIVED,
                clientConnectivityService.status.value,
            )
        }

    @Test
    fun `checkConnectivity returns REQUESTING_INVENTORY when connected but slow`() =
        runBlocking {
            every { webSocketClientService.isConnected() } returns true

            for (i in 0 until ClientConnectivityService.MIN_REQUESTS_TO_ASSESS_SPEED + 1) {
                ClientConnectivityService.newRequestRoundTripTime(
                    ClientConnectivityService.ROUND_TRIP_SLOW_THRESHOLD + 100,
                )
            }

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 100, startDelay = 0)
            delay(300)

            assertEquals(ConnectivityService.ConnectivityStatus.REQUESTING_INVENTORY, clientConnectivityService.status.value)
        }

    @Test
    fun `checkConnectivity returns CONNECTED_WITH_LIMITATIONS when healthy connection has failed subscriptions`() =
        runBlocking {
            every { webSocketClientService.isConnected() } returns true
            every { webSocketClientService.failedSubscriptionTopics } returns MutableStateFlow(setOf(Topic.MARKET_PRICE))

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 100, startDelay = 0)
            delay(300)

            assertEquals(
                ConnectivityService.ConnectivityStatus.CONNECTED_WITH_LIMITATIONS,
                clientConnectivityService.status.value,
            )
        }

    @Test
    fun `checkConnectivity returns CONNECTED_WITH_LIMITATIONS after untrusted connection recovers with failed subscriptions`() =
        runBlocking {
            var healthCheckPasses = false
            every { webSocketClientService.isConnected() } returns true
            every { webSocketClientService.failedSubscriptionTopics } returns MutableStateFlow(setOf(Topic.NUM_OFFERS))
            coEvery { webSocketClientService.sendHealthCheck() } answers { healthCheckPasses }
            coEvery { webSocketClientService.forceReconnect() } just Runs

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 100, startDelay = 0)
            delay(300)

            assertEquals(ConnectivityService.ConnectivityStatus.RECONNECTING, clientConnectivityService.status.value)

            healthCheckPasses = true
            delay(300)

            assertEquals(
                ConnectivityService.ConnectivityStatus.CONNECTED_WITH_LIMITATIONS,
                clientConnectivityService.status.value,
            )
        }

    @Test
    fun `triggerReconnect called repeatedly while disconnected`() =
        runBlocking {
            every { webSocketClientService.isConnected() } returns false
            coEvery { webSocketClientService.triggerReconnect() } just Runs

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 100, startDelay = 0)
            delay(500)

            coVerify(atLeast = 3) { webSocketClientService.triggerReconnect() }
        }

    @Test
    fun `service lifecycle activate and deactivate work correctly`() =
        runBlocking {
            every { webSocketClientService.isConnected() } returns true

            clientConnectivityService.activate()
            assertTrue(true)

            clientConnectivityService.deactivateAndAwait()
            assertTrue(true)
        }

    @Test
    fun `health check failure triggers forceReconnect and RECONNECTING status`() =
        runBlocking {
            every { webSocketClientService.isConnected() } returns true
            coEvery { webSocketClientService.sendHealthCheck() } returns false
            coEvery { webSocketClientService.forceReconnect() } just Runs

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 100, startDelay = 0)
            delay(300)

            assertEquals(ConnectivityService.ConnectivityStatus.RECONNECTING, clientConnectivityService.status.value)
            coVerify(atLeast = 1) { webSocketClientService.forceReconnect() }
        }

    @Test
    fun `single health check failure is tolerated and does not flip to RECONNECTING`() =
        runBlocking {
            // Debounce: one missed health check (common on slow Tor circuits) must not
            // tear down a connection that isConnected() still reports as alive.
            every { webSocketClientService.isConnected() } returns true
            coEvery { webSocketClientService.sendHealthCheck() } returns false
            coEvery { webSocketClientService.forceReconnect() } just Runs

            clientConnectivityService.activate()
            // Single cycle, then stop before a second failure can accrue.
            clientConnectivityService.startMonitoring(period = 10_000, startDelay = 0)
            delay(200)
            clientConnectivityService.stopMonitoringAndAwait()

            assertEquals(
                ConnectivityService.ConnectivityStatus.CONNECTED_AND_DATA_RECEIVED,
                clientConnectivityService.status.value,
                "A single failed health check should be tolerated, staying connected",
            )
            coVerify(exactly = 0) { webSocketClientService.forceReconnect() }
        }

    @Test
    fun `healthCheckTimeout is larger for Tor than clearnet`() {
        every { webSocketClientService.isTorProxy } returns false
        assertEquals(ClientConnectivityService.TIMEOUT, clientConnectivityService.healthCheckTimeout())

        every { webSocketClientService.isTorProxy } returns true
        assertEquals(ClientConnectivityService.TIMEOUT_TOR, clientConnectivityService.healthCheckTimeout())
        assertTrue(
            ClientConnectivityService.TIMEOUT_TOR > ClientConnectivityService.TIMEOUT,
            "Tor health-check timeout must exceed the clearnet timeout",
        )
    }

    @Test
    fun `health check exception triggers forceReconnect`() =
        runBlocking {
            every { webSocketClientService.isConnected() } returns true
            coEvery { webSocketClientService.sendHealthCheck() } throws RuntimeException("connection dead")
            coEvery { webSocketClientService.forceReconnect() } just Runs

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 100, startDelay = 0)
            delay(300)

            coVerify(atLeast = 1) { webSocketClientService.forceReconnect() }
        }

    @Test
    fun `deactivate resets status to BOOTSTRAPPING`() =
        runBlocking {
            every { webSocketClientService.isConnected() } returns true

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 100, startDelay = 0)
            delay(300)

            // Verify we're connected
            assertEquals(
                ConnectivityService.ConnectivityStatus.CONNECTED_AND_DATA_RECEIVED,
                clientConnectivityService.status.value,
            )

            // Deactivate should reset status
            clientConnectivityService.deactivateAndAwait()

            assertEquals(
                ConnectivityService.ConnectivityStatus.BOOTSTRAPPING,
                clientConnectivityService.status.value,
                "Status should be reset to BOOTSTRAPPING after deactivate",
            )
        }

    @Test
    fun `deactivate then activate resets status and restarts monitoring`() =
        runBlocking {
            every { webSocketClientService.isConnected() } returns true

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 100, startDelay = 0)
            delay(300)

            // Verify connected
            assertEquals(
                ConnectivityService.ConnectivityStatus.CONNECTED_AND_DATA_RECEIVED,
                clientConnectivityService.status.value,
            )

            // Full lifecycle restart (activate internally calls startMonitoring with default delays)
            clientConnectivityService.deactivateAndAwait()
            clientConnectivityService.activate()

            // Immediately after reactivation, status should be BOOTSTRAPPING
            assertEquals(
                ConnectivityService.ConnectivityStatus.BOOTSTRAPPING,
                clientConnectivityService.status.value,
                "Status should be BOOTSTRAPPING after deactivate/activate cycle",
            )

            // Override the default monitoring with short delays to verify it recovers
            clientConnectivityService.startMonitoring(period = 100, startDelay = 0)
            delay(300)
            assertEquals(
                ConnectivityService.ConnectivityStatus.CONNECTED_AND_DATA_RECEIVED,
                clientConnectivityService.status.value,
                "Monitoring should detect connectivity after activate",
            )
        }

    @Test
    fun `recovery after health check failure when server comes back`() =
        runBlocking {
            var healthCheckPasses = false
            every { webSocketClientService.isConnected() } returns true
            coEvery { webSocketClientService.sendHealthCheck() } answers { healthCheckPasses }
            coEvery { webSocketClientService.forceReconnect() } just Runs

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 100, startDelay = 0)
            delay(300)

            assertEquals(ConnectivityService.ConnectivityStatus.RECONNECTING, clientConnectivityService.status.value)

            // Server comes back
            healthCheckPasses = true
            delay(300)

            assertEquals(
                ConnectivityService.ConnectivityStatus.CONNECTED_AND_DATA_RECEIVED,
                clientConnectivityService.status.value,
            )
        }

    @Test
    fun `prolonged RECONNECTING transitions to DISCONNECT after timeout`() =
        runBlocking {
            every { webSocketClientService.isConnected() } returns false
            coEvery { webSocketClientService.triggerReconnect() } just Runs

            val service =
                TestClientConnectivityService(
                    webSocketClientService,
                    androidPlatformInfo,
                )
            try {
                service.activate()
                service.startMonitoring(period = 100, startDelay = 0)
                delay(100)
                assertEquals(
                    ConnectivityService.ConnectivityStatus.RECONNECTING,
                    service.status.value,
                )
                testDispatcher.scheduler.advanceTimeBy(500L)
                assertEquals(
                    ConnectivityService.ConnectivityStatus.DISCONNECTED,
                    service.status.value,
                )
            } finally {
                service.deactivateAndAwait()
            }
        }

    @Test
    fun `after RECONNECTING timeout status stays DISCONNECT while reconnection still fails`() =
        runBlocking {
            every { webSocketClientService.isConnected() } returns false
            coEvery { webSocketClientService.triggerReconnect() } just Runs

            val service =
                TestClientConnectivityService(
                    webSocketClientService,
                    androidPlatformInfo,
                )
            try {
                service.activate()
                service.startMonitoring(period = 100, startDelay = 0)
                delay(100)
                assertEquals(
                    ConnectivityService.ConnectivityStatus.RECONNECTING,
                    service.status.value,
                )
                testDispatcher.scheduler.advanceTimeBy(500L)
                assertEquals(ConnectivityService.ConnectivityStatus.DISCONNECTED, service.status.value)

                // Further polls still submit RECONNECTING; base class keeps DISCONNECTED
                delay(200)
                assertEquals(
                    ConnectivityService.ConnectivityStatus.DISCONNECTED,
                    service.status.value,
                    "Should not oscillate back to RECONNECTING after timeout",
                )
            } finally {
                service.deactivateAndAwait()
            }
        }

    @Test
    fun `connection stays RECONNECTING when isConnected true but health check keeps failing`() =
        runBlocking {
            // Simulates desktop node shutdown: TCP connection stays alive (isConnected=true)
            // but server never responds to health checks
            every { webSocketClientService.isConnected() } returns true
            coEvery { webSocketClientService.sendHealthCheck() } returns false
            coEvery { webSocketClientService.forceReconnect() } just Runs

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 100, startDelay = 0)

            // Debounce: the first failed health check is tolerated; once
            // HEALTH_CHECK_FAILURE_THRESHOLD consecutive failures accrue the connection
            // is marked untrusted and RECONNECTING is set.
            delay(400)
            assertEquals(ConnectivityService.ConnectivityStatus.RECONNECTING, clientConnectivityService.status.value)

            // Subsequent cycles: isConnected() still true but connectionUntrusted flag
            // prevents re-entering the "connected" path — stays RECONNECTING
            delay(500)
            assertEquals(
                ConnectivityService.ConnectivityStatus.RECONNECTING,
                clientConnectivityService.status.value,
                "Should remain RECONNECTING when health checks keep failing on half-open connection",
            )

            // Verify forceReconnect was called multiple times (not just once)
            coVerify(atLeast = 3) { webSocketClientService.forceReconnect() }
        }

    // ///////////////////////////////////////////////////////////////////////////
    // Force client recreation recovery tests
    // ///////////////////////////////////////////////////////////////////////////

    @Test
    fun `calls forceClientRecreation after threshold disconnected cycles`() =
        runBlocking {
            // Both platforms share the same threshold today; exercise each when-branch.
            for (platform in listOf(androidPlatformInfo, iosPlatformInfo)) {
                clearMocks(webSocketClientService)
                every { webSocketClientService.isConnected() } returns false
                every { webSocketClientService.isAwaitingPairingCredentials } returns MutableStateFlow(false)
                every { webSocketClientService.failedSubscriptionTopics } returns MutableStateFlow(emptySet())
                every { webSocketClientService.connectionState } returns MutableStateFlow(ConnectionState.Disconnected())
                coEvery { webSocketClientService.triggerReconnect() } just Runs
                coEvery { webSocketClientService.forceClientRecreation() } just Runs

                val service = ClientConnectivityService(webSocketClientService, platform)
                try {
                    service.activate()
                    // Threshold is 12 cycles on both platforms; use a short period to hit it quickly.
                    service.startMonitoring(period = 50, startDelay = 0)
                    delay(50 * 15)

                    coVerify(atLeast = 1) { webSocketClientService.forceClientRecreation() }
                } finally {
                    service.stopMonitoringAndAwait()
                }
            }
        }

    @Test
    fun `calls forceClientRecreation after threshold untrusted health check failures`() =
        runBlocking {
            every { webSocketClientService.isConnected() } returns true
            coEvery { webSocketClientService.sendHealthCheck() } returns false
            coEvery { webSocketClientService.forceReconnect() } just Runs
            coEvery { webSocketClientService.forceClientRecreation() } just Runs

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 50, startDelay = 0)
            // One extra cycle is now consumed by the health-check debounce before the
            // untrusted reconnect cycles start counting toward the recreation threshold.
            delay(50 * 18)

            coVerify(atLeast = 1) { webSocketClientService.forceClientRecreation() }
        }

    @Test
    fun `uses triggerReconnect before reaching forceClientRecreation threshold`() =
        runBlocking {
            every { webSocketClientService.isConnected() } returns false
            coEvery { webSocketClientService.triggerReconnect() } just Runs
            coEvery { webSocketClientService.forceClientRecreation() } just Runs

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 50, startDelay = 0)
            delay(50 * 5)

            coVerify(atLeast = 1) { webSocketClientService.triggerReconnect() }
            coVerify(exactly = 0) { webSocketClientService.forceClientRecreation() }
        }

    @Test
    fun `resets reconnecting counter when connection recovers`() =
        runBlocking {
            var connected = false
            every { webSocketClientService.isConnected() } answers { connected }
            coEvery { webSocketClientService.triggerReconnect() } just Runs
            coEvery { webSocketClientService.forceClientRecreation() } just Runs

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 50, startDelay = 0)
            delay(50 * 5)

            connected = true
            delay(50 * 3)

            assertEquals(
                ConnectivityService.ConnectivityStatus.CONNECTED_AND_DATA_RECEIVED,
                clientConnectivityService.status.value,
            )

            connected = false
            delay(50 * 5)

            coVerify(exactly = 0) { webSocketClientService.forceClientRecreation() }
        }

    @Test
    fun `clientRevoked delegates to webSocketClientService and acknowledgeRevocation resets it`() =
        runBlocking {
            val revokedFlow = MutableStateFlow(false)
            every { webSocketClientService.clientRevoked } returns revokedFlow

            assertEquals(false, clientConnectivityService.clientRevoked.value)

            revokedFlow.value = true
            assertEquals(true, clientConnectivityService.clientRevoked.value)

            every { webSocketClientService.acknowledgeRevocation() } answers { revokedFlow.value = false }
            clientConnectivityService.acknowledgeRevocation()
            assertEquals(false, clientConnectivityService.clientRevoked.value)
        }

    @Test
    fun `health check 401 triggers session renewal and sets RECONNECTING`() =
        runBlocking {
            every { webSocketClientService.isConnected() } returns true
            coEvery { webSocketClientService.sendHealthCheck() } throws UnauthorizedApiAccessException()
            coEvery { webSocketClientService.attemptSessionRenewal() } just Runs

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 100, startDelay = 0)
            delay(300)

            assertEquals(ConnectivityService.ConnectivityStatus.RECONNECTING, clientConnectivityService.status.value)
            coVerify(atLeast = 1) { webSocketClientService.attemptSessionRenewal() }
        }

    @Test
    fun `pending blocks run when connection recovers from DISCONNECTED after RECONNECTING timeout`() =
        runBlocking {
            var connected = false
            every { webSocketClientService.isConnected() } answers { connected }
            coEvery { webSocketClientService.triggerReconnect() } just Runs
            coEvery { webSocketClientService.forceReconnect() } just Runs

            val service =
                TestClientConnectivityService(
                    webSocketClientService,
                    androidPlatformInfo,
                )

            @Suppress("UNCHECKED_CAST")
            val pendingBlocks =
                ClientConnectivityService::class.java
                    .getDeclaredField("pendingConnectivityBlocks")
                    .apply { isAccessible = true }
                    .get(service) as MutableList<suspend () -> Unit>
            pendingBlocks.add { /* marker; we observe whether it gets drained */ }
            assertEquals(1, pendingBlocks.size, "Pre-condition: marker block was injected")

            try {
                service.activate()
                service.startMonitoring(period = 100, startDelay = 0)

                // 1. Server is down → status becomes RECONNECTING
                delay(150)
                assertEquals(
                    ConnectivityService.ConnectivityStatus.RECONNECTING,
                    service.status.value,
                )

                // Fire the RECONNECTING → DISCONNECTED timeout in the base
                // class.  The timeout coroutine runs on the test dispatcher
                // (Main), so we advance virtual time to make it fire.
                // `maxReconnectingDurationMs = 400L` in the test subclass.
                testDispatcher.scheduler.advanceTimeBy(500L)
                testDispatcher.scheduler.runCurrent()
                assertEquals(
                    ConnectivityService.ConnectivityStatus.DISCONNECTED,
                    service.status.value,
                )

                // Connection comes back.  The next monitor cycle should
                // transition DISCONNECTED → CONNECTED_AND_DATA_RECEIVED and
                // flush any pending connectivity blocks.
                connected = true
                delay(300)
                assertEquals(
                    ConnectivityService.ConnectivityStatus.CONNECTED_AND_DATA_RECEIVED,
                    service.status.value,
                )

                delay(300)

                assertEquals(
                    0,
                    pendingBlocks.size,
                    "After recovery from DISCONNECTED, pending connectivity blocks should be drained.",
                )
            } finally {
                service.deactivateAndAwait()
            }
        }

    // ///////////////////////////////////////////////////////////////////////////
    // Return from the background and early checks
    // ///////////////////////////////////////////////////////////////////////////

    @Test
    fun `return after the minimum time away reverifies the connection with no tolerated miss`() =
        runBlocking {
            val service = ResumeTestConnectivityService(webSocketClientService, androidPlatformInfo, resumeReverifyMinAwayMs = 100)
            try {
                every { webSocketClientService.isConnected() } returns true
                coEvery { webSocketClientService.forceReconnect() } just Runs
                service.activate()
                service.startMonitoring(period = 10_000, startDelay = 0)
                delay(200)
                assertEquals(ConnectivityService.ConnectivityStatus.CONNECTED_AND_DATA_RECEIVED, service.status.value)

                service.stopMonitoringAndAwait()
                coEvery { webSocketClientService.sendHealthCheck() } returns false
                delay(200)
                // Default start delay: the short resume delay, not the 5s cold-start delay
                service.startMonitoring(period = 10_000)
                delay(300)

                assertEquals(ConnectivityService.ConnectivityStatus.RECONNECTING, service.status.value)
                coVerify(exactly = 1) { webSocketClientService.forceReconnect() }
            } finally {
                service.deactivateAndAwait()
            }
        }

    @Test
    fun `short interruption resumes quickly and keeps the single miss tolerance`() =
        runBlocking {
            val service = ResumeTestConnectivityService(webSocketClientService, androidPlatformInfo, resumeReverifyMinAwayMs = 60_000)
            try {
                every { webSocketClientService.isConnected() } returns true
                coEvery { webSocketClientService.forceReconnect() } just Runs
                service.activate()
                service.startMonitoring(period = 10_000, startDelay = 0)
                delay(200)

                service.stopMonitoringAndAwait()
                coEvery { webSocketClientService.sendHealthCheck() } returns false
                service.startMonitoring(period = 10_000)
                delay(300)

                coVerify(exactly = 2) { webSocketClientService.sendHealthCheck() }
                assertEquals(ConnectivityService.ConnectivityStatus.CONNECTED_AND_DATA_RECEIVED, service.status.value)
                coVerify(exactly = 0) { webSocketClientService.forceReconnect() }
            } finally {
                service.deactivateAndAwait()
            }
        }

    @Test
    fun `start after deactivate is a cold start, not a return`() =
        runBlocking {
            val service = ResumeTestConnectivityService(webSocketClientService, androidPlatformInfo, resumeReverifyMinAwayMs = 0)
            every { webSocketClientService.isConnected() } returns true
            service.activate()
            service.startMonitoring(period = 10_000, startDelay = 0)
            delay(200)
            service.deactivateAndAwait()

            // activate() starts monitoring with the default delay
            service.activate()
            delay(300)
            service.deactivateAndAwait()

            // Cold start waits START_DELAY (5s), so no second check within 300ms
            coVerify(exactly = 1) { webSocketClientService.sendHealthCheck() }
        }

    @Test
    fun `health check failure with the socket closed shows RECONNECTING without tolerating a miss`() =
        runBlocking {
            var connected = true
            every { webSocketClientService.isConnected() } answers { connected }
            coEvery { webSocketClientService.sendHealthCheck() } answers {
                connected = false
                false
            }
            coEvery { webSocketClientService.triggerReconnect() } just Runs

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 10_000, startDelay = 0)
            delay(200)

            assertEquals(ConnectivityService.ConnectivityStatus.RECONNECTING, clientConnectivityService.status.value)
            coVerify(exactly = 1) { webSocketClientService.triggerReconnect() }
            coVerify(exactly = 0) { webSocketClientService.forceReconnect() }
        }

    @Test
    fun `WebSocket disconnect and reconnect each trigger a check before the period ends`() =
        runBlocking {
            var connected = true
            every { webSocketClientService.isConnected() } answers { connected }
            coEvery { webSocketClientService.triggerReconnect() } just Runs

            clientConnectivityService.activate()
            clientConnectivityService.startMonitoring(period = 10_000, startDelay = 0)
            delay(200)
            coVerify(exactly = 1) { webSocketClientService.sendHealthCheck() }

            connected = false
            connectionState.value = ConnectionState.Disconnected()
            delay(200)
            assertEquals(ConnectivityService.ConnectivityStatus.RECONNECTING, clientConnectivityService.status.value)
            coVerify(exactly = 1) { webSocketClientService.triggerReconnect() }

            connected = true
            connectionState.value = ConnectionState.Connected
            delay(200)
            coVerify(exactly = 2) { webSocketClientService.sendHealthCheck() }
            assertEquals(ConnectivityService.ConnectivityStatus.CONNECTED_AND_DATA_RECEIVED, clientConnectivityService.status.value)
        }
}
