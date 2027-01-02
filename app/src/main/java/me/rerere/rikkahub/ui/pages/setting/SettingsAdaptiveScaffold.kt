package me.rerere.rikkahub.ui.pages.setting

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.adaptive.currentWindowDpSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import me.rerere.rikkahub.ui.pages.chat.openFarmTools
import me.rerere.rikkahub.FarmerEditionPolicy
import androidx.compose.material.icons.rounded.Agriculture
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.components.nav.LocalBackButtonVisible
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.hooks.HapticPattern
import me.rerere.rikkahub.ui.hooks.rememberPremiumHaptics
import me.rerere.rikkahub.ui.components.settings.LastChatSettingsNavigationPane
import me.rerere.rikkahub.ui.components.settings.LastChatSettingsPaneEntry
import me.rerere.rikkahub.ui.components.settings.LastChatSettingsPaneGroup

val LocalSettingsWideLayout = staticCompositionLocalOf { false }

private var settingsPaneScrollIndex = 0
private var settingsPaneScrollOffset = 0
private var lastSettingsPaneSelected: SettingsDestination? = null

enum class SettingsDestination {
    Display,
    Assistants,
    PromptInjections,
    Models,
    Providers,
    ProviderModels,
    Search,
    Tts,
    Mcp,
    Web,
    AndroidIntegration,
    Backup,
    BackupWebDav,
    BackupLocal,
    ChatStorage,
    Lorebooks,
    Skills,
    AdditionalContext,
    About,
    Fonts,
    UiCustomization,
    RpOptimizations,
    Workspaces,
    FarmTools,
    Weather,
    OwnerDashboard,
}

@Composable
fun AdaptiveSettingsScaffold(
    selected: SettingsDestination,
    modifier: Modifier = Modifier,
    compactContent: (@Composable () -> Unit)? = null,
    detailContent: @Composable () -> Unit,
) {
    val windowSize = currentWindowDpSize()
    val useWideLayout = windowSize.width >= 840.dp && windowSize.height >= 600.dp
    val navController = LocalNavController.current

    if (!useWideLayout) {
        compactContent?.invoke() ?: detailContent()
        return
    }

    BackHandler {
        handleSettingsPaneBack(navController)
    }

    Row(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        CompositionLocalProvider(LocalSettingsWideLayout provides true) {
            SettingsNavigationPane(selected = selected)
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxHeight()
                    .widthIn(max = 900.dp)
                    .fillMaxWidth()
            ) {
                CompositionLocalProvider(
                    LocalBackButtonVisible provides false,
                    LocalSettingsWideLayout provides true,
                ) {
                    detailContent()
                }
            }
        }
    }
}

@Composable
private fun SettingsNavigationPane(
    selected: SettingsDestination,
    navController: NavHostController = LocalNavController.current,
) {
    val groups = settingsPaneGroups()
    val context = LocalContext.current
    var displayedSelected by remember { mutableStateOf(lastSettingsPaneSelected ?: selected) }
    val selectedMain = displayedSelected.mainDestination()
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = settingsPaneScrollIndex,
        initialFirstVisibleItemScrollOffset = settingsPaneScrollOffset,
    )

    LaunchedEffect(selected) {
        displayedSelected = selected
        lastSettingsPaneSelected = selected
    }

    LaunchedEffect(listState) {
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.collect { (index, offset) ->
            settingsPaneScrollIndex = index
            settingsPaneScrollOffset = offset
        }
    }

    val haptics = rememberPremiumHaptics()
    LastChatSettingsNavigationPane(
        groups = settingsPaneGroupsForRenderer(groups),
        selectedId = displayedSelected.name,
        selectedMainId = selectedMain.name,
        title = stringResource(if (FarmerEditionPolicy.legacyIntegrationEnabled) R.string.settings else R.string.farmer_settings_title),
        listState = listState,
        onBack = { handleSettingsPaneBack(navController) },
        onHaptic = { haptics.perform(HapticPattern.Pop) },
        onNavigate = { destinationId ->
            findSettingsPaneEntry(groups, destinationId)?.let { destination ->
                if (destination.destination == SettingsDestination.FarmTools) openFarmTools(context)
                else navigateSettingsPane(navController, destination)
            }
        },
    )
}

private data class SettingsPaneEntry(
    val destination: SettingsDestination,
    val titleRes: Int,
    val descriptionRes: Int?,
    val icon: ImageVector,
    val screen: Screen,
    val children: List<SettingsPaneEntry> = emptyList(),
)

private data class SettingsPaneGroup(
    val titleRes: Int,
    val entries: List<SettingsPaneEntry>,
)

@Composable
private fun settingsPaneGroupsForRenderer(
    groups: List<SettingsPaneGroup>,
): List<LastChatSettingsPaneGroup> = buildList {
    for (group in groups) {
        add(
            LastChatSettingsPaneGroup(
                id = group.titleRes.toString(),
                title = stringResource(group.titleRes),
                entries = buildList {
                    for (entry in group.entries) add(entry.forRenderer())
                },
            )
        )
    }
}

@Composable
private fun SettingsPaneEntry.forRenderer(): LastChatSettingsPaneEntry =
    LastChatSettingsPaneEntry(
        id = destination.name,
        title = stringResource(titleRes),
        description = descriptionRes?.let { stringResource(it) },
        icon = icon,
        children = buildList {
            for (child in children) add(child.forRenderer())
        },
    )

private fun findSettingsPaneEntry(
    groups: List<SettingsPaneGroup>,
    destinationId: String,
): SettingsPaneEntry? {
    fun SettingsPaneEntry.find(): SettingsPaneEntry? {
        if (destination.name == destinationId) return this
        for (child in children) child.find()?.let { return it }
        return null
    }
    for (group in groups) {
        for (entry in group.entries) entry.find()?.let { return it }
    }
    return null
}

private fun navigateSettingsPane(
    navController: NavHostController,
    entry: SettingsPaneEntry,
) {
    navController.navigate(entry.screen) {
        launchSingleTop = true
    }
}

private fun handleSettingsPaneBack(navController: NavHostController) {
    val currentRoute = navController.currentBackStackEntry?.destination?.route.orEmpty()
    val parent = settingsDetailParent(currentRoute)
    if (parent != null) {
        navController.navigate(parent) {
            launchSingleTop = true
        }
        return
    }

    repeat(24) {
        val route = navController.currentBackStackEntry?.destination?.route
        if (!isSettingsPaneRoute(route)) {
            return
        }
        if (!navController.popBackStack()) {
            return
        }
    }
}

private fun settingsDetailParent(route: String): Screen? {
    return when {
        route.contains("SettingProviderDetail") -> if (FarmerEditionPolicy.legacyIntegrationEnabled) Screen.SettingProvider else Screen.SettingModels
        route.contains("SettingTTSProviderDetail") -> Screen.SettingTTS
        route.contains("SettingSkillDetail") -> Screen.SettingSkills()
        route.contains("SettingAdditionalContextCreate") -> Screen.SettingAdditionalContext
        route.contains("SettingAdditionalContextDetail") -> Screen.SettingAdditionalContext
        route.contains("SettingLorebookSettings") -> Screen.SettingLorebooks
        route.contains("SettingLorebookDetail") -> Screen.SettingLorebooks
        route.contains("AssistantDetail") -> if (FarmerEditionPolicy.legacyIntegrationEnabled) Screen.Assistant else Screen.SettingDisplay
        else -> null
    }
}

private fun isSettingsPaneRoute(route: String?): Boolean {
    return route != null && (
        route.contains("Setting") ||
            route.contains("Assistant") ||
            route.contains("Backup") ||
            route.contains("Workspace")
        )
}

private fun SettingsDestination.mainDestination(): SettingsDestination {
    return when (this) {
        SettingsDestination.Fonts,
        SettingsDestination.UiCustomization,
        SettingsDestination.RpOptimizations -> SettingsDestination.Display
        SettingsDestination.BackupWebDav,
        SettingsDestination.BackupLocal -> SettingsDestination.Backup
        SettingsDestination.ProviderModels,
        SettingsDestination.Search,
        SettingsDestination.Tts,
        SettingsDestination.Providers -> if (FarmerEditionPolicy.legacyIntegrationEnabled) SettingsDestination.Providers else SettingsDestination.Models
        SettingsDestination.AdditionalContext,
        SettingsDestination.Skills,
        SettingsDestination.Lorebooks -> SettingsDestination.PromptInjections
        else -> this
    }
}

private fun settingsPaneGroups(): List<SettingsPaneGroup> = if (!FarmerEditionPolicy.legacyIntegrationEnabled) listOf(
    SettingsPaneGroup(R.string.farmer_general_settings, listOf(
        SettingsPaneEntry(SettingsDestination.Display, R.string.farmer_display_settings, null, Icons.Rounded.Tune, Screen.SettingDisplay),
        SettingsPaneEntry(SettingsDestination.Fonts, R.string.settings_item_fonts, null, Icons.Rounded.Notes, Screen.SettingFonts),
        SettingsPaneEntry(SettingsDestination.UiCustomization, R.string.settings_item_ui_custom, null, Icons.Rounded.Brush, Screen.SettingUICustomization),
    )),
    SettingsPaneGroup(R.string.settings_group_agriculture, listOf(
        SettingsPaneEntry(SettingsDestination.Weather, R.string.settings_item_weather, null, Icons.Rounded.WbSunny, Screen.Weather),
        // The Farm Tools activity is opened by explicit typed action rather than an unused duplicate page.
        SettingsPaneEntry(SettingsDestination.FarmTools, R.string.settings_item_farm_tools, null, Icons.Rounded.Agriculture, Screen.SettingDisplay),
    )),
    SettingsPaneGroup(R.string.farmer_ai_service, listOf(
        SettingsPaneEntry(SettingsDestination.Models, R.string.farmer_ai_service, null, Icons.Rounded.AutoAwesome, Screen.SettingModels),
        SettingsPaneEntry(SettingsDestination.AndroidIntegration, R.string.device_permission_title, null, Icons.Rounded.PhoneAndroid, Screen.SettingAndroidIntegration),
    )),
    SettingsPaneGroup(R.string.owner_dashboard_group, listOf(
        SettingsPaneEntry(SettingsDestination.OwnerDashboard, R.string.owner_dashboard_title, null,
            Icons.Rounded.Shield, Screen.SettingOwnerDashboard),
    )),
    SettingsPaneGroup(R.string.farmer_data_storage, listOf(
        SettingsPaneEntry(SettingsDestination.ChatStorage, R.string.farmer_chat_storage, null, Icons.Rounded.Storage, Screen.SettingChatStorage),
    )),
    SettingsPaneGroup(R.string.farmer_about, listOf(
        SettingsPaneEntry(SettingsDestination.About, R.string.farmer_about, null, Icons.Rounded.Info, Screen.SettingAbout),
    )),
) else listOf(
    SettingsPaneGroup(R.string.setting_page_general_settings, listOf(
        SettingsPaneEntry(SettingsDestination.Display, R.string.setting_page_display_setting, null, Icons.Rounded.Tune, Screen.SettingDisplay),
    )),
    SettingsPaneGroup(R.string.setting_page_model_and_services, listOf(
        SettingsPaneEntry(SettingsDestination.Models, if (me.rerere.rikkahub.FarmerEditionPolicy.legacyIntegrationEnabled) R.string.setting_page_default_model else R.string.farmer_ai_service, null, Icons.Rounded.AccountTree, Screen.SettingModels),
        SettingsPaneEntry(SettingsDestination.Providers, R.string.setting_page_providers, null, Icons.Rounded.Cloud, Screen.SettingProvider),
        SettingsPaneEntry(SettingsDestination.AndroidIntegration, R.string.device_permission_title, null, Icons.Rounded.PhoneAndroid, Screen.SettingAndroidIntegration),
    )),
    SettingsPaneGroup(R.string.owner_dashboard_group, listOf(
        SettingsPaneEntry(SettingsDestination.OwnerDashboard, R.string.owner_dashboard_title, null,
            Icons.Rounded.Shield, Screen.SettingOwnerDashboard),
    )),
    SettingsPaneGroup(R.string.setting_page_data_settings, listOf(
        SettingsPaneEntry(SettingsDestination.ChatStorage, R.string.setting_page_chat_storage, null, Icons.Rounded.Storage, Screen.SettingChatStorage),
    )),
    SettingsPaneGroup(R.string.setting_page_about, listOf(
        SettingsPaneEntry(SettingsDestination.About, R.string.setting_page_about, null, Icons.Rounded.Info, Screen.SettingAbout),
    )),
)
