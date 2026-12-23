package network.bisq.mobile.client.common.domain.service.reputation

import io.ktor.http.HttpStatusCode
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import network.bisq.mobile.client.common.domain.websocket.api_proxy.WebSocketRestApiException
import network.bisq.mobile.client.common.domain.websocket.messages.WebSocketEvent
import network.bisq.mobile.client.common.domain.websocket.subscription.ModificationType
import network.bisq.mobile.client.common.domain.websocket.subscription.Topic
import network.bisq.mobile.client.common.domain.websocket.subscription.WebSocketEventObserver
import network.bisq.mobile.client.common.test_utils.ClientKoinIntegrationTestBase
import network.bisq.mobile.data.replicated.user.reputation.ReputationScoreVO
import network.bisq.mobile.test.coroutines.StandardTestDispatcherProvider
import network.bisq.mobile.test.coroutines.TrackingDefaultDispatcherProvider
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ClientReputationServiceFacadeTest : ClientKoinIntegrationTestBase() {
    private val apiGateway: ReputationApiGateway = mockk(relaxed = true)
    private val json = Json { ignoreUnknownKeys = true }
    private lateinit var facade: ClientReputationServiceFacade

    override fun onSetup() {
        facade = ClientReputationServiceFacade(apiGateway, json, StandardTestDispatcherProvider(testDispatcher), isDebug = false)
    }

    private fun createFacade(isDebug: Boolean) = ClientReputationServiceFacade(apiGateway, json, StandardTestDispatcherProvider(testDispatcher), isDebug = isDebug)

    @Test
    fun `activate subscribes to user reputation`() =
        runTest {
            val observer = WebSocketEventObserver()
            coEvery { apiGateway.subscribeUserReputation() } returns observer

            facade.activate()
            advanceUntilIdle()

            coVerify { apiGateway.subscribeUserReputation() }
        }

    /** Each event is the full score map for every profile, so it is subscribed and applied off main. */
    @Test
    fun `reputation is subscribed and applied on the default dispatcher`() =
        runTest {
            val dispatchers = TrackingDefaultDispatcherProvider(testDispatcher)
            val observer = WebSocketEventObserver()
            var subscribedOnDefault = false
            coEvery { apiGateway.subscribeUserReputation() } answers {
                subscribedOnDefault = dispatchers.isRunningOnDefault
                observer
            }
            facade = ClientReputationServiceFacade(apiGateway, json, dispatchers, isDebug = false)
            // Unconfined, so it runs inside the write that publishes the scores and sees its dispatcher.
            var appliedOnDefault = false
            backgroundScope.launch(Dispatchers.Unconfined) {
                facade.scoreByUserProfileId.collect { scores ->
                    if (scores.isNotEmpty()) appliedOnDefault = dispatchers.isRunningOnDefault
                }
            }

            facade.activate()
            advanceUntilIdle()
            observer.setEvent(reputationEvent("""{"user-1":{"totalScore":120,"fiveSystemScore":4.2,"ranking":5}}"""))
            advanceUntilIdle()

            assertTrue(subscribedOnDefault)
            assertEquals(120L, facade.scoreByUserProfileId.value["user-1"])
            assertTrue(appliedOnDefault)
        }

    /** The collector applies off main, so deactivate must wait for it rather than return while it still runs. */
    @Test
    fun `deactivate waits for in-flight collector work to finish`() =
        runTest {
            var subscribeFinished = false
            coEvery { apiGateway.subscribeUserReputation() } coAnswers {
                withContext(NonCancellable) { delay(1_000) }
                subscribeFinished = true
                WebSocketEventObserver()
            }
            facade.activate()
            runCurrent()

            facade.deactivate()

            assertTrue(subscribeFinished)
        }

    @Test
    fun `deactivate drops the scores of the previous node`() =
        runTest {
            val observer = WebSocketEventObserver()
            coEvery { apiGateway.subscribeUserReputation() } returns observer
            facade.activate()
            advanceUntilIdle()
            observer.setEvent(reputationEvent("""{"user-1":{"totalScore":120,"fiveSystemScore":4.2,"ranking":5}}"""))
            advanceUntilIdle()

            facade.deactivate()

            assertTrue(facade.scoreByUserProfileId.value.isEmpty())
            assertTrue(facade.getReputation("user-1").isFailure)
        }

    @Test
    fun `activate tolerates reputation subscription failure`() =
        runTest {
            coEvery { apiGateway.subscribeUserReputation() } throws RuntimeException("subscribe failed")

            facade.activate()
            advanceUntilIdle()
        }

    @Test
    fun `reputation websocket event updates scoreByUserProfileId`() =
        runTest {
            val observer = WebSocketEventObserver()
            coEvery { apiGateway.subscribeUserReputation() } returns observer

            facade.activate()
            advanceUntilIdle()

            observer.setEvent(reputationEvent("""{"user-1":{"totalScore":120,"fiveSystemScore":4.2,"ranking":5}}"""))
            advanceUntilIdle()

            assertEquals(120L, facade.scoreByUserProfileId.value["user-1"])
        }

    @Test
    fun `reputation websocket event with null deferredPayload is ignored`() =
        runTest {
            val observer = WebSocketEventObserver()
            coEvery { apiGateway.subscribeUserReputation() } returns observer

            facade.activate()
            advanceUntilIdle()

            observer.setEvent(
                WebSocketEvent(
                    topic = Topic.REPUTATION,
                    subscriberId = "reputation-test",
                    deferredPayload = null,
                    modificationType = ModificationType.REPLACE,
                    sequenceNumber = 1,
                ),
            )
            advanceUntilIdle()

            assertTrue(facade.scoreByUserProfileId.value.isEmpty())
        }

    @Test
    fun `reputation websocket event with invalid payload is ignored`() =
        runTest {
            val observer = WebSocketEventObserver()
            coEvery { apiGateway.subscribeUserReputation() } returns observer

            facade.activate()
            advanceUntilIdle()

            observer.setEvent(reputationEvent("""not-json"""))
            advanceUntilIdle()

            assertTrue(facade.scoreByUserProfileId.value.isEmpty())
        }

    @Test
    fun `getReputation returns gateway result when isDebug`() =
        runTest {
            val score = ReputationScoreVO(totalScore = 42, fiveSystemScore = 3.5, ranking = 2)
            coEvery { apiGateway.getReputationScore("user-1") } returns Result.success(score)

            val result = createFacade(isDebug = true).getReputation("user-1")

            assertTrue(result.isSuccess)
            assertEquals(score, result.getOrNull())
            coVerify(exactly = 1) { apiGateway.getReputationScore("user-1") }
        }

    /** The API's dev-mode score is what debug asks for, so it wins over the snapshot when it answers. */
    @Test
    fun `getReputation prefers the gateway score over the snapshot when isDebug`() =
        runTest {
            val apiScore = ReputationScoreVO(totalScore = 42, fiveSystemScore = 3.5, ranking = 2)
            coEvery { apiGateway.getReputationScore("user-1") } returns Result.success(apiScore)
            val debugFacade = activatedWithSnapshot(isDebug = true, """{"user-1":{"totalScore":120,"fiveSystemScore":4.2,"ranking":5}}""")

            val result = debugFacade.getReputation("user-1")

            assertEquals(apiScore, result.getOrNull())
        }

    /** A failing API must not leave debug builds stuck on unknown: they answer as a release build does. */
    @Test
    fun `getReputation falls back to the snapshot score when the gateway fails and isDebug`() =
        runTest {
            coEvery { apiGateway.getReputationScore("user-1") } returns
                Result.failure(WebSocketRestApiException(HttpStatusCode.NotFound, "not found"))
            val debugFacade = activatedWithSnapshot(isDebug = true, """{"user-1":{"totalScore":120,"fiveSystemScore":4.2,"ranking":5}}""")

            val result = debugFacade.getReputation("user-1")

            assertEquals(ReputationScoreVO(totalScore = 120, fiveSystemScore = 4.2, ranking = 5), result.getOrNull())
            coVerify(exactly = 1) { apiGateway.getReputationScore("user-1") }
        }

    /**
     * A slow node must not outlast the callers: Sell and take give up after 10 seconds, which would
     * cancel the lookup before the snapshot fallback runs.
     */
    @Test
    fun `getReputation falls back to the snapshot before the callers give up when the gateway hangs in debug`() =
        runTest {
            coEvery { apiGateway.getReputationScore("user-1") } coAnswers { awaitCancellation() }
            val debugFacade = activatedWithSnapshot(isDebug = true, """{"user-1":{"totalScore":120,"fiveSystemScore":4.2,"ranking":5}}""")

            val result = withTimeoutOrNull(9_000) { debugFacade.getReputation("user-1") }

            assertEquals(ReputationScoreVO(totalScore = 120, fiveSystemScore = 4.2, ranking = 5), result?.getOrNull())
        }

    /** Absent from the snapshot answers as release does, so a loaded snapshot can resolve it to zero. */
    @Test
    fun `getReputation reports not found when the gateway fails in debug and the snapshot lacks the profile`() =
        runTest {
            coEvery { apiGateway.getReputationScore("user-1") } returns Result.failure(RuntimeException("timeout"))
            val debugFacade = activatedWithSnapshot(isDebug = true, """{"someone-else":{"totalScore":120,"fiveSystemScore":4.2,"ranking":5}}""")

            val result = debugFacade.getReputation("user-1")

            assertTrue(result.exceptionOrNull() is NoSuchElementException)
        }

    @Test
    fun `getReputation returns cached score when not debug`() =
        runTest {
            val observer = WebSocketEventObserver()
            coEvery { apiGateway.subscribeUserReputation() } returns observer

            facade.activate()
            advanceUntilIdle()

            observer.setEvent(reputationEvent("""{"user-1":{"totalScore":120,"fiveSystemScore":4.2,"ranking":5}}"""))
            advanceUntilIdle()

            val result = facade.getReputation("user-1")

            assertTrue(result.isSuccess)
            assertEquals(
                ReputationScoreVO(totalScore = 120, fiveSystemScore = 4.2, ranking = 5),
                result.getOrNull(),
            )
            coVerify(exactly = 0) { apiGateway.getReputationScore(any()) }
        }

    @Test
    fun `getReputation returns failure when not debug and user missing from cache`() =
        runTest {
            val result = facade.getReputation("missing-user")

            assertTrue(result.isFailure)
            coVerify(exactly = 0) { apiGateway.getReputationScore(any()) }
        }

    @Test
    fun `getProfileAge returns gateway result on success`() =
        runTest {
            coEvery { apiGateway.getProfileAge("user-1") } returns Result.success(1_700_000_000_000L)

            val result = facade.getProfileAge("user-1")

            assertTrue(result.isSuccess)
            assertEquals(1_700_000_000_000L, result.getOrNull())
            coVerify(exactly = 1) { apiGateway.getProfileAge("user-1") }
        }

    @Test
    fun `getProfileAge returns failure when gateway throws`() =
        runTest {
            coEvery { apiGateway.getProfileAge("user-1") } throws RuntimeException("network error")

            val result = facade.getProfileAge("user-1")

            assertTrue(result.isFailure)
        }

    private suspend fun TestScope.activatedWithSnapshot(
        isDebug: Boolean,
        payload: String,
    ): ClientReputationServiceFacade {
        val observer = WebSocketEventObserver()
        coEvery { apiGateway.subscribeUserReputation() } returns observer
        val activated = createFacade(isDebug)
        activated.activate()
        advanceUntilIdle()
        observer.setEvent(reputationEvent(payload))
        advanceUntilIdle()
        return activated
    }

    private fun reputationEvent(payload: String) =
        WebSocketEvent(
            topic = Topic.REPUTATION,
            subscriberId = "reputation-test",
            deferredPayload = payload,
            modificationType = ModificationType.REPLACE,
            sequenceNumber = 1,
        )
}
