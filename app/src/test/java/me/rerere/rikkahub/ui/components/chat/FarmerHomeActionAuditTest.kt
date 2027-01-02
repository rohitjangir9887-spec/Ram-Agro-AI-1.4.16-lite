package me.rerere.rikkahub.ui.components.chat

import android.app.Application
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.ramagro.ai.FarmEntry
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.NewChatContentStyle
import me.rerere.rikkahub.data.datastore.NewChatHeaderStyle
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.ui.context.LocalChatAnimationsEnabled
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Real host Home composable; isolated fake callbacks, no stored place, no weather network or GPS. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w320dp-h640dp-xhdpi")
class FarmerHomeActionAuditTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val opened = mutableListOf<FarmEntry>()
    private var weatherOpened = 0
    private var draft: String? = null

    @Before fun mount() {
        // Robolectric application storage only; no real device/user state.
        ui.activity.getSharedPreferences("lastchat_weather_v1", Context.MODE_PRIVATE)
            .edit().clear().commit()
        ui.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalChatAnimationsEnabled provides false) {
                    NewChatContent(
                        assistant = Assistant(name = "Fixture"),
                        headerStyle = NewChatHeaderStyle.GREETING,
                        contentStyle = NewChatContentStyle.ACTIONS,
                        onTemplateClick = { draft = it },
                        onWeather = { weatherOpened++ },
                        onFarmEntry = { opened += it },
                    )
                }
            }
        }
    }

    @Test fun everyFarmCardOnSmallPhoneOpensItsExplicitRouteAndAdviceUsesOnlyMainDraft() {
        val routes = linkedMapOf(
            R.string.fh_map to FarmEntry.FieldMap,
            R.string.fh_crop to FarmEntry.CropObservation,
            R.string.fh_calendar to FarmEntry.CropCalendar,
            R.string.fh_irrigation to FarmEntry.RainIrrigation,
            R.string.fh_fertilizer to FarmEntry.Fertilizer,
            R.string.fh_seed to FarmEntry.SeedWater,
            R.string.fh_schemes to FarmEntry.GovtSchemes,
            R.string.fh_records to FarmEntry.SavedRecords,
            R.string.fh_my_farms to FarmEntry.MyFarms,
        )
        routes.forEach { (label, expected) ->
            ui.onNodeWithText(ui.activity.getString(label)).performScrollTo().assertHasClickAction().performClick()
            ui.runOnIdle { assertEquals(expected, opened.last()) }
        }
        ui.onNodeWithText(ui.activity.getString(R.string.fh_advice)).performScrollTo().performClick()
        ui.runOnIdle {
            assertEquals(routes.values.toList(), opened)
            assertEquals(ui.activity.getString(R.string.fh_crop_advice_prompt) + " ", draft)
            assertFalse(opened.contains(FarmEntry.CropAdvice))
            assertEquals(0, weatherOpened)
        }
    }

    @Test fun unsetWeatherOffersSeparateLocationConsentAndManualEntry() {
        ui.onNodeWithTag("home_weather_hero").assertExists()
        ui.onNodeWithTag("home_weather_refresh").assertIsNotEnabled()
        ui.onNodeWithTag("home_weather_use_location").performScrollTo().assertHasClickAction()
        ui.onNodeWithTag("home_weather_manual_location").performScrollTo().assertHasClickAction().performClick()
        ui.runOnIdle {
            assertEquals(1, weatherOpened)
            assertTrue(opened.isEmpty())
            assertNull(draft)
        }
    }
    @Test fun farmToolPairsMatchSizeAndAllLabelsFitOnSmallPhone() {
        val tiles = listOf(
            R.string.fh_calendar to R.string.fh_calendar_sub,
            R.string.fh_irrigation to R.string.fh_irrigation_sub,
            R.string.fh_fertilizer to R.string.fh_fertilizer_sub,
            R.string.fh_seed to R.string.fh_seed_sub,
            R.string.fh_schemes to R.string.fh_schemes_sub,
            R.string.fh_advice to R.string.fh_advice_sub,
            R.string.fh_records to R.string.fh_records_sub,
            R.string.fh_my_farms to R.string.fh_my_farms_sub,
        )
        tiles.chunked(2).forEach { pair ->
            val a = ui.onNodeWithTag("farm_home_tile_${pair[0].first}")
            a.performScrollTo().assertHasClickAction()
            if (pair.size == 2) {
                val b = ui.onNodeWithTag("farm_home_tile_${pair[1].first}")
                b.assertHasClickAction()
                val left = a.getUnclippedBoundsInRoot()
                val right = b.getUnclippedBoundsInRoot()
                assertEquals(left.right.value - left.left.value, right.right.value - right.left.value, 0.5f)
                assertEquals(left.bottom.value - left.top.value, right.bottom.value - right.top.value, 0.5f)
                assertEquals(left.top.value, right.top.value, 0.5f)
            }
            pair.forEach { (title, subtitle) ->
                listOf(title, subtitle).forEach { label ->
                    val results = mutableListOf<TextLayoutResult>()
                    ui.onNodeWithText(ui.activity.getString(label), useUnmergedTree = true)
                        .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
                    assertTrue("$label has no text layout", results.isNotEmpty())
                    val layoutDetails = results.map {
                        "size=${it.size}, paragraph=${it.multiParagraph.width}x${it.multiParagraph.height}, " +
                            "lines=${it.lineCount}, widthOverflow=${it.didOverflowWidth}, heightOverflow=${it.didOverflowHeight}, " +
                            "constraints=${it.layoutInput.constraints}, softWrap=${it.layoutInput.softWrap}, maxLines=${it.layoutInput.maxLines}"
                    }
                    assertTrue("${ui.activity.resources.getResourceEntryName(label)} ($label) must wrap without clipping: $layoutDetails", results.none { it.hasVisualOverflow })
                }
            }
        }
    }
    @Test fun quickActionsAllowTypingWithoutStartingSpeechAndLinkToReports() {
        ui.onNodeWithText("Speak").performScrollTo().assertHasClickAction()
        ui.onNodeWithText("Type").performScrollTo().performClick()
        ui.runOnIdle { assertEquals("", draft) }
        ui.onNodeWithTag("home_previous_checks").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf(FarmEntry.SavedRecords), opened) }
    }

    @Test fun seeDetailsUsesOnlyCanonicalWeatherCallbackOnce() {
        ui.onNodeWithTag("home_forecast_entry", useUnmergedTree = true)
            .performScrollTo().assertHasClickAction().performClick()
        ui.runOnIdle {
            assertEquals(1, weatherOpened)
            assertTrue(opened.isEmpty())
            assertNull(draft)
        }
    }

    @Test fun mapPrecedesWeatherAndEveryCompactMetricRemainsReachable() {
        val map = ui.onNodeWithTag("farm_home_tile_${R.string.fh_map}")
        val weather = ui.onNodeWithTag("home_weather_hero")
        map.performScrollTo().assertHasClickAction()
        assertTrue(map.getUnclippedBoundsInRoot().top < weather.getUnclippedBoundsInRoot().top)
        val labels = listOf(R.string.fh_humidity, R.string.fh_wind, R.string.fh_metric_rain_chance,
            R.string.fh_metric_soil, R.string.fh_metric_recent_rain, R.string.fh_metric_daylight)
        labels.forEach { label ->
            val metric = ui.onNodeWithTag("home_weather_metric_$label", useUnmergedTree = true)
            metric.performScrollTo().assertIsDisplayed()
            ui.onNodeWithText(ui.activity.getString(label), useUnmergedTree = true).assertIsDisplayed()
        }
        ui.onNodeWithTag("home_forecast_entry", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        assertEquals(3, homeWeatherMetricColumns(376f, 1f))
        assertEquals(2, homeWeatherMetricColumns(264f, 1f))
        assertEquals(1, homeWeatherMetricColumns(264f, 2f))
    }
}
