package network.bisq.mobile.presentation.common.test_utils

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import network.bisq.mobile.data.replicated.user.reputation.ReputationScoreVO
import network.bisq.mobile.data.service.reputation.ReputationServiceFacade

/**
 * A relaxed [ReputationServiceFacade] that answers every lookup with [score], or as not known yet
 * when it is null (a failed lookup and no snapshot). A plain relaxed mock cannot stand in here: its
 * `Result` from `getReputation` holds no score and fails when read.
 */
fun testReputationServiceFacade(score: ReputationScoreVO? = null): ReputationServiceFacade =
    mockk(relaxed = true) {
        coEvery { getReputation(any()) } returns
            if (score != null) Result.success(score) else Result.failure(NoSuchElementException("not loaded yet"))
        every { scoreByUserProfileId } returns MutableStateFlow(emptyMap())
    }
