package com.ramagro.ai

import org.junit.Test
import org.junit.Assert.*

class FarmDestinationsTest {
    @Test fun newScannerEntriesDoNotReusePriorGallerySelection() {
        val selected = FarmScannerEntry("pest", "content://fixture/photo")
        assertEquals(selected, farmScannerEntryForNavigation("home", "scanner", selected))
        for (route in listOf("home", "services", "search", "reports", "profile", "report")) {
            assertEquals(FarmScannerEntry(), farmScannerEntryForNavigation(route, "scanner"))
        }
        assertNull(farmScannerEntryForNavigation("scanner", "scanner"))
        assertNull(farmScannerEntryForNavigation("home", "services", selected))
    }

    @Test fun abandonedHomePhotoCannotBeAcceptedOnLaterHomeVisit() {
        val waiting = FarmHomePhotoRequest.AWAITING_RESULT
        assertTrue(waiting.accepts("home"))
        assertFalse(waiting.accepts("services"))
        val abandoned = waiting.afterRouteChange("services")
        assertEquals(FarmHomePhotoRequest.IGNORE_RESULT, abandoned)
        assertFalse(abandoned.afterRouteChange("home").accepts("home"))
        assertFalse(FarmHomePhotoRequest.IDLE.accepts("home"))
    }

    @Test fun homeQuickActionsUseOnlyExistingNativeRoutes() {
        assertEquals("scanner", FarmEntry.parse("CropObservation").route)
        assertEquals("map", FarmEntry.parse("FieldMap").route)
        assertEquals(FarmEntry.Home, FarmEntry.parse("unknown"))
        assertEquals(FarmEntry.Home, FarmEntry.parse(null))
        assertEquals(FarmEntry.SavedRecords, FarmEntry.parse("PestObservation"))
        assertEquals(listOf("home", "reports"), FarmDestinations.restore(listOf("home", "radar")))
        assertFalse("radar" in FarmDestinations.pages)
        assertFalse("map" in FarmDestinations.pages)
        assertFalse("diary" in FarmDestinations.pages)
        assertEquals(listOf("home", "farms", "farms"), FarmDestinations.restore(listOf("map", "diary")))
        assertEquals(FarmEntry.MyFarms, FarmEntry.parse("MyCrops"))
        assertEquals("profile", FarmEntry.parse("Profile").route)
        assertTrue(FarmEntry.entries.all { FarmDestinations.canonical(it.route) in FarmDestinations.pages })
    }
    @Test fun farmHomeHasEightDifferentToolDestinations() {
        val tools = listOf(FarmEntry.MyFarms, FarmEntry.CropCalendar, FarmEntry.RainIrrigation,
            FarmEntry.Fertilizer, FarmEntry.SeedWater,
            FarmEntry.GovtSchemes, FarmEntry.CropAdvice, FarmEntry.SavedRecords)
        assertEquals(8, tools.map { it.route }.distinct().size)
        assertTrue(tools.all { it.route in FarmDestinations.pages })
        assertFalse(tools.any { it.route == FarmEntry.CropObservation.route })
    }
    @Test fun embeddedBottomTabsAreTopLevelOnlyAndBackReturnsToHost() {
        assertEquals("services", FarmEntry.parse("Tools").route)
        listOf("reports", "scanner", "services", "profile").forEach { route ->
            val stack = requireNotNull(FarmDestinations.embeddedTabStack(route))
            assertEquals(listOf("home", route), stack)
            assertEquals(FarmBackAction.ExitHost, FarmDestinations.backAction(stack, true))
        }
        assertNull(FarmDestinations.embeddedTabStack("home"))
        assertNull(FarmDestinations.embeddedTabStack("arbitrary"))
        assertNull(FarmDestinations.embeddedTabStack("map"))
    }
    @Test fun onlyEmbeddedWeatherUsesTheCanonicalHost() {
        assertTrue(FarmDestinations.usesCanonicalWeatherHost(true, "weather"))
        assertTrue(FarmDestinations.usesCanonicalWeatherHost(true, FarmEntry.RainIrrigation.route))
        assertTrue(FarmDestinations.usesCanonicalWeatherHost(true, FarmChatDestination.WEATHER.route))
        assertFalse(FarmDestinations.usesCanonicalWeatherHost(false, "weather"))
        assertFalse(FarmDestinations.usesCanonicalWeatherHost(true, "radar")) // legacy pest reports
        assertFalse(FarmDestinations.usesCanonicalWeatherHost(true, "calendar"))
        assertFalse(FarmDestinations.usesCanonicalWeatherHost(true, "home"))
    }

    @Test fun forwardedDirectWeatherExitsNativeHostButNestedWeatherReturnsToCaller() {
        assertTrue(FarmDestinations.exitAfterWeatherForward(listOf("home", "weather"), true))
        assertFalse(FarmDestinations.exitAfterWeatherForward(listOf("home", "weather"), false))
        assertFalse(FarmDestinations.exitAfterWeatherForward(listOf("home", "services", "weather"), true))
        assertFalse(FarmDestinations.exitAfterWeatherForward(listOf("home", "calendar"), true))
        assertTrue(FarmDestinations.exitAfterWeatherForward(listOf("home", "weather", "weather"), true))
        assertEquals(listOf("home"), FarmDestinations.stackAfterWeatherForward(listOf("home", "weather", "weather")))
        assertEquals(listOf("home", "services", "farms"),
            FarmDestinations.stackAfterWeatherForward(listOf("home", "weather", "services", "map", "weather")))
    }
    @Test fun nativeDirectoryIncludesAllRoutesNotJustMenuMocks() {
        assertEquals(19, FarmDestinations.pages.size)
        assertFalse(FarmDestinations.pages.any { it in setOf("bazaar", "dealers") })
        assertTrue(FarmDestinations.pages.containsAll(listOf("home","scanner","services","report","reports","profile")))
    }
    @Test fun restoreNeverOpensUnknownRoutesOrRemovesExitHome() {
        assertEquals(listOf("home","reports","report"), FarmDestinations.restore(listOf("unused","home","reports","report")))
        assertEquals(listOf("home"), FarmDestinations.restore(emptyList()))
        assertEquals(64, FarmDestinations.restore(List(120){"farms"}).size)
    }
    @Test fun directHostCardsReturnToHostWhileNestedPagesAndFarmDirectoryKeepBackHistory() {
        assertEquals(FarmBackAction.ExitHost, FarmDestinations.backAction(listOf("home", "calendar"), true))
        assertEquals(FarmBackAction.ExitHost, FarmDestinations.backAction(listOf("home", "diary"), true))
        assertEquals(FarmBackAction.Pop, FarmDestinations.backAction(listOf("home", "calendar", "farms"), true))
        assertEquals(FarmBackAction.Pop, FarmDestinations.backAction(listOf("home", "calendar"), false))
        assertEquals(FarmBackAction.Home, FarmDestinations.backAction(listOf("home"), false))
    }

    @Test fun standaloneRoutesPopToFarmHomeAndEmbeddedTaskRootRecoversHost() {
        assertFalse(FarmDestinations.directHostEntry(false, "map"))
        assertTrue(FarmDestinations.directHostEntry(true, "map"))
        assertFalse(FarmDestinations.directHostEntry(true, "home"))
        val stack = requireNotNull(FarmDestinations.embeddedTabStack("reports"))
        assertEquals(FarmBackAction.Pop, FarmDestinations.backAction(stack, false))
        assertEquals(FarmBackAction.ExitHost, FarmDestinations.backAction(stack, true))
        assertTrue(FarmDestinations.needsHostRecovery(true, true))
        assertFalse(FarmDestinations.needsHostRecovery(true, false))
        assertFalse(FarmDestinations.needsHostRecovery(false, true))
    }
}
