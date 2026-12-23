package network.bisq.mobile.presentation.common.reputation

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import network.bisq.mobile.data.replicated.user.reputation.ReputationScoreVO
import network.bisq.mobile.data.service.reputation.ReputationServiceFacade
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class PeerReputationTest {
    private val scores = MutableStateFlow<Map<String, Long>>(emptyMap())
    private val facade: ReputationServiceFacade =
        mockk {
            every { scoreByUserProfileId } returns scores
        }

    @Test
    fun `a failed lookup is a known zero only when the snapshot lacks the profile`() =
        runTest {
            coEvery { facade.getReputation(PROFILE_ID) } returns Result.failure(NoSuchElementException())

            assertNull(facade.resolveReputation(PROFILE_ID))

            scores.value = mapOf("someone-else" to 500L)
            assertEquals(0L, facade.resolveReputation(PROFILE_ID)?.totalScore)

            scores.value = mapOf(PROFILE_ID to SCORE.totalScore)
            assertNull(facade.resolveReputation(PROFILE_ID))
        }

    @Test
    fun `a snapshot landing during the lookup resolves to the score and not to zero`() =
        runTest {
            coEvery { facade.getReputation(PROFILE_ID) } answers {
                // The cache is read before the snapshot is applied, the scores after it
                scores.value = mapOf(PROFILE_ID to SCORE.totalScore)
                Result.failure(NoSuchElementException())
            } andThen Result.success(SCORE)

            assertEquals(SCORE, facade.awaitReputation(PROFILE_ID))
        }

    @Test
    fun `a cancellation that ends only the lookup leaves the score unknown`() =
        runTest {
            // For example a request timeout: the caller is still active
            coEvery { facade.getReputation(PROFILE_ID) } throws CancellationException("request timed out")

            assertNull(facade.resolveReputation(PROFILE_ID))
        }

    @Test
    fun `the caller's own cancellation propagates`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            coEvery { facade.getReputation(PROFILE_ID) } coAnswers {
                gate.await()
                Result.success(SCORE)
            }
            var propagated = false
            val caller =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        facade.resolveReputation(PROFILE_ID)
                    } catch (e: CancellationException) {
                        propagated = true
                        throw e
                    }
                }

            caller.cancel()
            caller.join()

            assertTrue(propagated)
        }

    @Test
    fun `a known score is returned without waiting for the snapshot`() =
        runTest {
            val withoutSnapshot: ReputationServiceFacade = mockk()
            coEvery { withoutSnapshot.getReputation(PROFILE_ID) } returns Result.success(SCORE)

            assertEquals(SCORE, withoutSnapshot.awaitReputation(PROFILE_ID))
        }

    @Test
    fun `a score still unknown after the timeout is null`() =
        runTest {
            coEvery { facade.getReputation(PROFILE_ID) } returns Result.failure(NoSuchElementException())

            assertNull(facade.awaitReputation(PROFILE_ID))
        }

    /** A debug build's API call can fail too, and its dev-mode scores are never in the snapshot. */
    @Test
    fun `a failed lookup other than not found stays unknown`() =
        runTest {
            coEvery { facade.getReputation(PROFILE_ID) } returns Result.failure(IllegalStateException("request timed out"))
            scores.value = mapOf("someone-else" to 500L)

            assertNull(facade.resolveReputation(PROFILE_ID))
        }

    @Test
    fun `the timeout bounds a slow first lookup`() =
        runTest {
            coEvery { facade.getReputation(PROFILE_ID) } coAnswers {
                delay(30.seconds)
                Result.success(SCORE)
            }

            assertNull(facade.awaitReputation(PROFILE_ID, timeout = 10.seconds))
            assertEquals(10.seconds.inWholeMilliseconds, testScheduler.currentTime)
        }

    private companion object {
        const val PROFILE_ID = "profile"
        val SCORE = ReputationScoreVO(totalScore = 30_000L, fiveSystemScore = 5.0, ranking = 1)
    }
}
