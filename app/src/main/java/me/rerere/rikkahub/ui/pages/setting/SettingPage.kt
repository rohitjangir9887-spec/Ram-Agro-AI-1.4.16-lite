package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.Role
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Agriculture
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.isNotConfigured
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.nav.OneUITopAppBar
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.hooks.HapticPattern
import me.rerere.rikkahub.ui.hooks.rememberPremiumHaptics
import me.rerere.rikkahub.ui.pages.chat.openFarmTools
import me.rerere.rikkahub.ui.pages.onboarding.DevicePermissionPrefs
import me.rerere.rikkahub.ui.pages.setting.components.SettingGroupItem
import me.rerere.rikkahub.ui.pages.setting.components.SettingsGroup
import org.koin.androidx.compose.koinViewModel

@Composable
fun SettingPage(
    vm: SettingVM = koinViewModel(),
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val navController = LocalNavController.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val lazyListState = rememberLazyListState()
    val mainSettingItemPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)
    val activeAssistant = settings.getCurrentAssistant()
    val defaultAssistantName = stringResource(R.string.assistant_page_default_assistant)
    var showAssistantSelection by remember { mutableStateOf(false) }
    if (showAssistantSelection) {
        // Selecting the default never changes an existing conversation or its unsent draft.
        AlertDialog(
            onDismissRequest = { showAssistantSelection = false },
            title = { Text(stringResource(R.string.settings_active_character)) },
            text = {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                    items(settings.assistants, key = { it.id.toString() }) { assistant ->
                        val selected = activeAssistant.id == assistant.id
                        ListItem(
                            headlineContent = { Text(assistant.name.ifBlank { defaultAssistantName }) },
                            trailingContent = { RadioButton(selected = selected, onClick = null) },
                            modifier = Modifier.selectable(selected = selected, role = Role.RadioButton,
                                onClick = {
                                    vm.updateSettings(
                                        afterPersist = { showAssistantSelection = false },
                                        onError = {
                                            android.widget.Toast.makeText(context,
                                                context.getString(R.string.settings_character_save_failed),
                                                android.widget.Toast.LENGTH_SHORT).show()
                                        },
                                    ) { latest ->
                                        if (latest.assistants.any { it.id == assistant.id }) latest.copy(assistantId = assistant.id)
                                        else latest
                                    }
                                })
                        )
                    }
                }
            },
            dismissButton = { TextButton(onClick = { showAssistantSelection = false }) { Text(stringResource(R.string.cancel)) } },
            confirmButton = {},
        )
    }

    var permRevision by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) permRevision++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val (readyCount, totalCount) = remember(context, permRevision) {
        DevicePermissionPrefs.coreReadyCount(context)
    }

    Scaffold(
        topBar = {
            OneUITopAppBar(
                title = stringResource(if (me.rerere.rikkahub.FarmerEditionPolicy.legacyIntegrationEnabled) R.string.settings else R.string.farmer_settings_title),
                scrollBehavior = scrollBehavior,
                navigationIcon = { BackButton() },
                actions = {
                    if (me.rerere.rikkahub.FarmerEditionPolicy.legacyIntegrationEnabled && settings.developerMode) {
                        IconButton(onClick = { navController.navigate(Screen.Developer) }) {
                            Icon(Icons.Rounded.Build, stringResource(R.string.developer))
                        }
                    }
                },
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = lazyListState,
            contentPadding = innerPadding,
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            if (me.rerere.rikkahub.FarmerEditionPolicy.legacyIntegrationEnabled && settings.isNotConfigured()) {
                item("api_warning") {
                    AnimatedVisibility(visible = true, enter = fadeIn() + slideInVertically { -it / 4 }) {
                        ProviderConfigWarningCard(navController)
                    }
                }
            }

            // Permissions & Connections (central unified hub)
            item("permissions") {
                SettingsGroup(title = stringResource(R.string.device_permission_title)) {
                    SettingGroupItem(
                        title = stringResource(R.string.device_permission_title),
                        subtitle = if (readyCount == totalCount) stringResource(R.string.device_permission_all_ready)
                        else stringResource(R.string.device_permission_progress, readyCount, totalCount),
                        icon = { Icon(Icons.Rounded.Shield, null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary) },
                        trailing = {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (readyCount == totalCount) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                else MaterialTheme.colorScheme.surfaceContainerHighest,
                            ) {
                                Text(
                                    text = "$readyCount/$totalCount",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (readyCount == totalCount) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        },
                        contentPadding = mainSettingItemPadding,
                        onClick = { navController.navigate(Screen.SettingAndroidIntegration) },
                    )
                }
            }

            // This entry never grants owner access: actual identity and MFA live on the separate server.
            item("owner_dashboard") {
                OwnerDashboardSettingsEntry(
                    configuredUrl = me.rerere.rikkahub.BuildConfig.OWNER_DASHBOARD_URL,
                    contentPadding = mainSettingItemPadding,
                    onClick = { navController.navigate(Screen.SettingOwnerDashboard) { launchSingleTop = true } },
                )
            }

            // Agriculture & Weather Section
            item("agriculture") {
                SettingsGroup(title = stringResource(R.string.settings_group_agriculture)) {
                    SettingGroupItem(
                        title = stringResource(R.string.settings_item_weather),
                        subtitle = stringResource(R.string.settings_item_weather_desc),
                        icon = { Icon(Icons.Rounded.WbSunny, null, modifier = Modifier.size(20.dp)) },
                        contentPadding = mainSettingItemPadding,
                        onClick = { navController.navigate(Screen.Weather) { launchSingleTop = true } },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.settings_item_farm_tools),
                        subtitle = stringResource(R.string.settings_item_farm_tools_desc),
                        icon = { Icon(Icons.Rounded.Agriculture, null, modifier = Modifier.size(20.dp)) },
                        contentPadding = mainSettingItemPadding,
                        onClick = { openFarmTools(context) },
                    )
                }
            }

            // Farmer edition has one simple AI service entry; owner diagnostics are reached
            // explicitly from its connection action, never via the old top-level model/character list.
            if (!me.rerere.rikkahub.FarmerEditionPolicy.legacyIntegrationEnabled) item("farmer_ai_service") {
                SettingsGroup(title = stringResource(R.string.farmer_ai_service)) {
                    SettingGroupItem(title = stringResource(R.string.farmer_ai_service),
                        subtitle = stringResource(R.string.farmer_ai_automatic),
                        icon = { Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(20.dp)) },
                        contentPadding = mainSettingItemPadding,
                        onClick = { navController.navigate(Screen.SettingModels) })
                }
            }
            if (!me.rerere.rikkahub.FarmerEditionPolicy.legacyIntegrationEnabled) item("smart_scan_settings") {
                SmartScanSettingsSection()
            }
            if (me.rerere.rikkahub.FarmerEditionPolicy.legacyIntegrationEnabled) item("models_services") {
                SettingsGroup(title = stringResource(R.string.setting_page_model_and_services)) {
                    SettingGroupItem(
                        title = stringResource(R.string.settings_active_character),
                        subtitle = activeAssistant.name.ifBlank { defaultAssistantName },
                        icon = { Icon(Icons.Rounded.Group, null, modifier = Modifier.size(20.dp)) },
                        contentPadding = mainSettingItemPadding,
                        onClick = { showAssistantSelection = true },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.settings_edit_active_character),
                        subtitle = activeAssistant.name.ifBlank { defaultAssistantName },
                        icon = { Icon(Icons.Rounded.Tune, null, modifier = Modifier.size(20.dp)) },
                        contentPadding = mainSettingItemPadding,
                        onClick = { navController.navigate(Screen.AssistantDetail(id = activeAssistant.id.toString())) },
                    )
                    SettingGroupItem(
                        title = stringResource(if (me.rerere.rikkahub.FarmerEditionPolicy.legacyIntegrationEnabled) R.string.setting_page_default_model else R.string.farmer_ai_service),
                        icon = { Icon(Icons.Rounded.AccountTree, null, modifier = Modifier.size(20.dp)) },
                        contentPadding = mainSettingItemPadding,
                        onClick = { navController.navigate(Screen.SettingModels) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_providers),
                        icon = { Icon(Icons.Rounded.Cloud, null, modifier = Modifier.size(20.dp)) },
                        contentPadding = mainSettingItemPadding,
                        onClick = { navController.navigate(Screen.SettingProvider) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_assistant),
                        subtitle = stringResource(R.string.setting_page_assistant_desc),
                        icon = { Icon(Icons.Rounded.Group, null, modifier = Modifier.size(20.dp)) },
                        contentPadding = mainSettingItemPadding,
                        onClick = { navController.navigate(Screen.Assistant) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_search_service),
                        subtitle = stringResource(R.string.setting_page_search_service_desc),
                        icon = { Icon(Icons.Rounded.Search, null, modifier = Modifier.size(20.dp)) },
                        contentPadding = mainSettingItemPadding,
                        onClick = { navController.navigate(Screen.SettingSearch) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.settings_item_skills),
                        icon = { Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(20.dp)) },
                        contentPadding = mainSettingItemPadding,
                        onClick = { navController.navigate(Screen.SettingSkills) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.settings_item_lorebooks),
                        icon = { Icon(Icons.Rounded.MenuBook, null, modifier = Modifier.size(20.dp)) },
                        contentPadding = mainSettingItemPadding,
                        onClick = { navController.navigate(Screen.SettingLorebooks) },
                    )
                }
            }

            // General Display & Theme Section
            item("general") {
                SettingsGroup(title = stringResource(if (me.rerere.rikkahub.FarmerEditionPolicy.legacyIntegrationEnabled)
                    R.string.setting_page_general_settings else R.string.farmer_general_settings)) {
                    if (!me.rerere.rikkahub.FarmerEditionPolicy.legacyIntegrationEnabled) FarmerLanguageSetting()
                    SettingGroupItem(
                        title = stringResource(if (me.rerere.rikkahub.FarmerEditionPolicy.legacyIntegrationEnabled) R.string.setting_page_display_setting else R.string.farmer_display_settings),
                        icon = { Icon(Icons.Rounded.Tune, null, modifier = Modifier.size(20.dp)) },
                        contentPadding = mainSettingItemPadding,
                        onClick = { navController.navigate(Screen.SettingDisplay) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.settings_item_ui_custom),
                        icon = { Icon(Icons.Rounded.Palette, null, modifier = Modifier.size(20.dp)) },
                        contentPadding = mainSettingItemPadding,
                        onClick = { navController.navigate(Screen.SettingUICustomization) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.settings_item_fonts),
                        icon = { Icon(Icons.Rounded.FontDownload, null, modifier = Modifier.size(20.dp)) },
                        contentPadding = mainSettingItemPadding,
                        onClick = { navController.navigate(Screen.SettingFonts) },
                    )
                }
            }

            // Data Section
            item("data") {
                SettingsGroup(title = stringResource(if (me.rerere.rikkahub.FarmerEditionPolicy.legacyIntegrationEnabled) R.string.setting_page_data_settings else R.string.farmer_data_storage)) {
                    SettingGroupItem(
                        title = stringResource(if (me.rerere.rikkahub.FarmerEditionPolicy.legacyIntegrationEnabled) R.string.setting_page_chat_storage else R.string.farmer_chat_storage),
                        icon = { Icon(Icons.Rounded.Storage, null, modifier = Modifier.size(20.dp)) },
                        contentPadding = mainSettingItemPadding,
                        onClick = { navController.navigate(Screen.SettingChatStorage) },
                    )
                    LegacyScheduledTaskSetting(mainSettingItemPadding)
                }
            }

            // About Section
            item("about") {
                SettingsGroup(title = stringResource(if (me.rerere.rikkahub.FarmerEditionPolicy.legacyIntegrationEnabled) R.string.setting_page_about else R.string.farmer_about)) {
                    SettingGroupItem(
                        title = stringResource(if (me.rerere.rikkahub.FarmerEditionPolicy.legacyIntegrationEnabled) R.string.setting_page_about else R.string.farmer_about),
                        icon = { Icon(Icons.Rounded.Info, null, modifier = Modifier.size(20.dp)) },
                        contentPadding = mainSettingItemPadding,
                        onClick = { navController.navigate(Screen.SettingAbout) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ProviderConfigWarningCard(navController: NavHostController) {
    Card(
        onClick = { navController.navigate(Screen.SettingProvider) },
        shape = me.rerere.rikkahub.ui.theme.AppShapes.CardLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.setting_page_config_api_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Text(
                    text = stringResource(R.string.setting_page_config_api_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f),
                )
            }
        }
    }
}

@Composable
fun SettingItem(
    navController: NavHostController,
    title: @Composable () -> Unit,
    description: @Composable () -> Unit,
    icon: @Composable () -> Unit,
    link: Screen? = null,
    onClick: () -> Unit = {},
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptics = rememberPremiumHaptics()

    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.97f else 1f,
        animationSpec = spring(dampingRatio = 0.5f, stiffness = 400f),
        label = "setting_scale",
    )
    val alpha by animateFloatAsState(
        targetValue = if (isPressed) 0.8f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 300f),
        label = "setting_alpha",
    )

    Surface(
        onClick = {
            haptics.perform(HapticPattern.Tick)
            if (link != null) navController.navigate(link)
            onClick()
        },
        interactionSource = interactionSource,
        modifier = Modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
            this.alpha = alpha
        },
    ) {
        ListItem(
            headlineContent = { title() },
            supportingContent = { description() },
            leadingContent = { icon() },
        )
    }
}
