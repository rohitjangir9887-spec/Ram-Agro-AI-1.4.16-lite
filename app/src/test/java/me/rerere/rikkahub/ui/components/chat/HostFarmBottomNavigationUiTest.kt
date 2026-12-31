package me.rerere.rikkahub.ui.components.chat

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.ramagro.ai.FarmEntry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Real compact host bar with isolated callbacks; no network, GPS, camera or external launch. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w320dp-h640dp-xhdpi")
class HostFarmBottomNavigationUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun compactBarShowsFiveLabelsAndOpensOnlyTheirTypedDestinations() {
        val opened = mutableListOf<FarmEntry>()
        var homeClicks = 0
        ui.setContent {
            MaterialTheme {
                HostFarmBottomNavigation(onFarmEntry = { opened += it }, onHome = { homeClicks++ })
            }
        }
        ui.onNodeWithTag("host_farm_bottom_navigation").assertIsDisplayed()
        HostFarmNavItem.entries.forEach { item ->
            val node = ui.onNodeWithTag("host_farm_nav_${item.name.lowercase()}")
            node.assertIsDisplayed().assertHasClickAction()
            node.assertTextContains(ui.activity.getString(item.labelRes))
            if (item == HostFarmNavItem.Home) node.assertIsSelected()
            node.performClick()
        }
        ui.runOnIdle {
            assertEquals(1, homeClicks)
            assertEquals(listOf(FarmEntry.SavedRecords, FarmEntry.CropObservation, FarmEntry.Tools, FarmEntry.Profile), opened)
        }
    }
}
