package network.bisq.mobile.domain.service.capabilities

/**
 * Snapshot of the feature set the trusted node advertises (see [BackendCapabilitiesService]). A
 * feature the node does not advertise is unsupported, so gating fails closed — better to hide a
 * feature than render a broken screen against an older node.
 */
data class BackendCapabilities(
    val supportedFeatures: Set<String> = emptySet(),
) {
    fun isSupported(feature: Feature): Boolean = feature.key in supportedFeatures

    companion object {
        val UNAVAILABLE = BackendCapabilities()
    }
}
