package com.ramagro.ai

import org.junit.Assert.*
import org.junit.Test

class FarmHostSetupTest {
    @Test fun embeddedHostNeverRepeatsFarmOnboarding() {
        assertFalse(FarmHostSetup.shouldShowFarmOnboarding(true, false))
        assertFalse(FarmHostSetup.shouldShowFarmOnboarding(true, true))
        assertTrue(FarmHostSetup.shouldShowFarmOnboarding(false, false))
        assertFalse(FarmHostSetup.shouldShowFarmOnboarding(false, true))
    }
    @Test fun fullHostCannotEnterStandaloneSetupEvenWithoutLaunchExtra() {
        assertTrue(FarmHostSetup.embeddedLaunch(requested = false, hostInstalled = true))
        assertTrue(FarmHostSetup.embeddedLaunch(requested = true, hostInstalled = false))
        assertFalse(FarmHostSetup.embeddedLaunch(requested = false, hostInstalled = false))
        assertFalse(FarmHostSetup.shouldShowFarmOnboarding(
            FarmHostSetup.embeddedLaunch(requested = false, hostInstalled = true), false))
    }
    @Test fun hostLanguageAlwaysWinsForEmbeddedProfiles() {
        assertEquals("en", FarmHostSetup.initialFarmLanguage(true, false, "en", "hi"))
        assertEquals("en", FarmHostSetup.initialFarmLanguage(true, true, "en", "hi"))
        assertEquals("hi", FarmHostSetup.initialFarmLanguage(true, true, "hi", "en"))
        assertEquals("en", FarmHostSetup.initialFarmLanguage(true, true, null, "en"))
        assertEquals("hi", FarmHostSetup.initialFarmLanguage(false, true, "en", "hi"))
        assertEquals("hi", FarmHostSetup.initialFarmLanguage(true, false, "invalid", "hi"))
        assertEquals("hi", FarmHostSetup.initialFarmLanguage(false, false, "en", "hi"))
        assertNull(FarmHostSetup.validLanguage("invalid"))
    }
}
