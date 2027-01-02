package me.rerere.rikkahub.ui.pages.weather

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import me.rerere.rikkahub.R
import java.io.File
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import me.rerere.rikkahub.ui.motion.LocalMotionPolicy
import me.rerere.rikkahub.ui.motion.MotionPolicy
import me.rerere.rikkahub.ui.theme.LocalDarkMode
import me.rerere.rikkahub.weather.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.*
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Robolectric cannot settle the initial AlertDialog Window in this test environment.
 * Keep the actual picker content, permission and location callbacks; only host the
 * window slots in a single Activity root. The release emulator exercises the real dialog. */
private object InlineWeatherPickerHost : WeatherPickerHost {
    @Composable override fun Render(onDismiss: () -> Unit, title: @Composable () -> Unit,
        text: @Composable () -> Unit, confirm: @Composable () -> Unit,
        dismiss: @Composable () -> Unit, icon: (@Composable () -> Unit)?) {
        Surface(Modifier.fillMaxSize()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                icon?.invoke()
                title()
                text()
                Row { dismiss(); confirm() }
            }
        }
    }
}

/** Synthetic report only in test sources; no real town search, GPS, hardware or external requests. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[35], application=Application::class, qualifiers="en-rUS-w360dp-h800dp-xhdpi")
class WeatherDashboardInteractionTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    private val start=LocalDateTime.parse("2026-04-12T08:00")
    private fun fixture(surfaceSoilMoisture: Double? = null, daysCount: Int = 4): ForecastUi {
        val place=WeatherPlace(1,"Fixture town","Test district","Test",10.0,10.0)
        val now=WeatherNow(start,18.0,null,62,12.0,0.0,900,true,WeatherKind.PartlyCloudy, surfaceSoilMoisture = surfaceSoilMoisture)
        val days=(0 until daysCount).map { i ->
            val date=start.toLocalDate().plusDays(i.toLong())
            WeatherDay(date,WeatherKind.Rain,10.0+i,20.0+i,date.atTime(6,0),date.atTime(18,0),60,5.0,3.0+i)
        }
        val hours=(0..23).map { i ->
            WeatherHour(start.plusHours(i.toLong()),18.0+i,WeatherKind.Clear,true,62,12.0,0.0,30,3.0)
        }
        val report=WeatherReport(ZoneId.of("Asia/Kolkata"),now,days,hours)
        return ForecastUi(place,WeatherSnapshot(place,report,start.atZone(report.zone).toInstant().toEpochMilli(),WeatherOrigin.RecentCache))
    }
    /** Full seven-day example for test-only visual regression. A recent clock
     * keeps the fixture eligible for modeled guidance and AQI presentation; no
     * real provider is contacted and the render always carries TEST FIXTURE. */
    private fun loadedFixture(): ForecastUi {
        val zone = ZoneId.of("Asia/Kolkata")
        val observed = LocalDateTime.now(zone).truncatedTo(java.time.temporal.ChronoUnit.HOURS)
        val base = observed.toLocalDate()
        val place = WeatherPlace(1, "Fixture town", "Test district", "Test", 10.0, 10.0)
        val now = WeatherNow(observed, 18.0, 17.0, 42, 10.0, 0.0, 900,
            observed.hour in 7..17, WeatherKind.PartlyCloudy,
            surfaceSoilMoisture = .245, soilMoisture1To3cm = .26, soilMoisture3To9cm = .28,
            soilMoisture9To27cm = .30, soilMoisture27To81cm = .31,
            soilTemperature0cm = 18.0, soilTemperature6cm = 16.8, soilTemperature18cm = 17.5,
            soilTemperature54cm = 19.0, windGustKmh = 20.0, windDirectionDegrees = 315)
        val days = (0..6).map { i ->
            val date = base.plusDays(i.toLong())
            WeatherDay(date, WeatherKind.PartlyCloudy, 9.0+i, 24.0+i,
                date.atTime(7,19), date.atTime(17,44), 5 + i*5, 3.0,
                precipitationSumMm = i/4.0, referenceEt0Mm = 3.0 + .1*i,
                sunshineDurationSeconds = (7+i%2)*3600.0, windMaxKmh = 12.0+i,
                windDirectionDegrees = 315)
        }
        val hours = (0 until 168).map { i ->
            val t = base.atStartOfDay().plusHours(i.toLong())
            WeatherHour(t, 16.0 + t.hour%12, WeatherKind.PartlyCloudy, t.hour in 7..17,
                42 + i%10, 10.0 + i%4, .2*(i%3), 5*(i%5), 3.0,
                windDirectionDegrees = 315, windGustKmh = 20.0, cloudCoverPercent = 35,
                soilTemperature6cm = 17.0, soilMoisture3To9cm = .28)
        }
        val report = WeatherReport(zone, now, days, hours)
        val aq = AirQualityReport(zone, observed, 70, 12.0, 20.0,
            hours.map { AirQualityHour(it.time, 70 + it.time.hour%8) })
        return ForecastUi(place, WeatherSnapshot(place, report, System.currentTimeMillis(), WeatherOrigin.RecentCache),
            airQuality = aq)
    }

    private fun mount(state:ForecastUi=fixture(), locale: Locale = Locale.US, markFixture: Boolean = false) {
        compose.setContent {
            var page by remember { mutableStateOf<WeatherDetail?>(null) }
            var index by remember { mutableIntStateOf(0) }
            var hrs by remember { mutableIntStateOf(12) }
            MaterialTheme { CompositionLocalProvider(LocalDarkMode provides true,LocalMotionPolicy provides MotionPolicy(true)) {
                val open:(WeatherDetail,Int)->Unit={d,i->index=i;page=d}
                val current=page
                val content: @Composable () -> Unit = {
                    if(current==null) ForecastDashboard(state,hrs,{hrs=it},locale,true,{}, {},open)
                    else WeatherDetails(current,index,state,hrs,{hrs=it},locale,true,{},open)
                }
                if (markFixture) Surface(Modifier.fillMaxSize(), color = Color.Black,
                    contentColor = Color.White) {
                    Column(Modifier.fillMaxSize()) {
                        Text("TEST FIXTURE · Not live weather", style = MaterialTheme.typography.labelLarge)
                        Box(Modifier.weight(1f)) { content() }
                    }
                } else content()
            } }
        }
    }
    @Test fun defaultPlantingCardsUseSelectedIndianRegionEvenWithoutForecast() {
        val selected = WeatherPlace(1,"Sikar","Rajasthan","India",27.61,75.14)
        compose.setContent {
            MaterialTheme { CompositionLocalProvider(LocalDarkMode provides true, LocalMotionPolicy provides MotionPolicy(true)) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    PlantingSection(null, Instant.parse("2027-01-02T03:00:00Z").toEpochMilli(), Locale.US, selected)
                }
            } }
        }
        compose.onNodeWithText("Local crops").assertExists()
        compose.onNodeWithText("Mustard").assertExists()
        compose.onNodeWithText("Wheat").assertExists()
        compose.onNodeWithText("Chickpea").assertExists()
        compose.onNodeWithText("Planting readiness unknown.", substring=true).assertExists()
        compose.onNodeWithText("Garlic").assertDoesNotExist()
        compose.onNodeWithText("Vegetables").performClick()
        compose.onNodeWithText("Garlic").assertExists()
        compose.onNodeWithText("Mustard").assertDoesNotExist()
    }

    @Test fun pickerReadsOnlyAfterDisclosedLocationTapAndReturnsRoundedArea(){
        val reads = AtomicInteger()
        val chosen = AtomicReference<WeatherPlace?>(null)
        val fake = object : WeatherLocationSource {
            override fun hasPermission() = true
            override fun isEnabled() = true
            override fun providers() = listOf("network")
            override suspend fun fix(provider: String) = (26.887654 to 75.802345).also { reads.incrementAndGet() }
        }
        compose.setContent { MaterialTheme {
            WeatherPlacePicker(PlaceSearchUi(), "en", { _, _ -> }, {}, {}, { chosen.set(it) }, fake, InlineWeatherPickerHost)
        } }
        compose.onNodeWithText("Town or village").assertExists()
        compose.onNodeWithText("Approximate area only", substring = true).assertExists()
        compose.runOnIdle { org.junit.Assert.assertEquals(0, reads.get()) }
        compose.onNodeWithText("Use my location").performClick()
        // Assert the newly composed panel to drive Robolectric/Compose to idle before
        // waiting on the callback started by its LaunchedEffect.
        compose.onNodeWithText("Enter a town instead").assertExists()
        compose.waitForIdle()
        compose.waitUntil(5_000) { chosen.get() != null }
        compose.runOnIdle {
            val place = requireNotNull(chosen.get())
            org.junit.Assert.assertEquals(1, reads.get())
            org.junit.Assert.assertEquals("Current location", place.label)
            org.junit.Assert.assertEquals(26.9, place.latitude, 0.0)
            org.junit.Assert.assertEquals(75.8, place.longitude, 0.0)
        }
    }

    @Test fun disabledDeviceLocationKeepsManualWeatherSearchAvailable(){
        var query = ""
        val source = object : WeatherLocationSource {
            override fun hasPermission() = true
            override fun isEnabled() = false
            override fun providers(): List<String> = error("No location provider should be consulted")
            override suspend fun fix(provider: String): Pair<Double, Double>? = error("No location fix should be read")
        }
        compose.setContent { MaterialTheme {
            WeatherPlacePicker(PlaceSearchUi(), "en", { text, _ -> query = text }, {}, {}, { error("No place was chosen") }, source, InlineWeatherPickerHost)
        } }
        compose.onNodeWithText("Use my location").performClick()
        compose.onNodeWithText("Device location is off", substring=true).assertExists()
        compose.onNodeWithText("Enter a town instead").performClick()
        compose.onNodeWithText("Town or village").performTextInput("Jaipur")
        compose.onNodeWithText("Search places").performClick()
        compose.runOnIdle { org.junit.Assert.assertEquals("Jaipur", query) }
    }

    @Test fun hourlySelectorShows24ActualRowsAndNoStale12HourLabel(){
        mount()
        compose.onNodeWithText("Next 12 hours").performScrollTo().performClick()
        compose.onNodeWithText("Next 24 hours").performClick()
        compose.onNodeWithText("Next 24 hours").assertExists()
        compose.onNodeWithText("Hourly Forecast").performScrollTo().performClick()
        compose.onNodeWithText("41°C").performScrollTo().assertIsDisplayed()
    }
    @Test fun cropCalendarOpensAndSeasonChoiceChangesReference(){
        mount()
        compose.onNodeWithText("Crop Calendar").performScrollTo().performClick()
        compose.onNodeWithText("Rabi").performClick()
        compose.onNodeWithText("Indo-Gangetic plains",substring=true).assertIsDisplayed()
    }
    @Test fun soilTileExplainsMissingEstimateEvenBeforeLocationSelection(){
        mount(ForecastUi())
        compose.onNodeWithText("Soil moisture (0–1 cm)").performScrollTo().performClick()
        compose.onNodeWithText("Soil moisture estimate unavailable").assertIsDisplayed()
        compose.onNodeWithText("No hardware is connected",substring=true).performScrollTo().assertIsDisplayed()
    }
    @Test fun soilTileDisplaysModeledValueAndTimestampNotFieldSensorClaim(){
        mount(fixture(0.245))
        compose.onNodeWithText("Soil moisture (0–1 cm)").performScrollTo().performClick()
        compose.onNodeWithText("Open-Meteo estimate: 24.5% by volume",substring=true).assertIsDisplayed()
        compose.onNodeWithText("Conditions at 08:00",substring=true).assertIsDisplayed()
        compose.onNodeWithText("not a field sensor",substring=true).performScrollTo().assertIsDisplayed()
    }
    @Test fun plannerRoutesTheTappedDayWithTheActualProviderAmounts(){
        mount()
        compose.onNodeWithText("Weather Planner").performScrollTo().performClick()
        compose.onNodeWithText("Apr 14, 2026").performScrollTo().performClick()
        compose.onNodeWithText("5 mm").assertIsDisplayed()
    }

    private fun unifiedHeadings() = listOf(
        R.string.wx_unified_sun_moon, R.string.wx_hours, R.string.wx_unified_dayparts,
        R.string.wx_days, R.string.wx_unified_selected_day, R.string.wx_unified_water_balance,
        R.string.wx_unified_soil_profile, R.string.wx_unified_planting_readiness,
        R.string.wx_unified_advice, R.string.wx_unified_radar,
    )

    private fun heading(id: Int): SemanticsNodeInteraction = compose.onNodeWithText(
        compose.activity.getString(id), useUnmergedTree = true,
    )

    private fun assertHeadingNoClipping(id: Int) {
        val node = heading(id).performScrollTo().assertIsDisplayed()
        val layout = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
        org.junit.Assert.assertTrue("No layout for ${compose.activity.resources.getResourceEntryName(id)}", layout.isNotEmpty())
        val issues = layout.flatMap(::textClippingIssues)
        org.junit.Assert.assertTrue("Clipped heading: ${compose.activity.getString(id)}: $issues", issues.isEmpty())
    }

    /** Android native paragraphs have fractional metrics, while the measured
     * Compose text node has integral pixel bounds. Inspect actual line geometry
     * and text coverage with a one-*physical-pixel* rounding allowance, rather
     * than treating TextLayoutResult.hasVisualOverflow as a clipping oracle.
     * No allowance is granted for missing text, exceeded lines or ellipsis. */
    private fun textClippingIssues(result: TextLayoutResult): List<String> = buildList {
        val length = result.layoutInput.text.length
        val count = result.lineCount
        if (count == 0) {
            if (length != 0) add("no rendered lines for $length characters")
        } else {
            if (result.multiParagraph.didExceedMaxLines) add("paragraph exceeded max lines")
            if (result.getLineEnd(count - 1, visibleEnd = false) < length)
                add("last line ends at ${result.getLineEnd(count - 1, false)} of $length")
            repeat(count) { line ->
                if (result.isLineEllipsized(line)) add("line $line ellipsized")
                val left = result.getLineLeft(line)
                val right = result.getLineRight(line)
                val top = result.getLineTop(line)
                val bottom = result.getLineBottom(line)
                if (left < -1f || right > result.size.width + 1f ||
                    top < -1f || bottom > result.size.height + 1f) {
                    add("line $line bounds=($left,$top,$right,$bottom) measured=${result.size} " +
                        "paragraph=${result.multiParagraph.width}x${result.multiParagraph.height} " +
                        "reportedOverflow=${result.hasVisualOverflow}")
                }
            }
        }
    }

    @Test fun clippingGuardRejectsActualEllipsisAndAcceptsWrappedText() {
        val phrase = "Long heading for wrapping"
        compose.setContent {
            MaterialTheme {
                Column {
                    Text(phrase, Modifier.width(48.dp), maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Text(phrase, Modifier.width(150.dp))
                }
            }
        }
        // Inspect separately because both nodes intentionally carry the same text.
        val nodes = compose.onAllNodesWithText(phrase, useUnmergedTree = true)
        nodes.assertCountEquals(2)
        fun results(index: Int) = mutableListOf<TextLayoutResult>().also { values ->
            nodes[index].performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(values) }
        }.also { org.junit.Assert.assertTrue(it.isNotEmpty()) }
        org.junit.Assert.assertTrue("Actual ellipsis must fail clipping check",
            results(0).flatMap(::textClippingIssues).any { it.contains("ellipsized") || it.contains("exceeded") || it.contains("last line") })
        org.junit.Assert.assertTrue("Visible wrapped text must not be rejected",
            results(1).flatMap(::textClippingIssues).isEmpty())
    }

    /** Snapshot values live only in the test fixture, never in app resources/datastore/API.
     * The existing native real-install smoke covers the separate no-data path. */
    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp-xhdpi")
    fun unifiedWeatherEverySectionReachableAndRadarUnavailableOn320dp() {
        mount(loadedFixture(), markFixture = true)
        unifiedHeadings().forEach(::assertHeadingNoClipping)
        heading(R.string.wx_unified_radar_unavailable).performScrollTo().assertIsDisplayed()
        // The picker and dated model provenance legitimately share the same place name.
        compose.onNodeWithText("Fixture town, Test district, Test", useUnmergedTree = true)
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Fixture town, Test district, Test ·", substring = true, useUnmergedTree = true)
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp-xhdpi")
    fun noLocationHintVisibleBesidePickerOnFirstViewport() {
        mount(ForecastUi())
        compose.onNodeWithTag("weather_location_picker").assertIsDisplayed().assertHasClickAction()
            .assertTextContains(compose.activity.getString(R.string.wx_choose))
        heading(R.string.wx_choose_hint).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp-xhdpi")
    fun pendingLocationStillShowsFallbackOnFirstViewport() {
        mount(ForecastUi(loading = true))
        compose.onNodeWithTag("weather_location_picker").assertIsDisplayed().assertHasClickAction()
            .assertTextContains(compose.activity.getString(R.string.wx_choose))
        heading(R.string.wx_refreshing).assertIsDisplayed()
        heading(R.string.wx_choose_hint).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "hi-rIN-w360dp-h800dp-xhdpi")
    fun unifiedWeatherHindiHeadingsAndUnavailableRadarReachableOn360dp() {
        mount(ForecastUi(), locale = Locale.forLanguageTag("hi-IN"))
        compose.onNodeWithTag("weather_location_picker").assertIsDisplayed().assertHasClickAction()
            .assertTextContains(compose.activity.getString(R.string.wx_choose))
        heading(R.string.wx_choose_hint).assertIsDisplayed()
        unifiedHeadings().forEach(::assertHeadingNoClipping)
        heading(R.string.wx_unified_radar_unavailable).performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp-xhdpi")
    fun savedWeatherFirstCompositionShowsCanonicalLocationAndPendingNotFalseNoForecast() {
        val saved = requireNotNull(fixture().place)
        mount(ForecastUi(place = saved, awaitingSavedForecast = true))
        compose.onNodeWithTag("canonical_weather_dashboard").assertIsDisplayed()
        compose.onNodeWithTag("weather_location_picker").assertIsDisplayed().assertHasClickAction()
            .assertTextContains("Fixture town", substring = true)
        heading(R.string.wx_refreshing).assertIsDisplayed()
        heading(R.string.wx_no_live).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp-xhdpi")
    fun hourlyAndDaypartCardsHaveSeparateReachableCellsOnCompactWidth() {
        mount()
        val hourStrip = compose.onNodeWithTag("weather_hour_cards")
        hourStrip.performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("weather_hour_${start}").assertIsDisplayed()
        hourStrip.performScrollToIndex(11)
        compose.onNodeWithTag("weather_hour_${start.plusHours(11)}").assertIsDisplayed()
        Daypart.entries.forEach { part ->
            compose.onNodeWithTag("weather_daypart_${part.name}").performScrollTo().assertIsDisplayed()
        }
        listOf(R.string.wx_unified_morning, R.string.wx_unified_afternoon,
            R.string.wx_unified_evening, R.string.wx_unified_night).forEach(::assertHeadingNoClipping)
    }

    /** Optional visual evidence in the existing CI render directory. Clearly label
     * all captured pixels as synthetic TEST FIXTURE, not production weather. A
     * screenshot failure is recorded explicitly; behavioral checks above are still
     * independently mandatory on the same components. */
    @Test fun renderUnifiedWeatherTestFixture() {
        val output = System.getProperty("lastchat.renderDir")?.takeIf { it.isNotBlank() } ?: return
        val dir = File(output, "weather-test-fixture").apply { mkdirs() }
        mount(loadedFixture(), markFixture = true)
        val frames = listOf(R.string.wx_current, R.string.wx_unified_sun_moon, R.string.wx_hours,
            R.string.wx_unified_dayparts, R.string.wx_days, R.string.wx_unified_selected_day,
            R.string.wx_unified_water_balance, R.string.wx_unified_soil_profile,
            R.string.wx_unified_planting_readiness, R.string.wx_unified_advice, R.string.wx_unified_radar)
        val failures = mutableListOf<String>()
        frames.forEachIndexed { index, id ->
            val name = "%02d-%s".format(Locale.ROOT, index, compose.activity.resources.getResourceEntryName(id))
            // .performScrollTo() uses actual Compose scroll actions; never replace
            // the tested content with a generated picture.
            heading(id).performScrollTo().assertIsDisplayed()
            compose.waitForIdle()
            runCatching {
                // Robolectric PixelCopy-backed captureToImage() timed out on
                // every frame in run 53143421132. The activity's real View draws
                // into a native bitmap, as other CI visual harnesses do.
                compose.runOnIdle {
                    val view = compose.activity.window.decorView
                    check(view.width > 0 && view.height > 0)
                    val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                    try {
                        view.draw(Canvas(bitmap))
                        val sampledColors = buildSet {
                            for (y in 0 until bitmap.height step maxOf(1, bitmap.height / 40))
                                for (x in 0 until bitmap.width step maxOf(1, bitmap.width / 40))
                                    add(bitmap.getPixel(x, y))
                        }
                        check(sampledColors.size > 4) { "Rendered viewport appears blank" }
                        File(dir, "$name.png").outputStream().use {
                            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                        }
                    } finally { bitmap.recycle() }
                }
            }.onFailure { failures += "$name: ${it::class.simpleName}: ${it.message}" }
        }
        File(dir, "README.txt").writeText("Synthetic TEST FIXTURE only; real Compose renderer; no GPS/API/account. " +
            "Not live readings. Captured ${frames.size - failures.size}/${frames.size} frames.\n" + failures.joinToString("\n"))
        org.junit.Assert.assertTrue("Requested visual fixtures did not render: $failures", failures.isEmpty())
    }

}
