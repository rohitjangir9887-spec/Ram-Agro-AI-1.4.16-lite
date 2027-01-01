package me.rerere.rikkahub.ui.pages.onboarding

import android.app.Application
import android.app.NotificationManager
import android.app.NotificationChannel
import android.content.ComponentName
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.ramagro.ai.FarmEntry
import com.ramagro.ai.FarmHostSetup
import me.rerere.rikkahub.BuildConfig
import me.rerere.rikkahub.FarmerEditionPolicy
import me.rerere.rikkahub.R
import me.rerere.rikkahub.phoneuse.PhoneUseManager
import me.rerere.rikkahub.ui.pages.chat.farmToolsLaunchIntent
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
class FarmerPermissionSurfaceTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun oldPermissionFlagTypesDoNotCrashOrImplyConsent() {
        val ctx = ui.activity
        val prefs = ctx.getSharedPreferences("ram_agro_permission_ledger", android.content.Context.MODE_PRIVATE)
        prefs.edit().putString("attempted_camera", "old").putInt("skipped_location", 1)
            .putInt("setup_reviewed", 1).putString("nvidia_reviewed", "true").apply()
        assertFalse(DevicePermissionPrefs.hasAttempted(ctx, DevicePermissionPrefs.KEY_CAMERA))
        assertFalse(DevicePermissionPrefs.skipped(ctx, DevicePermissionPrefs.KEY_LOCATION))
        assertFalse(DevicePermissionPrefs.isSetupReviewed(ctx))
        assertFalse(DevicePermissionPrefs.isNvidiaReviewed(ctx))
        DevicePermissionPrefs.markAttempted(ctx, DevicePermissionPrefs.KEY_CAMERA)
        assertTrue(DevicePermissionPrefs.hasAttempted(ctx, DevicePermissionPrefs.KEY_CAMERA))
        prefs.edit().clear().apply()
    }

    @Test fun inaccessiblePermissionLedgerDoesNotCrashOrGrantAccess() {
        val ctx = ui.activity
        val broken = object : android.content.ContextWrapper(ctx) {
            override fun getApplicationContext(): android.content.Context = this
            override fun getSharedPreferences(name: String?, mode: Int): android.content.SharedPreferences {
                throw SecurityException("unavailable")
            }
        }
        DevicePermissionPrefs.rememberStep(broken, "BATTERY")
        DevicePermissionPrefs.markAttempted(broken, DevicePermissionPrefs.KEY_CAMERA)
        DevicePermissionPrefs.markSkipped(broken, DevicePermissionPrefs.KEY_LOCATION)
        DevicePermissionPrefs.markNvidiaReviewed(broken)
        DevicePermissionPrefs.markSetupReviewed(broken)
        assertNull(DevicePermissionPrefs.openStep(broken))
        assertFalse(DevicePermissionPrefs.hasAttempted(broken, DevicePermissionPrefs.KEY_CAMERA))
        assertFalse(DevicePermissionPrefs.isNvidiaReviewed(broken))
        assertFalse(DevicePermissionPrefs.isSetupReviewed(broken))
    }
    @Test fun batteryReviewUsesSettingsNotAnExemptionRequest() {
        val ctx = ui.activity
        val intents = DevicePermissionPrefs.batteryReviewIntents(ctx)
        assertEquals(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, intents.first().action)
        assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intents.last().action)
        assertEquals(ctx.packageName, intents.last().data?.schemeSpecificPart)
        assertFalse(intents.any { it.action == android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS })
        val direct = DevicePermissionPrefs.batteryAppInfoIntent(ctx)
        assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, direct.action)
        assertEquals(ctx.packageName, direct.data?.schemeSpecificPart)
        assertEquals(intents.last().action, direct.action)
        assertEquals(intents.last().data, direct.data)
    }
    @Test fun observedGrantThenRevokedDoesNotReadAsNeverAsked() {
        val ctx = ui.activity
        val key = "test_observed_camera"
        val permission = android.Manifest.permission.CAMERA
        assertEquals(OptionalPermissionStatus.GRANTED, DevicePermissionPrefs.status(ctx, key, true, permission))
        assertEquals(OptionalPermissionStatus.REVOKED, DevicePermissionPrefs.status(ctx, key, false, permission))
    }

    @Test fun permissionCheckpointNeverRepresentsAnAndroidGrant() {
        val ctx = ui.activity
        DevicePermissionPrefs.rememberStep(ctx, "CAMERA")
        assertEquals("CAMERA", DevicePermissionPrefs.openStep(ctx))
        assertFalse(DevicePermissionPrefs.hasAttempted(ctx, DevicePermissionPrefs.KEY_CAMERA))
        DevicePermissionPrefs.markSetupReviewed(ctx)
        assertNull(DevicePermissionPrefs.openStep(ctx))
        assertTrue(DevicePermissionPrefs.isSetupReviewed(ctx))
    }

    @Test fun stableDoesNotRegisterEnabledLegacySystemComponents() {
        val legacy = BuildConfig.FLAVOR != "stable"
        assertEquals(legacy, FarmerEditionPolicy.legacyIntegrationEnabled)
        assertEquals(legacy, PhoneUseManager.isSupported)
        val pm = ui.activity.packageManager
        val pkg = ui.activity.packageName
        if (!legacy) {
            val permissions = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
            assertFalse("android.permission.REQUEST_INSTALL_PACKAGES" in permissions)
            assertFalse("android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" in permissions)
        }
        val prefix = "me.rerere.rikkahub."
        for (suffix in listOf("phoneuse.PhoneUseAccessibilityService", "service.AssistantNotificationListener",
            "service.assist.LastChatVoiceInteractionService", "service.assist.LastChatVoiceInteractionSessionService",
            "service.assist.LastChatRecognitionService")) {
            val info = pm.getServiceInfo(ComponentName(pkg, prefix + suffix), PackageManager.MATCH_DISABLED_COMPONENTS)
            assertEquals(suffix, legacy, info.enabled)
        }
        for (suffix in listOf("ui.activity.AssistantOverlayActivity", "ui.activity.TextSelectionActivity")) {
            val info = pm.getActivityInfo(ComponentName(pkg, prefix + suffix), PackageManager.MATCH_DISABLED_COMPONENTS)
            assertEquals(suffix, legacy, info.enabled)
        }
        assertTrue(pm.getActivityInfo(ComponentName(pkg, prefix + "ui.activity.FarmAskHostActivity"), 0).enabled)
    }

    @Test fun farmerCorePanelExcludesLegacyPermissionAndEmailRows() {
        ui.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    DevicePermissionSetupPanel(showAdvanced = false, hapticsEnabled = false)
                }
            }
        }
        for (id in listOf(R.string.device_permission_notifications, R.string.device_permission_location,
            R.string.device_permission_camera, R.string.device_permission_storage,
            R.string.device_permission_battery, R.string.device_permission_public_map)) {
            ui.onNodeWithText(ui.activity.getString(id)).assertExists()
        }
        for (id in listOf(R.string.device_permission_section_advanced, R.string.device_permission_notification_access,
            R.string.device_permission_email_note, R.string.assistant_overlay_set_default,
            R.string.text_selection_try_it, R.string.assistant_overlay_auto_stt)) {
            ui.onNodeWithText(ui.activity.getString(id)).assertDoesNotExist()
        }
    }

    @Test fun batteryAppInfoAlternativeIsAvailableWithoutASettingsFailure() {
        ui.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    DevicePermissionSetupPanel(showAdvanced = false, hapticsEnabled = false)
                }
            }
        }
        if (!FarmerEditionPolicy.legacyIntegrationEnabled) {
            ui.onNodeWithText(ui.activity.getString(R.string.device_permission_battery))
                .performScrollTo().performClick()
        }
        ui.onNodeWithText(ui.activity.getString(R.string.wizard_bg_allow_btn)).assertExists()
        ui.onNodeWithText(ui.activity.getString(R.string.device_permission_battery_app_info))
            .performScrollTo().assertIsDisplayed()
    }

    @Test fun compactAiRowRevealsActionButDoesNotOpenConnectionUntilExplicitTap() {
        var openCount = 0
        ui.setContent {
            MaterialTheme {
                FarmerPermissionAIConnection(keySaved = true, actionLabel = "Manage test connection") { openCount++ }
            }
        }
        ui.onNodeWithText(ui.activity.getString(R.string.device_permission_ai_connection)).performClick()
        ui.onNodeWithText("Manage test connection").assertExists()
        assertEquals(0, openCount)
        ui.onNodeWithText("Manage test connection").performClick()
        assertEquals(1, openCount)
    }

    @Test fun notificationChannelsAreReadOnlyAndSeparateFromRuntimeGrant() {
        val context = ui.activity
        val manager = context.getSystemService(NotificationManager::class.java)
        val testId = "permission-ledger-test-channel"
        manager.deleteNotificationChannel(testId)
        assertEquals(DevicePermissionPrefs.ChannelStatus.NOT_CREATED, DevicePermissionPrefs.channelStatus(context, testId))
        assertNull(manager.getNotificationChannel(testId))
        manager.createNotificationChannel(NotificationChannel(testId, "Fixture", NotificationManager.IMPORTANCE_NONE))
        assertEquals(DevicePermissionPrefs.ChannelStatus.BLOCKED, DevicePermissionPrefs.channelStatus(context, testId))
        manager.deleteNotificationChannel(testId)
    }

    @Test fun settingsDefaultToolsAndDrawerExplicitToolsOpenSameCanonicalDirectory() {
        val fromSettings = farmToolsLaunchIntent(ui.activity)
        val fromDrawer = farmToolsLaunchIntent(ui.activity, FarmEntry.Tools)
        assertEquals(fromDrawer.component, fromSettings.component)
        assertEquals(FarmEntry.Tools.name, fromSettings.getStringExtra(FarmEntry.EXTRA))
        assertEquals(fromDrawer.getStringExtra(FarmEntry.EXTRA), fromSettings.getStringExtra(FarmEntry.EXTRA))
        assertTrue(fromSettings.getBooleanExtra(FarmHostSetup.EMBEDDED_EXTRA, false))
        assertEquals(FarmEntry.Home.name, farmToolsLaunchIntent(ui.activity, FarmEntry.Home).getStringExtra(FarmEntry.EXTRA))
        val rainfall = farmToolsLaunchIntent(ui.activity, FarmEntry.RainIrrigation)
        val canonicalWeather = me.rerere.rikkahub.ui.activity.FarmWeatherHostActivity.launchIntent(ui.activity)
        assertEquals("me.rerere.rikkahub.ui.activity.FarmWeatherHostActivity", rainfall.component?.className)
        assertEquals(canonicalWeather.component, rainfall.component)
        assertTrue((rainfall.flags and android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0)
        assertNull(rainfall.data)
        assertNull(rainfall.extras) // never forward exact coordinates, consent, or raw route extras
    }
}
