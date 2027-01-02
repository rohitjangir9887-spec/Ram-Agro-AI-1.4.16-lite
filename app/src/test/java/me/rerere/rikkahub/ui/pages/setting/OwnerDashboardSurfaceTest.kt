package me.rerere.rikkahub.ui.pages.setting

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.util.Locale
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.context.LocalSettings
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w320dp-h640dp-xhdpi")
class OwnerDashboardSurfaceTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val approved = "https://owner.example.com/admin/"

    @Test fun settingsEntryRemainsNavigableWhenServiceNotConfigured() {
        var opened = 0
        ui.setContent {
            CompositionLocalProvider(LocalSettings provides Settings()) {
                MaterialTheme {
                    OwnerDashboardSettingsEntry("", PaddingValues(), hapticsEnabled = false) { opened++ }
                }
            }
        }
        ui.onNodeWithText(ui.activity.getString(R.string.owner_dashboard_disconnected)).assertExists()
        ui.onNodeWithText(ui.activity.getString(R.string.owner_dashboard_title)).performClick()
        assertEquals(1, opened)
    }

    @Test fun blankOrUnsafeUrlIsDisclosedAndOpenActionDisabled() {
        var opened = false
        ui.setContent {
            MaterialTheme {
                OwnerDashboardAccessContent(
                    configuredUrl = "https://127.0.0.1/admin/",
                    openInBrowser = { opened = true; true },
                )
            }
        }
        ui.onNodeWithText(ui.activity.getString(R.string.owner_dashboard_disconnected)).assertExists()
        ui.onNodeWithText(ui.activity.getString(R.string.owner_dashboard_open))
            .performScrollTo().assertIsNotEnabled()
        assertFalse(opened)
    }

    @Test fun configuredPortalRequiresSignInAndOpensOnlyOnExplicitTap() {
        val calls = mutableListOf<String>()
        ui.setContent {
            MaterialTheme {
                OwnerDashboardAccessContent(approved, openInBrowser = { calls += it; false })
            }
        }
        ui.onNodeWithText(ui.activity.getString(R.string.owner_dashboard_configured)).assertExists()
        ui.onNodeWithText(ui.activity.getString(R.string.owner_dashboard_sign_in)).assertExists()
        assertTrue(calls.isEmpty())
        ui.onNodeWithText(ui.activity.getString(R.string.owner_dashboard_open))
            .performScrollTo().assertIsEnabled().performClick()
        ui.runOnIdle { assertEquals(listOf(approved), calls) }
        ui.onNodeWithText(ui.activity.getString(R.string.owner_dashboard_open_failed))
            .performScrollTo().assertExists()
    }

    @Test fun externalIntentHasOnlyApprovedAddressAndNoPrivilegeOrPersonalPayload() {
        val intent = requireNotNull(ownerDashboardIntent(approved))
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals(approved, intent.dataString)
        assertEquals(setOf(Intent.CATEGORY_BROWSABLE), intent.categories)
        assertNull(intent.component)
        assertNull(intent.extras)
        assertNull(intent.clipData)
        assertNull(intent.`package`)
        assertEquals(0, intent.flags)
        assertNull(ownerDashboardIntent(""))
        assertNull(ownerDashboardIntent("https://owner.example.com/admin/?role=owner"))
    }

    @Test fun unavailableBrowserOrSecurityDenialCannotCrashOrLaunchUnsafeLink() {
        var calls = 0
        val absentBrowser = object : ContextWrapper(ui.activity) {
            override fun startActivity(intent: Intent) {
                calls++
                throw ActivityNotFoundException("fixture")
            }
        }
        assertFalse(openOwnerDashboard(absentBrowser, ""))
        assertEquals(0, calls)
        assertFalse(openOwnerDashboard(absentBrowser, approved))
        assertEquals(1, calls)
        val denied = object : ContextWrapper(ui.activity) {
            override fun startActivity(intent: Intent) = throw SecurityException("fixture")
        }
        assertFalse(openOwnerDashboard(denied, approved))
    }

    @Test fun hindiLabelsAreAvailableForOwnerAccessAndDisconnectedState() {
        val localized = ui.activity.createConfigurationContext(
            Configuration(ui.activity.resources.configuration).apply { setLocale(Locale("hi", "IN")) },
        )
        assertEquals("एडमिन डैशबोर्ड", localized.getString(R.string.owner_dashboard_title))
        assertEquals("मालिक का डैशबोर्ड जुड़ा नहीं है", localized.getString(R.string.owner_dashboard_disconnected))
        assertEquals("सुरक्षित डैशबोर्ड खोलें", localized.getString(R.string.owner_dashboard_open))
    }
}
