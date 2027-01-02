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
    @Test fun independentlySelectedNativeTownIsNotOverwrittenByChangingHost() {
        assertFalse(FarmSharedWeatherPolicy.canInheritHostTown("B", "A", null))
        assertFalse(FarmSharedWeatherPolicy.canInheritHostTown("C", "A", null))
        // Even a coincidentally equal native and host town does not acquire shared ownership.
        assertFalse(FarmSharedWeatherPolicy.canInheritHostTown("A", "A", null))
        // Recover conservatively if an old version recorded a host ID without selecting it.
        assertFalse(FarmSharedWeatherPolicy.canInheritHostTown("C", "A", "B"))
    }
    @Test fun inheritedNativeTownCanFollowNewHostAfterTemporaryForget() {
        assertTrue(FarmSharedWeatherPolicy.canInheritHostTown("A", null, null))
        assertFalse(FarmSharedWeatherPolicy.canInheritHostTown(null, "A", "A"))
        assertTrue(FarmSharedWeatherPolicy.canInheritHostTown("B", "A", "A"))
    }
    @Test fun forgetOnlyRemovesActuallyInheritedAreaAndPreservesIndependentSelection() {
        assertTrue(FarmSharedWeatherPolicy.shouldClearInheritedTown(null, "A", "A"))
        assertFalse(FarmSharedWeatherPolicy.shouldClearInheritedTown("B", "A", "A"))
        assertFalse(FarmSharedWeatherPolicy.shouldClearInheritedTown(null, "A", null))
        assertFalse(FarmSharedWeatherPolicy.shouldClearInheritedTown(null, "B", "A"))
        assertFalse(FarmSharedWeatherPolicy.shouldClearInheritedTown(null, null, "A"))
    }
    @Test fun laterExplicitNativeChoiceDoesNotFollowHost() {
        assertFalse(FarmSharedWeatherPolicy.canInheritHostTown("B", "C", null))
        assertFalse(FarmSharedWeatherPolicy.canInheritHostTown("B", "A", null)) // explicit reselect of same town
        assertFalse(FarmSharedWeatherPolicy.canInheritHostTown("B", "C", "A")) // stale old marker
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
