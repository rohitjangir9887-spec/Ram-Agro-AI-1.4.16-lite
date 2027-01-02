package me.rerere.rikkahub.ui.pages.setting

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
