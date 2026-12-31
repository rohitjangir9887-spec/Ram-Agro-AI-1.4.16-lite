package me.rerere.rikkahub.ui.theme

import me.rerere.rikkahub.BuildConfig
import me.rerere.rikkahub.FarmerEditionPolicy

/** Only missing appearance preferences use edition defaults. Stored choices always win. */
internal data class HostThemeDefaults(
    val colorMode: ColorMode,
    val dynamicColor: Boolean,
    val presetId: String,
) {
    fun colorModeOrDefault(stored: String?): ColorMode =
        ColorMode.entries.firstOrNull { it.name == stored } ?: colorMode

    fun dynamicColorOrDefault(stored: Boolean?): Boolean = stored ?: dynamicColor

    fun presetIdOrDefault(stored: String?): String = stored ?: presetId
}

internal fun hostThemeDefaults(flavor: String = BuildConfig.FLAVOR): HostThemeDefaults =
    if (FarmerEditionPolicy.allowsLegacyIntegration(flavor)) {
        HostThemeDefaults(ColorMode.SYSTEM, true, PresetThemes.first().id)
    } else {
        HostThemeDefaults(ColorMode.DARK, false, "black")
    }
