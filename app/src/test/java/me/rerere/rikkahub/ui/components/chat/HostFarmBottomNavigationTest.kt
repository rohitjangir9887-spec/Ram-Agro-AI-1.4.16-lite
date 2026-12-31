package me.rerere.rikkahub.ui.components.chat

import com.ramagro.ai.FarmEntry
import org.junit.Assert.*
import org.junit.Test

class HostFarmBottomNavigationTest {
    @Test fun homeDoesNotLaunchSecondActivityAndOtherTabsHaveExactTypedTargets() {
        assertEquals(listOf("Home", "Reports", "Scan", "Tools", "Profile"), HostFarmNavItem.entries.map { it.name })
        assertNull(HostFarmNavItem.Home.entry)
        assertEquals(FarmEntry.SavedRecords, HostFarmNavItem.Reports.entry)
        assertEquals(FarmEntry.CropObservation, HostFarmNavItem.Scan.entry)
        assertEquals(FarmEntry.Tools, HostFarmNavItem.Tools.entry)
        assertEquals(FarmEntry.Profile, HostFarmNavItem.Profile.entry)
    }
}
