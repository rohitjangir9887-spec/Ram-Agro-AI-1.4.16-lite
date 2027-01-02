package com.ramagro.ai

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import androidx.core.content.ContextCompat
import android.os.Build
import android.os.SystemClock
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.FixMethodOrder
import org.junit.runners.MethodSorters
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Uses visible controls only; zero network, camera or location permissions required. */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class FarmToolsNavigationTest {
    @get:Rule val ui = createAndroidComposeRule<FarmToolsActivity>()

    private val evidenceEnabled: Boolean
        get() = Build.VERSION.SDK_INT >= 31 &&
            InstrumentationRegistry.getArguments().getString("farmEvidence") == "true"
    private val routeFrames = mutableSetOf<String>()

    // Compose semantics and its virtual animation clock can be idle before the
    // Android renderer publishes the corresponding frame to the display. In
    // evidence mode, wait on a real hardware-renderer frame commit as well.
    private fun awaitRenderedFrame() {
        ui.waitForIdle()
        val committed = CountDownLatch(1)
        ui.runOnUiThread {
            val decor = ui.activity.window.decorView
            check(decor.isHardwareAccelerated) { "Farm screenshot evidence requires the hardware renderer" }
            decor.viewTreeObserver.registerFrameCommitCallback { committed.countDown() }
            decor.postInvalidateOnAnimation()
        }
        check(committed.await(5, TimeUnit.SECONDS)) { "Farm renderer did not commit a fresh frame" }
        // The commit is queued to the swap chain; allow real display refreshes
        // before sampling through UiAutomation (rather than the virtual clock).
        SystemClock.sleep(150)
    }

    private fun bodyHash(bitmap: Bitmap): String {
        // Exclude status/navigation bars: a clock tick must not make a stale
        // route appear to be a different screen.
        val top = bitmap.height / 16
        val height = bitmap.height - top - bitmap.height / 20
        val pixels = IntArray(bitmap.width * height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, top, bitmap.width, height)
        val bytes = ByteBuffer.allocate(pixels.size * Int.SIZE_BYTES)
        bytes.asIntBuffer().put(pixels)
        return MessageDigest.getInstance("SHA-256").digest(bytes.array())
            .joinToString("") { "%02x".format(it) }
    }

    private fun stableRaster(label: String, excluded: Set<String> = emptySet()): Pair<Bitmap, String> {
        awaitRenderedFrame()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val deadline = SystemClock.elapsedRealtime() + 10_000
        var previous: String? = null
        do {
            val raw = requireNotNull(instrumentation.uiAutomation.takeScreenshot()) {
                "Missing real emulator frame: $label"
            }
            val bitmap = if (raw.config == Bitmap.Config.HARDWARE) {
                try { requireNotNull(raw.copy(Bitmap.Config.ARGB_8888, false)) }
                finally { raw.recycle() }
            } else raw
            var keep = false
            try {
                val hash = bodyHash(bitmap)
                // Two consecutive identical content rasters after the real
                // commit, neither from the source UI nor a previously saved route.
                if (hash !in excluded && hash == previous) {
                    keep = true
                    return bitmap to hash
                }
                previous = if (hash in excluded) null else hash
            } finally {
                if (!keep) bitmap.recycle()
            }
            SystemClock.sleep(150)
        } while (SystemClock.elapsedRealtime() < deadline)
        error("No fresh, stable emulator raster for $label")
    }

    private fun beforeNavigation(label: String): String? {
        if (!evidenceEnabled) return null
        val (bitmap, hash) = stableRaster("before $label")
        bitmap.recycle()
        return hash
    }

    // Only the instrumented test APK contains this CI output hook. Filenames are
    // fixed known routes and never contain a user's data. No device storage grant.
    private fun screenshot(route: String, prior: String? = null): String? {
        require(route == "onboarding" || route in FarmDestinations.pages)
        ui.onNodeWithTag(if (route == "onboarding") "onboarding_skip_button" else "farm_route_$route")
            .assertIsDisplayed()
        if (!evidenceEnabled) return null
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val (bitmap, hash) = stableRaster(route, routeFrames + listOfNotNull(prior))
        try {
            val folder = File(instrumentation.targetContext.cacheDir, "lastchat-farm-previews")
            check(folder.isDirectory || folder.mkdirs()) { "Cannot create test evidence directory" }
            val pending = File(folder, "$route.png.pending")
            FileOutputStream(pending).use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "Cannot encode frame: $route" }
                output.flush()
                output.fd.sync()
            }
            check(pending.length() > 32L && pending.renameTo(File(folder, "$route.png"))) {
                "Cannot persist frame: $route"
            }
            check(routeFrames.add(hash)) { "Duplicate route raster: $route" }
            return hash
        } finally { bitmap.recycle() }
    }

    @Test fun onboardingAndAllTwentyPagesOpenAndNavigateBack() {
        val skip = hasTestTag("onboarding_skip_button")
        val home = hasTestTag("farm_route_home")
        ui.waitUntil(20_000) {
            ui.onAllNodes(skip or home).fetchSemanticsNodes().isNotEmpty()
        }
        var openingRaster: String? = null
        if (ui.onAllNodes(skip).fetchSemanticsNodes().isNotEmpty()) {
            openingRaster = screenshot("onboarding")
            val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
            val permissionNames = listOf(Manifest.permission.CAMERA, Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.ACCESS_FINE_LOCATION)
            val before = permissionNames.map { ContextCompat.checkSelfPermission(targetContext, it) }
            // Advance from the actual first-launch entry point without granting any optional permission.
            repeat(3) { ui.onNodeWithTag("onboarding_next_button").performClick() }
            ui.onNodeWithTag("farm_onboarding_permission_review").assertExists()
            repeat(3) { ui.onNodeWithTag("onboarding_next_button").performClick() }
            org.junit.Assert.assertEquals(before, permissionNames.map { ContextCompat.checkSelfPermission(targetContext, it) })
        }
        ui.waitUntil(15_000) { ui.onAllNodes(home).fetchSemanticsNodes().isNotEmpty() }
        screenshot("home", openingRaster)
        ui.onNodeWithTag("farm_home_list").performScrollToNode(hasTestTag("farm_home_map_card"))
        ui.onNodeWithTag("farm_home_map_card").assertHasClickAction().performClick()
        ui.onNodeWithTag("farm_route_farms").assertExists()
        // Field Map opens its canonical combined page with the map already visible.
        ui.onNodeWithTag("farm_inline_map_section").assertIsDisplayed()
        ui.onNodeWithTag("farm_map_panel").assertIsDisplayed()
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithTag("farm_route_home").assertExists()
        ui.onNodeWithTag("farm_home_list").performScrollToNode(hasTestTag("farm_home_service_mandi"))
        ui.onNodeWithTag("farm_home_service_mandi").assertHasClickAction()
        ui.onNodeWithTag("farm_home_list").performScrollToNode(hasTestTag("farm_all_tools"))
        val homeBeforeServices = beforeNavigation("services")
        ui.onNodeWithTag("farm_all_tools").performClick()
        ui.onNodeWithTag("farm_route_services").assertExists()
        screenshot("services", homeBeforeServices)
        val destinations = listOf("farms", "weather", "calculator", "graincalc", "token",
            "natural", "agrigpt", "schemes",
            "reports", "profile", "search", "scanner")
        for (target in destinations) {
            val entry = hasTestTag("farm_open_$target")
            ui.onNodeWithTag("farm_tools_directory").performScrollToNode(entry)
            val directoryBeforeRoute = beforeNavigation(target)
            ui.onNode(entry).performClick()
            ui.onNodeWithTag("farm_route_$target").assertExists()
            screenshot(target, directoryBeforeRoute)
            if (target == "reports") {
                ui.onNodeWithTag("farm_records_list").performScrollToNode(hasTestTag("farm_records_chart"))
                ui.onNodeWithTag("farm_records_chart").assertExists()
                listOf("scans", "plots", "calcs", "tokens").forEach { section ->
                    ui.onNodeWithTag("farm_records_list").performScrollToNode(hasTestTag("farm_records_section_$section"))
                    ui.onNodeWithTag("farm_records_section_$section").assertExists()
                }
                ui.onNodeWithTag("farm_records_list").performScrollToNode(hasTestTag("records_private_notes_open"))
                val prior = beforeNavigation("community")
                ui.onNodeWithTag("records_private_notes_open").performClick()
                screenshot("community", prior)
                ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
                ui.onNodeWithTag("farm_route_reports").assertExists()
            }
            if (target == "farms") {
                ui.onNodeWithTag("farm_diary_list").performScrollToNode(hasTestTag("farm_inline_map_section"))
                ui.onNodeWithTag("farm_inline_map_section").assertExists()
                ui.onNodeWithTag("farm_map_panel").assertExists()
                val mapBounds = ui.onNodeWithTag("farm_map_panel").getUnclippedBoundsInRoot()
                org.junit.Assert.assertTrue(mapBounds.bottom.value - mapBounds.top.value >= 259.5f)
                ui.onNodeWithTag("map_online_toggle").assertHasClickAction()
                ui.onNodeWithContentDescription("Zoom in").assertHasClickAction()
                ui.onNodeWithContentDescription("Zoom out").assertHasClickAction()
            }
            if (target == "agrigpt") {
                // The compatibility route now opens a static reference library, never the old chat.
                ui.onNodeWithTag("farm_reference_list").assertIsDisplayed()
                ui.onNodeWithTag("farm_reference_list").performScrollToNode(hasTestTag("farm_reference_card_crop_0"))
                ui.onNodeWithTag("farm_reference_card_crop_0").assertExists()
                ui.onNodeWithTag("gpt_input_field").assertDoesNotExist()
                ui.onNodeWithTag("gpt_send_button").assertDoesNotExist()
                ui.onNodeWithTag("farm_reference_list").performScrollToNode(hasTestTag("reference_articles_open"))
                val prior = beforeNavigation("articles")
                ui.onNodeWithTag("reference_articles_open").performClick()
                screenshot("articles", prior)
                ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
                ui.onNodeWithTag("farm_route_agrigpt").assertExists()
            }
            if (target == "profile") {
                ui.onNodeWithTag("farm_profile_page").performScrollToNode(hasTestTag("profile_notices_open"))
                val prior = beforeNavigation("notifications")
                ui.onNodeWithTag("profile_notices_open").performClick()
                screenshot("notifications", prior)
                ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
                ui.onNodeWithTag("farm_route_profile").assertExists()
            }
            if (target == "weather") {
                // Exercise real public-town selection and its separate consent. Never send a live request in CI.
                ui.onNodeWithTag("weather_page_list").performScrollToNode(hasTestTag("weather_use_gps"))
                ui.onNodeWithTag("weather_use_gps").assertIsEnabled()
                ui.onNodeWithTag("weather_page_list").performScrollToNode(hasTestTag("weather_region_picker"))
                ui.onNodeWithTag("weather_region_picker").performClick()
                ui.onNodeWithTag("weather_town_query").performTextInput("Sikar")
                ui.waitUntil(10_000) { ui.onAllNodesWithTag("farm_public_town_1256320").fetchSemanticsNodes().isNotEmpty() }
                ui.onNodeWithTag("farm_public_town_1256320").performScrollTo().performClick()
                ui.waitUntil(10_000) { ui.onAllNodesWithTag("farm_forecast_dismiss").fetchSemanticsNodes().isNotEmpty() }
                ui.onNodeWithTag("farm_forecast_confirm").assertIsEnabled()
                ui.onNodeWithTag("farm_forecast_dismiss").performClick()
                ui.onNodeWithTag("farm_forecast_confirm").assertDoesNotExist()
            }
            if (target == "scanner") {
                ui.onNodeWithTag("scanner_no_photo").performScrollTo().performClick()
                ui.onNodeWithTag("scanner_confirm_symptoms").performScrollTo().performClick()
                val analyze = ui.onNodeWithTag("scanner_analyze_button").performScrollTo().assertIsEnabled()
                val scannerBeforeReport = beforeNavigation("report")
                analyze.performClick()
                ui.waitUntil(15_000) { ui.onAllNodesWithTag("farm_route_report").fetchSemanticsNodes().isNotEmpty() }
                screenshot("report", scannerBeforeReport)
            }
            ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
            ui.onNodeWithTag("farm_route_services").assertExists()
        }
    }

    private fun withChildActivity(entry: FarmEntry, embedded: Boolean, verify: (FarmToolsActivity, FarmToolsActivity) -> Unit) {
        val caller = ui.activity
        val monitor = ActivityLifecycleMonitorRegistry.getInstance()
        val intent = Intent(caller, FarmToolsActivity::class.java)
            .putExtra(FarmEntry.EXTRA, entry.name)
            .putExtra(FarmHostSetup.EMBEDDED_EXTRA, embedded)
        var child: FarmToolsActivity? = null
        ui.runOnUiThread { caller.startActivity(intent) }
        ui.waitUntil(20_000) {
            ui.runOnUiThread {
                child = monitor.getActivitiesInStage(Stage.RESUMED).filterIsInstance<FarmToolsActivity>()
                    .singleOrNull { it !== caller }
                child != null
            }
        }
        val launched = requireNotNull(child)
        try {
            org.junit.Assert.assertFalse(ui.runOnUiThread { launched.isTaskRoot })
            org.junit.Assert.assertEquals(ui.runOnUiThread { caller.taskId }, ui.runOnUiThread { launched.taskId })
            verify(caller, launched)
        } finally {
            ui.runOnUiThread { if (!launched.isDestroyed && !launched.isFinishing) launched.finish() }
            ui.waitUntil(15_000) {
                ui.runOnUiThread { monitor.getLifecycleStageOf(launched) == Stage.DESTROYED && monitor.getLifecycleStageOf(caller) == Stage.RESUMED }
            }
        }
    }
    private fun assertChildReturned(caller: FarmToolsActivity, launched: FarmToolsActivity) {
        val monitor = ActivityLifecycleMonitorRegistry.getInstance()
        ui.waitUntil(15_000) {
            ui.runOnUiThread { monitor.getLifecycleStageOf(launched) == Stage.DESTROYED && monitor.getLifecycleStageOf(caller) == Stage.RESUMED }
        }
        org.junit.Assert.assertTrue(ui.runOnUiThread { launched.isDestroyed })
        org.junit.Assert.assertEquals(Stage.RESUMED, ui.runOnUiThread { monitor.getLifecycleStageOf(caller) })
    }

    private fun assertTypedEntry(entry: FarmEntry, scannerHeaderBack: Boolean = false, verifyContent: () -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val permissions = listOf(Manifest.permission.CAMERA, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        val before = permissions.map { ContextCompat.checkSelfPermission(context, it) }
        withChildActivity(entry, embedded = true) { caller, launched ->
            val route = hasTestTag("farm_route_${FarmDestinations.canonical(entry.route)}")
            ui.waitUntil(20_000) { ui.onAllNodes(route).fetchSemanticsNodes().isNotEmpty() }
            ui.onNode(route).assertIsDisplayed()
            ui.onAllNodesWithTag("onboarding_skip_button").assertCountEquals(0)
            verifyContent()
            if (scannerHeaderBack) ui.onNodeWithTag("scanner_back_button").assertIsDisplayed().performClick()
            else ui.runOnUiThread { launched.onBackPressedDispatcher.onBackPressed() }
            assertChildReturned(caller, launched)
            ui.onAllNodes(route).assertCountEquals(0)
        }
        org.junit.Assert.assertEquals(before, permissions.map { ContextCompat.checkSelfPermission(context, it) })
    }

    @Test fun zEmbeddedExistingFarmTracksHostLanguageWithoutAnotherSetup() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val previous = FarmHostSetup.language(context)
        val permissions = listOf(Manifest.permission.CAMERA, Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION)
        val before = permissions.map { ContextCompat.checkSelfPermission(context, it) }
        try {
            check(FarmHostSetup.saveLanguage(context, "en"))
            withChildActivity(FarmEntry.CropCalendar, embedded = true) { caller, child ->
                ui.waitUntil(20_000) { ui.onAllNodesWithText("Crop Calendar", substring = false).fetchSemanticsNodes().isNotEmpty() }
                ui.onAllNodesWithTag("onboarding_skip_button").assertCountEquals(0)
                ui.onAllNodesWithTag("farm_onboarding_permission_review").assertCountEquals(0)
                check(FarmHostSetup.saveLanguage(context, "hi"))
                ui.waitUntil(20_000) { ui.onAllNodesWithText("फसल कैलेंडर", substring = false).fetchSemanticsNodes().isNotEmpty() }
                ui.onAllNodesWithTag("onboarding_skip_button").assertCountEquals(0)
                // The same toggle used by Farm Home must update the host, not
                // create a second preference that is immediately overridden.
                val model = ui.runOnUiThread {
                    androidx.lifecycle.ViewModelProvider(child)[com.ramagro.ai.ui.MainViewModel::class.java]
                }
                ui.runOnUiThread { model.toggleLang() }
                ui.waitUntil(20_000) { FarmHostSetup.language(context) == "en" &&
                    ui.onAllNodesWithText("Crop Calendar", substring = false).fetchSemanticsNodes().isNotEmpty() }
                ui.runOnUiThread { model.toggleLang() }
                ui.waitUntil(20_000) { FarmHostSetup.language(context) == "hi" &&
                    ui.onAllNodesWithText("फसल कैलेंडर", substring = false).fetchSemanticsNodes().isNotEmpty() }
                ui.runOnUiThread { child.onBackPressedDispatcher.onBackPressed() }
                assertChildReturned(caller, child)
            }
            withChildActivity(FarmEntry.CropCalendar, embedded = true) { caller, child ->
                ui.waitUntil(20_000) { ui.onAllNodesWithText("फसल कैलेंडर", substring = false).fetchSemanticsNodes().isNotEmpty() }
                ui.onAllNodesWithTag("onboarding_skip_button").assertCountEquals(0)
                ui.runOnUiThread { child.onBackPressedDispatcher.onBackPressed() }
                assertChildReturned(caller, child)
            }
            org.junit.Assert.assertEquals(before, permissions.map { ContextCompat.checkSelfPermission(context, it) })
        } finally {
            if (previous != null) FarmHostSetup.saveLanguage(context, previous)
            else context.getSharedPreferences("lastchat_first_launch", android.content.Context.MODE_PRIVATE)
                .edit().remove("language").commit()
        }
    }

    @Test fun zEmbeddedHomeTabFinishesFarmActivityInsteadOfOpeningDuplicateHome() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val permissions = listOf(Manifest.permission.CAMERA, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        val before = permissions.map { ContextCompat.checkSelfPermission(context, it) }
        withChildActivity(FarmEntry.Tools, embedded = true) { caller, launched ->
            val route = hasTestTag("farm_route_services")
            ui.waitUntil(20_000) { ui.onAllNodes(route).fetchSemanticsNodes().isNotEmpty() }
            ui.onNode(route).assertIsDisplayed()
            ui.onNodeWithTag("nav_home").assertHasClickAction().performClick()
            assertChildReturned(caller, launched)
            ui.onAllNodes(route).assertCountEquals(0)
        }
        org.junit.Assert.assertEquals(before, permissions.map { ContextCompat.checkSelfPermission(context, it) })
    }

    @Test fun standaloneTypedCalendarBackReturnsToNativeHome() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val permissions = listOf(Manifest.permission.CAMERA, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        val before = permissions.map { ContextCompat.checkSelfPermission(context, it) }
        withChildActivity(FarmEntry.CropCalendar, embedded = false) { _, launched ->
            val route = hasTestTag("farm_route_calendar")
            val skip = hasTestTag("onboarding_skip_button")
            ui.waitUntil(20_000) { ui.onAllNodes(route or skip).fetchSemanticsNodes().isNotEmpty() }
            if (ui.onAllNodes(skip).fetchSemanticsNodes().isNotEmpty()) ui.onNode(skip).performClick()
            ui.onNode(route).assertIsDisplayed()
            ui.runOnUiThread { launched.onBackPressedDispatcher.onBackPressed() }
            ui.waitUntil(15_000) { ui.onAllNodesWithTag("farm_route_home").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithTag("farm_route_home").assertIsDisplayed()
            ui.onAllNodes(route).assertCountEquals(0)
            org.junit.Assert.assertEquals(Stage.RESUMED, ui.runOnUiThread { ActivityLifecycleMonitorRegistry.getInstance().getLifecycleStageOf(launched) })
            org.junit.Assert.assertFalse(ui.runOnUiThread { launched.isFinishing })
        }
        org.junit.Assert.assertEquals(before, permissions.map { ContextCompat.checkSelfPermission(context, it) })
    }

    @Test fun typedCalendarDirectEntryShowsCalendar() = assertTypedEntry(FarmEntry.CropCalendar) {
        ui.onNode(hasText("Crop Calendar", substring = false) or hasText("फसल कैलेंडर", substring = false)).assertIsDisplayed()
        ui.onNode(hasText("Manage farms and sowing dates", substring = false) or hasText("खेत और बुवाई की तिथियाँ सँभालें", substring = false)).assertIsEnabled()
    }

    @Test fun typedFieldMapDirectEntryShowsExactlyOneCanonicalMapWithoutNewPermission() = assertTypedEntry(FarmEntry.FieldMap) {
        // No scroll action before these assertions: the direct entry must not display farms first.
        ui.onNodeWithTag("farm_inline_map_section").assertIsDisplayed()
        ui.onNodeWithTag("farm_map_panel").assertIsDisplayed()
        ui.onAllNodesWithTag("farm_inline_map_section").assertCountEquals(1)
        ui.onNodeWithTag("map_online_toggle").assertHasClickAction()
        ui.onNodeWithTag("farm_diary_list").performScrollToNode(hasTestTag("farms_section_heading"))
        ui.onNodeWithTag("farms_section_heading").assertIsDisplayed()
        ui.onNodeWithTag("farm_diary_list").performScrollToNode(hasTestTag("farm_inline_map_section"))
        ui.onNodeWithTag("farm_map_panel").assertIsDisplayed()
    }

    @Test fun typedDiaryDirectEntryShowsDiaryForm() = assertTypedEntry(FarmEntry.FarmDiary) {
        ui.onNodeWithTag("farm_diary_list").performScrollToNode(hasTestTag("diary_field_target"))
        ui.onNodeWithTag("diary_field_target").assertIsDisplayed()
        ui.onNodeWithTag("farm_diary_list").performScrollToNode(hasTestTag("diary_note_input"))
        ui.onNodeWithTag("diary_note_input").assertIsDisplayed()
        ui.onNodeWithTag("farm_diary_list").performScrollToNode(hasTestTag("save_diary_button"))
        ui.onNodeWithTag("save_diary_button").assertIsEnabled()
        ui.onNodeWithTag("farm_diary_list").performScrollToNode(hasTestTag("farms_section_heading"))
        ui.onNodeWithTag("farms_section_heading").assertIsDisplayed()
        ui.onNodeWithTag("farm_diary_list").performScrollToNode(hasTestTag("diary_section_heading"))
        ui.onNodeWithTag("diary_section_heading").assertIsDisplayed()
    }

    @Test fun typedScannerDirectEntryHeaderBackReturnsToHost() =
        assertTypedEntry(FarmEntry.CropObservation, scannerHeaderBack = true) {
            ui.onNodeWithTag("scanner_back_button").assertIsDisplayed()
        }
}
