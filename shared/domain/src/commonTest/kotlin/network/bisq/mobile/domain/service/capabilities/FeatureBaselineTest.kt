package network.bisq.mobile.domain.service.capabilities

import network.bisq.mobile.client.shared.BuildConfig
import network.bisq.mobile.domain.utils.SemanticVersion
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Keeps capability gates temporary. Connect refuses nodes older than `bisq-api`, so once that
 * minimum reaches a feature's [Feature.baselineSince] every reachable node has it and its gates can
 * no longer fire: the PR bumping `bisq-api` has to delete the entry and its gates.
 */
class FeatureBaselineTest {
    @Test
    fun `no feature is baselined at the minimum supported api version`() {
        val minApiVersion = SemanticVersion.from(BuildConfig.BISQ_API_VERSION)
        val baselined = Feature.entries.filter { SemanticVersion.from(it.baselineSince) <= minApiVersion }
        assertTrue(
            baselined.isEmpty(),
            "bisq-api $minApiVersion has reached baselineSince for $baselined: delete these Feature entries and their gates",
        )
    }
}
