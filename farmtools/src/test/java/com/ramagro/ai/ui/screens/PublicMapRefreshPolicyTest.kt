package com.ramagro.ai.ui.screens

import org.junit.Assert.*
import org.junit.Test

class PublicMapRefreshPolicyTest {
    @Test fun onlyVisibleConsentedPublicMapWithNetworkMayRequest() {
        assertTrue(PublicMapRefreshPolicy.mayRequest(true, true, true, true))
        assertFalse(PublicMapRefreshPolicy.mayRequest(false, true, true, true))
        assertFalse(PublicMapRefreshPolicy.mayRequest(true, false, true, true))
        assertFalse(PublicMapRefreshPolicy.mayRequest(true, true, false, true))
        assertFalse(PublicMapRefreshPolicy.mayRequest(true, true, true, false))
    }

    @Test fun refreshUsesBoundedElapsedAgeAndExplicitRetry() {
        val now = 5_000_000L
        assertTrue(PublicMapRefreshPolicy.needsLookup(null, now))
        assertFalse(PublicMapRefreshPolicy.needsLookup(now - 1, now))
        assertFalse(PublicMapRefreshPolicy.needsLookup(now - PublicMapRefreshPolicy.CHECK_INTERVAL_MS + 1, now))
        assertTrue(PublicMapRefreshPolicy.needsLookup(now - PublicMapRefreshPolicy.CHECK_INTERVAL_MS, now))
        assertTrue(PublicMapRefreshPolicy.needsLookup(now + 1, now))
        assertTrue(PublicMapRefreshPolicy.needsLookup(now - 1, now, explicitRefresh = true))
    }
}
