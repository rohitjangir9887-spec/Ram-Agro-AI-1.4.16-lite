package com.ramagro.ai.ui.screens

import org.junit.Assert.*
import org.junit.Test
import java.net.URI
import com.ramagro.ai.data.seed.AgriData

class FarmSchemeGuideTest {
    @Test fun referenceAgeUsesReviewedDateAndRejectsInvalidOrFutureDates() {
        val today = java.time.LocalDate.of(2026, 12, 31)
        assertEquals(1L, schemeReferenceAgeDays("2026-12-30", today))
        assertEquals(0L, schemeReferenceAgeDays("2026-12-31", today))
        assertNull(schemeReferenceAgeDays("2027-01-01", today))
        assertNull(schemeReferenceAgeDays("unknown", today))
    }

    @Test fun discoveryAndRegistrationLinksAreFixedPublicOfficialDestinations() {
        val en = URI(officialFarmSchemeCatalog(true))
        val hi = URI(officialFarmSchemeCatalog(false))
        assertEquals("/search/category/Agriculture,Rural & Environment", en.path)
        assertEquals("/hi/search/category/Agriculture,Rural & Environment", hi.path)
        val state = URI(RAJASTHAN_SCHEME_CATALOG)
        assertEquals("/search/state/Rajasthan", state.path)
        listOf(en, hi, state).forEach {
            assertEquals("https", it.scheme)
            assertEquals("www.myscheme.gov.in", it.host)
            assertNull(it.query)
            assertNull(it.fragment)
        }
        val registration = URI(PM_KISAN_REGISTRATION)
        assertEquals("https", registration.scheme)
        assertEquals("pmkisan.gov.in", registration.host)
        assertEquals("/RegistrationFormupdated.aspx", registration.path)
        assertNull(registration.query)
    }

    @Test fun officialSchemeButtonsPassTheActualBrowserAllowlist() {
        val destinations = listOf(
            officialFarmSchemeCatalog(true), officialFarmSchemeCatalog(false),
            officialRajasthanSchemeCatalog(true), officialRajasthanSchemeCatalog(false),
            PM_KISAN_REGISTRATION, RAJ_KISAN_NEWS, RAJ_KISAN_APPLICATION_STATUS,
        ) + AgriData.OFFLINE_SCHEMES.map { requireNotNull(farmSchemeGuide(it.id, true)).url }
        for (url in destinations) {
            assertTrue("Official button is blocked: $url", com.ramagro.ai.util.IntentHelper.isAllowedReferenceUrl(url))
            assertFalse(com.ramagro.ai.util.IntentHelper.isAllowedReferenceUrl(url + "?farmer=123"))
            assertFalse(com.ramagro.ai.util.IntentHelper.isAllowedReferenceUrl(url + "#private"))
            assertEquals("https", URI(url).scheme)
        }
        assertFalse(com.ramagro.ai.util.IntentHelper.isAllowedReferenceUrl("https://pmkisan.gov.in.evil.test/RegistrationFormupdated.aspx"))
        assertFalse(com.ramagro.ai.util.IntentHelper.isAllowedReferenceUrl("https://rajkisan.rajasthan.gov.in/unknown"))
    }

    @Test fun everyBundledSchemeHasBilingualOfficialGuide() {
        val allowed = setOf("pmkisan.gov.in", "pmfby.gov.in", "rules.myscheme.gov.in", "soilhealth.dac.gov.in", "rajkisan.rajasthan.gov.in")
        for (scheme in AgriData.OFFLINE_SCHEMES) {
            val en = requireNotNull(farmSchemeGuide(scheme.id, true))
            val hi = requireNotNull(farmSchemeGuide(scheme.id, false))
            assertEquals(en.url, hi.url)
            assertEquals("https", URI(en.url).scheme)
            assertTrue(URI(en.url).host in allowed)
            assertTrue(en.purpose.isNotBlank() && en.check.isNotBlank() && en.action.isNotBlank())
            assertNotEquals(en.purpose, hi.purpose)
        }
        assertNull(farmSchemeGuide("unknown", true))
    }
    @Test fun unknownApplicationWindowsAreNeverAdvertisedAsOpenOrExpired() {
        val records = AgriData.OFFLINE_SCHEMES.map { requireNotNull(farmSchemeGuide(it.id, true)) }
        assertTrue(records.all { it.applicationStart == null && it.applicationEnd == null })
        assertTrue(records.all { it.referenceCheckedOn == "2026-12-30" })
        assertTrue(records.all { SchemeApplicationFilter.ALL.accepts(it.applicationStatus) })
        assertTrue(records.all { SchemeApplicationFilter.CHECK_PORTAL.accepts(it.applicationStatus) })
        assertFalse(records.any { SchemeApplicationFilter.OPEN_VERIFIED.accepts(it.applicationStatus) })
        assertFalse(records.any { SchemeApplicationFilter.CLOSED_VERIFIED.accepts(it.applicationStatus) })
    }
}
