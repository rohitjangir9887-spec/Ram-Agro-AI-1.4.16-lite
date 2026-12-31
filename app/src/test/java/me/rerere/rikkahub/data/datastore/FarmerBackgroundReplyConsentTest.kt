package me.rerere.rikkahub.data.datastore

import kotlinx.serialization.json.Json
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FarmerBackgroundReplyConsentTest {
    private fun normalize(display: DisplaySetting): DisplaySetting =
        Settings(displaySetting = display).normalizeLiteAgricultureCapabilities().displaySetting

    @Test
    fun oldDefaultTrueCannotGrantConsent() {
        val old = Json.decodeFromString(DisplaySetting.serializer(), """{"keepRepliesRunningInBackground":true}""")
        assertTrue(old.keepRepliesRunningInBackground)
        assertFalse(old.farmerBackgroundReplyOptIn)
        assertFalse(normalize(old).keepRepliesRunningInBackground)
        assertFalse(normalize(DisplaySetting()).keepRepliesRunningInBackground)
    }

    @Test
    fun explicitOptInSurvivesSerializationAndRepeatedNormalization() {
        val enabled = normalize(DisplaySetting(farmerBackgroundReplyOptIn = true))
        val decoded = Json.decodeFromString(DisplaySetting.serializer(), Json.encodeToString(DisplaySetting.serializer(), enabled))
        assertTrue(normalize(decoded).keepRepliesRunningInBackground)
        assertTrue(normalize(decoded).farmerBackgroundReplyOptIn)
    }

    @Test
    fun explicitOptOutCannotBeUndoneByLegacyFlag() {
        val enabled = normalize(DisplaySetting(farmerBackgroundReplyOptIn = true))
        val disabled = normalize(enabled.copy(farmerBackgroundReplyOptIn = false))
        assertFalse(disabled.keepRepliesRunningInBackground)
        assertFalse(normalize(disabled).farmerBackgroundReplyOptIn)
        assertFalse(disabled.sttReplaceModelIcon)
    }

    @Test
    fun explicitConsentAndUnrelatedDisplayEditsMergeWithoutUndoingOptOut() {
        val base = normalize(DisplaySetting())
        val latest = base.copy(enableUIHaptics = false)
        val enabled = normalize(mergeSettingsValue(base, base.copy(farmerBackgroundReplyOptIn = true), latest))
        assertTrue(enabled.keepRepliesRunningInBackground)
        assertFalse(enabled.enableUIHaptics)
        val concurrent = enabled.copy(checkForUpdates = false)
        val disabled = normalize(mergeSettingsValue(enabled, enabled.copy(farmerBackgroundReplyOptIn = false), concurrent))
        assertFalse(disabled.keepRepliesRunningInBackground)
        assertFalse(disabled.checkForUpdates)
    }
}
