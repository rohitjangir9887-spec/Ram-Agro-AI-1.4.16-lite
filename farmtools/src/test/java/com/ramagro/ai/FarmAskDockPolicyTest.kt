package com.ramagro.ai

import com.ramagro.ai.ui.screens.farmAskDockLabel
import com.ramagro.ai.ui.screens.shouldShowFarmAskDock
import org.junit.Assert.*
import org.junit.Test

class FarmAskDockPolicyTest {
    @Test fun dockOnlyAppearsOnSupportedPagesWithHostAndWithoutKeyboard() {
        assertTrue(shouldShowFarmAskDock("farms", true, true))
        assertTrue(shouldShowFarmAskDock("weather", true, true))
        assertTrue(shouldShowFarmAskDock("reports", true, true))
        for (route in listOf("home", "scanner", "report", "profile", "services", "unknown")) {
            assertFalse(shouldShowFarmAskDock(route, true, true))
        }
        assertFalse(shouldShowFarmAskDock("farms", false, true))
        assertFalse(shouldShowFarmAskDock("weather", true, false))
    }

    @Test fun localizedLabelsOnlyUsePublicRouteNotPrivateRecordValues() {
        assertEquals("Ask about this farm…", farmAskDockLabel("farms", true))
        assertEquals("इस खेत के बारे में पूछें…", farmAskDockLabel("farms", false))
        assertEquals("मौसम के बारे में पूछें…", farmAskDockLabel("weather", false))
        assertEquals("Ask Ram Agro AI…", farmAskDockLabel("Private Farmer Name", true))
    }
}
