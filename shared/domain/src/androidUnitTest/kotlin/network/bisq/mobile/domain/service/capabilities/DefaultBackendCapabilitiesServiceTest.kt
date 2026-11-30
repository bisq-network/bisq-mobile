package network.bisq.mobile.domain.service.capabilities

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import network.bisq.mobile.data.replicated.config.TradeAmountLimitsVO
import network.bisq.mobile.data.service.config.ConfigServiceFacade
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultBackendCapabilitiesServiceTest {
    private val featuresFlow = MutableStateFlow<Set<String>>(emptySet())
    private val configServiceFacade =
        object : ConfigServiceFacade {
            override val tradeAmountLimits: StateFlow<TradeAmountLimitsVO> = MutableStateFlow(TradeAmountLimitsVO.DEFAULT)
            override val supportedFeatures: StateFlow<Set<String>> = featuresFlow

            override suspend fun activate() = Unit

            override suspend fun deactivate() = Unit
        }

    private fun service() = DefaultBackendCapabilitiesService(configServiceFacade, UnconfinedTestDispatcher())

    @Test
    fun `publishes the advertised feature keys`() =
        runTest {
            featuresFlow.value = setOf("some-feature")

            assertEquals(setOf("some-feature"), service().capabilities.value.supportedFeatures)
        }

    @Test
    fun `empty set reports nothing supported`() =
        runTest {
            featuresFlow.value = emptySet()

            assertEquals(BackendCapabilities.UNAVAILABLE, service().capabilities.value)
        }

    @Test
    fun `reacts to feature changes`() =
        runTest {
            val service = service()
            assertEquals(emptySet(), service.capabilities.value.supportedFeatures)

            featuresFlow.value = setOf("some-feature")

            assertEquals(setOf("some-feature"), service.capabilities.value.supportedFeatures)
        }
}
