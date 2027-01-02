package me.rerere.rikkahub.ui.pages.setting

import me.rerere.ai.provider.NvidiaAttemptEntry
import me.rerere.ai.provider.NvidiaAttemptOutcome
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.ProviderProxy
import kotlin.uuid.Uuid
import me.rerere.ai.provider.isNvidiaNim
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.liteAutomaticProvider
import kotlin.math.ceil
import me.rerere.rikkahub.service.nvidia.ProbeScan
import me.rerere.rikkahub.service.nvidia.ProbeStatus

/**
 * An address supplied by the trusted release build is an entry point, not an
 * authentication assertion. The Android app stores no owner identity or MFA
 * proof. Accept only strict public-domain HTTPS /admin/ addresses; reject
 * credentials, tokens, ports, redirects encoded in URLs, IPs and local hosts.
 */
internal object OwnerDashboardPolicy {
    private const val PREFIX = "https://"
    private const val PATH = "/admin/"
    private val hostLabel = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")
    private val publicSuffix = Regex("[a-z]{2,63}")
    private val disallowedSuffixes = setOf(
        "localhost", "local", "internal", "lan", "home", "arpa", "test", "example", "invalid", "onion",
        "corp", "intranet", "localdomain",
    )

    fun approvedUrl(configured: String): String? {
        if (!configured.startsWith(PREFIX) || !configured.endsWith(PATH)) return null
        val host = configured.removePrefix(PREFIX).removeSuffix(PATH)
        if (host.length !in 1..253) return null
        val labels = host.split('.')
        val suffix = labels.last()
        if (labels.size < 2 || !publicSuffix.matches(suffix) || suffix in disallowedSuffixes) return null
        if (labels.any { !hostLabel.matches(it) }) return null
        // Reject ambiguous local/test host labels even under a syntactically public suffix.
        if (labels.first() in disallowedSuffixes) return null
        return configured
    }

    fun host(configured: String): String? =
        approvedUrl(configured)?.removePrefix(PREFIX)?.removeSuffix(PATH)
}

/** The same single management route used by the farmer connection page. Legacy IDs
 * remain stored for migration only. An inactive NVIDIA account can be recovered when Auto is absent. */
internal fun preferredNvidiaManagementProvider(settings: Settings): ProviderSetting.OpenAI? =
    settings.liteAutomaticProvider() ?: settings.providers.filterIsInstance<ProviderSetting.OpenAI>()
        .firstOrNull { it.isNvidiaNim() && it.subscriptionAccount == null }

/** Preserve provider identity and endpoint even if a stale editor callback reaches this screen. */
internal fun isAllowedNvidiaConnectionEdit(current: ProviderSetting, proposed: ProviderSetting): Boolean =
    current is ProviderSetting.OpenAI && proposed is ProviderSetting.OpenAI &&
        current.id == proposed.id && current.isNvidiaNim() && proposed.isNvidiaNim() &&
        current.subscriptionAccount == null && proposed.subscriptionAccount == null &&
        current.baseUrl == proposed.baseUrl && current.chatCompletionsPath == proposed.chatCompletionsPath &&
        current.useResponseApi == proposed.useResponseApi &&
        proposed.proxy == ProviderProxy.None &&
        (proposed.models + proposed.nvidiaAutoCandidates).all { model ->
            model.providerOverwrite == null && model.customHeaders.isEmpty() && model.customBodies.isEmpty()
        }

/** Validate a draft against the currently selected account, not only the route ID. */
internal fun allowedPendingNvidiaManagementEdit(settings: Settings, pending: ProviderSetting?): ProviderSetting? {
    val current = preferredNvidiaManagementProvider(settings) ?: return null
    return pending?.takeIf { isAllowedNvidiaConnectionEdit(current, it) }
}

internal data class OwnerObservedLatency(val samples: Int, val averageMs: Long, val p95Ms: Long)

/** Full successful attempt durations only; never claim first-token or image-retrieval latency.
 * History is bounded by the existing ledger; cancellations and malformed clock intervals are not samples. */
internal fun ownerObservedLatency(entries: List<NvidiaAttemptEntry>): OwnerObservedLatency? {
    val samples = entries.filter { it.outcome == NvidiaAttemptOutcome.SUCCEEDED &&
        it.startedAt >= 0 && it.finishedAt >= it.startedAt }
        .map { it.finishedAt - it.startedAt }.sorted()
    if (samples.isEmpty()) return null
    return OwnerObservedLatency(samples.size, samples.average().toLong(),
        samples[(ceil(samples.size * .95).toInt() - 1).coerceAtLeast(0)])
}

/** Only report aggregate probe progress and account status; no model IDs or inferred success. */
internal enum class FarmerConnectionPhase {
    NOT_CHECKED, DISCOVERING, RUNNING, AUTH_DENIED, RATE_LIMITED, CANCELLED, DISCOVERY_FAILED, FINISHED,
}

internal data class FarmerConnectionSummary(val phase: FarmerConnectionPhase, val completed: Int = 0, val total: Int = 0)

internal fun farmerConnectionSummary(scan: ProbeScan<*>?): FarmerConnectionSummary {
    if (scan == null) return FarmerConnectionSummary(FarmerConnectionPhase.NOT_CHECKED)
    val phase = when {
        scan.running && scan.discovering -> FarmerConnectionPhase.DISCOVERING
        scan.running -> FarmerConnectionPhase.RUNNING
        scan.cancelled -> FarmerConnectionPhase.CANCELLED
        scan.stopReason == ProbeStatus.AUTH_ERROR || scan.discoveryStatus == ProbeStatus.AUTH_ERROR ->
            FarmerConnectionPhase.AUTH_DENIED
        scan.stopReason == ProbeStatus.RATE_LIMITED || scan.discoveryStatus == ProbeStatus.RATE_LIMITED ->
            FarmerConnectionPhase.RATE_LIMITED
        scan.discoveryFailed -> FarmerConnectionPhase.DISCOVERY_FAILED
        else -> FarmerConnectionPhase.FINISHED
    }
    return FarmerConnectionSummary(phase, scan.completed, scan.rows.size)
}

/** A repair is explicit, id-bound and preserves all model identities, account credentials and other settings.
 * Only this account's incompatible transport overrides are cleared. */
internal fun needsNvidiaTransportRepair(provider: ProviderSetting): Boolean =
    provider is ProviderSetting.OpenAI && provider.isNvidiaNim() && (
        provider.baseUrl != "https://integrate.api.nvidia.com/v1" ||
        provider.chatCompletionsPath != "/chat/completions" || provider.useResponseApi ||
        provider.proxy != ProviderProxy.None ||
        (provider.models + provider.nvidiaAutoCandidates).any { model ->
            model.providerOverwrite != null || model.customHeaders.isNotEmpty() || model.customBodies.isNotEmpty()
        })

internal fun repairPreferredNvidiaTransport(settings: Settings, id: Uuid): Settings? {
    val provider = preferredNvidiaManagementProvider(settings)?.takeIf { it.id == id } ?: return null
    if (!needsNvidiaTransportRepair(provider)) return settings
    fun clean(model: me.rerere.ai.provider.Model) =
        model.copy(providerOverwrite = null, customHeaders = emptyList(), customBodies = emptyList())
    val repaired = provider.copy(
        baseUrl = "https://integrate.api.nvidia.com/v1",
        chatCompletionsPath = "/chat/completions",
        useResponseApi = false,
        proxy = ProviderProxy.None,
        models = provider.models.map(::clean),
        nvidiaAutoCandidates = provider.nvidiaAutoCandidates.map(::clean),
    ).also { it.resolvedApiKeyPool = provider.resolvedApiKeyPool }
    return settings.copy(providers = settings.providers.map { if (it.id == id) repaired else it })
}
