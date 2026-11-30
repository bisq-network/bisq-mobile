package network.bisq.mobile.domain.service.capabilities

import kotlinx.coroutines.flow.StateFlow

/**
 * Typed feature-gating surface. Backed by the features the trusted node advertises in the connect
 * handshake (`GET /info`), which [network.bisq.mobile.data.service.config.ConfigServiceFacade]
 * publishes and caches per node version. A node that does not advertise a feature reports it
 * unsupported (fail closed).
 *
 * ## Gating a feature
 * 1. Add an entry to [Feature] matching bisq2's `ApiFeature`, with its `baselineSince`.
 * 2. Gate the UI entry point on `isSupported(Feature.X)`, collected rather than read once.
 * 3. Gate the facade's `activate()` with `capabilities.first { it.isSupported(Feature.X) }` before
 *    subscribing. On Bisq Connect facades activate while the handshake is still in flight, so a
 *    one-off read would latch "unsupported" for the session.
 *
 * Nothing further down knows about the gate, and there are no version checks.
 */
interface BackendCapabilitiesService {
    val capabilities: StateFlow<BackendCapabilities>
}
