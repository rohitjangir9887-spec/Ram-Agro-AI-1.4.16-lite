package com.ramagro.ai.ui.screens

/**
 * Only re-evaluate visible, explicitly enabled public tiles while foregrounded.
 * A re-evaluation uses normal HTTP caching (no bypass or offline-area prefetch).
 */
internal object PublicMapRefreshPolicy {
    const val CHECK_INTERVAL_MS = 30 * 60_000L

    fun mayRequest(optedIn: Boolean, publicMode: Boolean, visible: Boolean, networkValidated: Boolean): Boolean =
        optedIn && publicMode && visible && networkValidated

    fun needsLookup(loadedAt: Long?, now: Long, explicitRefresh: Boolean = false): Boolean =
        explicitRefresh || loadedAt == null || now < loadedAt || now - loadedAt >= CHECK_INTERVAL_MS
}
