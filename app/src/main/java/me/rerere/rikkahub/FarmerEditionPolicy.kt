package me.rerere.rikkahub

/** Stable farmer build must not expose cross-app/system-assistant legacy capabilities.
 * Dev retains them for explicit development and migration tests; data is not rewritten. */
internal object FarmerEditionPolicy {
    fun allowsLegacyIntegration(flavor: String): Boolean = flavor != "stable"
    val legacyIntegrationEnabled: Boolean get() = allowsLegacyIntegration(BuildConfig.FLAVOR)
}
