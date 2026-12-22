package network.bisq.mobile.presentation.common.reputation

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import network.bisq.mobile.data.replicated.user.reputation.ReputationScoreVO
import network.bisq.mobile.data.service.reputation.ReputationServiceFacade
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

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

    private companion object {
        const val PROFILE_ID = "profile"
        val SCORE = ReputationScoreVO(totalScore = 30_000L, fiveSystemScore = 5.0, ranking = 1)
    }
}
