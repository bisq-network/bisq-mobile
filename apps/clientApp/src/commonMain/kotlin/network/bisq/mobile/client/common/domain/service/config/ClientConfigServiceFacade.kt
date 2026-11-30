package network.bisq.mobile.client.common.domain.service.config

import io.ktor.http.HttpStatusCode
import io.ktor.http.parseUrl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import network.bisq.mobile.client.common.domain.sensitive_settings.SensitiveSettingsRepository
import network.bisq.mobile.client.common.domain.websocket.WebSocketClientService
import network.bisq.mobile.client.common.domain.websocket.api_proxy.WebSocketRestApiException
import network.bisq.mobile.data.replicated.config.TradeAmountLimitsVO
import network.bisq.mobile.data.service.ServiceFacade
import network.bisq.mobile.data.service.config.ConfigServiceFacade
import network.bisq.mobile.domain.utils.resultCatching

/**
 * Client implementation of [ConfigServiceFacade].
 *
 * Static config (trade-amount limits + the supported features) changes only with the trusted node's
 * version, so we cache it on disk keyed by (node host, node version) and follow a
 * stale-while-revalidate flow on [activate]:
 *  1. surface the cached trade-amount limits immediately for fast render (features stay empty: they
 *     fail closed until the handshake confirms them);
 *  2. wait for the connect handshake ([WebSocketClientService.nodeInfo]), which carries the node's
 *     version and features; the features are published right away;
 *  3. if the version and the features match the cache we skip the limits fetch;
 *  4. otherwise fetch, emit, and re-persist tagged with the new version.
 *
 * Containerised nodes report a per-image `imageVersion` that advances with every image release even
 * when the core api version does not, so it is the freshness key when present; other nodes only have
 * the api version.
 *
 * A completed (re-)pairing bypasses the version check: the node behind the same host and api version
 * may have been updated in place with a different feature manifest, so pairing drops the cache and
 * revalidates. Pairing is detected as a change of the server-issued client id, which every pairing
 * renews — including a re-pair with the same node.
 *
 * The features are definitive once the handshake lands; a feature the node does not list is absent,
 * hence hidden. For the trade-amount limits a genuine 404 is definitive and falls back to
 * [TradeAmountLimitsVO.DEFAULT] (still usable), while a transient failure keeps the last good value and
 * retries on the next bootstrap; we only persist a version's entry once the limits are definitive.
 */
class ClientConfigServiceFacade(
    private val configApiGateway: ConfigApiGateway,
    private val webSocketClientService: WebSocketClientService,
    private val sensitiveSettingsRepository: SensitiveSettingsRepository,
    private val configCacheRepository: ConfigCacheRepository,
) : ServiceFacade(),
    ConfigServiceFacade {
    private val _tradeAmountLimits = MutableStateFlow(TradeAmountLimitsVO.DEFAULT)
    override val tradeAmountLimits: StateFlow<TradeAmountLimitsVO> = _tradeAmountLimits.asStateFlow()

    private val _supportedFeatures = MutableStateFlow(emptySet<String>())
    override val supportedFeatures: StateFlow<Set<String>> = _supportedFeatures.asStateFlow()

    override suspend fun activate() {
        super<ServiceFacade>.activate()
        serviceScope.launch {
            // First emission is startup: load with the cache honored. Every later change of the
            // client id is a completed (re-)pairing: drop the cache so the config is refetched
            // even when host and api version are unchanged. collectLatest also cancels a load
            // stranded by the pairing flow's connection churn once the new pairing lands.
            var startedUp = false
            sensitiveSettingsRepository.data
                .map { it.clientId }
                .distinctUntilChanged()
                .collectLatest {
                    if (startedUp) {
                        resultCatching { configCacheRepository.clear() }
                    }
                    startedUp = true
                    loadConfig()
                }
        }
    }

    // Back to the startup values; the disk cache is keyed by node, so it stays
    override suspend fun clearState() {
        _tradeAmountLimits.value = TradeAmountLimitsVO.DEFAULT
        _supportedFeatures.value = emptySet()
    }

    private suspend fun loadConfig() {
        // A reload is a (re-)pairing: the previous handshake's features must not outlive it.
        _supportedFeatures.value = emptySet()
        val hostHash = parseUrl(sensitiveSettingsRepository.fetch().bisqApiUrl)?.host?.let { hashTrustedNodeHost(it) }

        val cached = resultCatching { configCacheRepository.get() }.getOrNull()
        // A cache from a different node is invalid: drop it from disk and don't serve it, so we never
        // show one node's config against another.
        val validCached = cached?.takeIf { it.trustedNodeHostHash == hostHash }
        if (cached != null && validCached == null) {
            log.d { "Config: cached entry belongs to a different node; invalidating" }
            resultCatching { configCacheRepository.clear() }
        }
        // Stale-while-revalidate: show the current node's last good values instantly.
        // Features are not served from the cache: they fail closed until this node's handshake confirms them.
        validCached?.let { _tradeAmountLimits.value = it.tradeAmountLimits }

        // Suspends until the current client has connected; the cached values (or defaults) stay in place
        // meanwhile. A re-pair cancels the wait through collectLatest.
        log.d { "Config: waiting for the connect handshake" }
        val info = webSocketClientService.nodeInfo.filterNotNull().first()
        // Only a node rejected as incompatible (older than `/info`) has no features; it gets none.
        val features = info.features?.toSet() ?: emptySet()
        _supportedFeatures.value = features

        // Features that differ from the cache mean the node changed under the same version key, so the
        // cached limits are not trusted either.
        val version = info.imageVersion ?: info.version
        if (validCached != null && validCached.apiVersion == version && features == validCached.supportedFeatures) {
            log.d { "Config: cache hit for $version; skipping fetch" }
            return
        }

        val limits = resolveLimits(configApiGateway.getTradeAmountLimits())
        _tradeAmountLimits.value = limits.value

        // Only persist definitive limits — a transient failure must not cache a wrong value for the
        // version (it would suppress the retry).
        if (hostHash != null && limits.definitive) {
            resultCatching { configCacheRepository.set(ConfigCacheEntry(hostHash, version, limits.value, features)) }
        }
    }

    private fun resolveLimits(result: Result<TradeAmountLimitsVO>): Resolved<TradeAmountLimitsVO> =
        result.fold(
            onSuccess = { Resolved(it, definitive = true) },
            onFailure = { e ->
                if (e.isEndpointAbsent()) {
                    Resolved(TradeAmountLimitsVO.DEFAULT, definitive = true)
                } else {
                    log.d(e) { "Config: transient trade-amount-limits failure; will retry next bootstrap" }
                    Resolved(_tradeAmountLimits.value, definitive = false)
                }
            },
        )

    private fun Throwable.isEndpointAbsent(): Boolean = this is WebSocketRestApiException && httpStatusCode == HttpStatusCode.NotFound

    private data class Resolved<T>(
        val value: T,
        val definitive: Boolean,
    )
}
