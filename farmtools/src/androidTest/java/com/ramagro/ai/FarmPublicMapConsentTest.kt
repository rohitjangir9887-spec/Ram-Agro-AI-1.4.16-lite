package com.ramagro.ai

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FarmPublicMapConsentTest {
    @Test fun malformedLegacyMapConsentNeverCrashesOrGrantsAccess() {
        // Instrumented test environment; only this dedicated consent key is changed.
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = ctx.getSharedPreferences("ramagro_public_map", Context.MODE_PRIVATE)
        val key = "osm_public_viewport_enabled_v1"
        try {
            assertTrue(prefs.edit().remove(key).commit())
            assertFalse(FarmPublicMapConsent.enabled(ctx))
            assertTrue(prefs.edit().putString(key, "true").commit())
            assertFalse(FarmPublicMapConsent.enabled(ctx))
            assertTrue(prefs.edit().putInt(key, 1).commit())
            assertFalse(FarmPublicMapConsent.enabled(ctx))
            FarmPublicMapConsent.setEnabled(ctx, true)
            assertTrue(FarmPublicMapConsent.enabled(ctx))
            FarmPublicMapConsent.setEnabled(ctx, false)
            assertFalse(FarmPublicMapConsent.enabled(ctx))
        } finally {
            prefs.edit().remove(key).commit()
        }
    }
}
