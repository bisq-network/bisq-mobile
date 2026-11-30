package network.bisq.mobile.domain.service.capabilities

/**
 * Recent bisq2 API features the app gates on. Each [key] MUST match a key in bisq2's `ApiFeature`
 * enum, which the node advertises in the connect handshake (`GET /info`). A node that does not
 * advertise a feature does not have it (fail closed).
 *
 * Add an entry only for a feature that some node passing the API version check may lack. Set
 * [baselineSince] to the first bisq2 api version where every node has it: once the `bisq-api`
 * minimum reaches that version the entry is dead, and `FeatureBaselineTest` fails until the entry
 * and its gates are deleted.
 *
 * A gate lives in two places only: the UI entry point hides the feature, and the facade's
 * `activate()` subscribes only once the feature is advertised. Gateways, mappers, repositories and
 * presenters below them stay unaware of capabilities. See `docs/architecture.md` § Feature
 * availability services.
 */
enum class Feature(
    val key: String,
    val baselineSince: String,
)
