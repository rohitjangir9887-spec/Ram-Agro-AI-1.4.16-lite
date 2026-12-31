package com.ramagro.ai
import org.junit.Assert.*
import org.junit.Test

class FarmSharedWeatherPolicyTest {
    @Test fun onlyExactlyMatchingPreviouslySelectedPublicTownCanReuse() {
        assertTrue(FarmSharedWeatherPolicy.canReuse("12345", "12345"))
        assertFalse(FarmSharedWeatherPolicy.canReuse("12345", "54321"))
        assertFalse(FarmSharedWeatherPolicy.canReuse(null, "12345"))
        assertFalse(FarmSharedWeatherPolicy.canReuse("12345", null))
        assertFalse(FarmSharedWeatherPolicy.canReuse("", ""))
    }
    @Test fun automaticRefreshRequiresMatchingConsentAndOfflineAlwaysWins() {
        assertTrue(FarmSharedWeatherPolicy.canAutoLoad("12345", "12345", FarmForecastDecision.Unspecified))
        assertFalse(FarmSharedWeatherPolicy.canAutoLoad("12345", "54321", FarmForecastDecision.Unspecified))
        assertFalse(FarmSharedWeatherPolicy.canAutoLoad(null, "12345", FarmForecastDecision.Unspecified))
        assertFalse(FarmSharedWeatherPolicy.canAutoLoad("12345", "12345", FarmForecastDecision.Offline))
        assertTrue(FarmSharedWeatherPolicy.canAutoLoad(null, "12345", FarmForecastDecision.Allowed))
        assertFalse(FarmSharedWeatherPolicy.canAutoLoad(null, null, FarmForecastDecision.Allowed))
        assertFalse(FarmSharedWeatherPolicy.canAutoLoad("12345", "", FarmForecastDecision.Allowed))
    }
}
