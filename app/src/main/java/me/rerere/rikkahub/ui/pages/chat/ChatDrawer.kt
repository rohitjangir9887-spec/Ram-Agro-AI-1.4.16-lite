package me.rerere.rikkahub.ui.pages.chat

import me.rerere.rikkahub.ui.theme.LocalDarkMode

import android.widget.Toast
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.RadioButton
import androidx.compose.material.icons.rounded.Language
import com.ramagro.ai.FarmHostSetup
import com.ramagro.ai.FarmEntry
import com.ramagro.ai.data.local.UserPrefsStore
import com.ramagro.ai.data.local.normalizeFarmerDisplayName
import me.rerere.rikkahub.utils.getActivity
import androidx.core.net.toUri
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ripple
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavHostController
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Person
import androidx.compose.ui.platform.testTag
import androidx.compose.material.icons.rounded.Agriculture
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.getAssistantById
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import me.rerere.rikkahub.data.model.Avatar
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.service.ChatPersistenceMode
import me.rerere.rikkahub.ui.components.ui.Greeting
import me.rerere.rikkahub.ui.components.ui.Tooltip
import me.rerere.rikkahub.ui.components.ui.UIAvatar
import me.rerere.rikkahub.ui.components.nav.LastChatModalDrawerSheet
import me.rerere.rikkahub.ui.components.nav.LastChatDrawerAction
import me.rerere.rikkahub.ui.components.nav.LastChatSettingsIcon
import me.rerere.rikkahub.ui.components.nav.LastChatBarChartIcon
import me.rerere.rikkahub.ui.components.nav.LastChatDrawerQuickAction
import me.rerere.rikkahub.ui.components.nav.LastChatDrawerQuickActionGroup

import me.rerere.rikkahub.ui.hooks.rememberAvatarShape
import me.rerere.rikkahub.ui.hooks.ChatInputState
import me.rerere.rikkahub.ui.hooks.EditStateContent
import me.rerere.rikkahub.ui.hooks.HapticPattern
import me.rerere.rikkahub.ui.hooks.rememberIsPlayStoreVersion
import me.rerere.rikkahub.ui.hooks.rememberPremiumHaptics
import me.rerere.rikkahub.ui.hooks.useEditState
import me.rerere.rikkahub.ui.modifier.onClick
import me.rerere.rikkahub.utils.navigateToChatPage
import me.rerere.rikkahub.utils.toDp
import me.rerere.rikkahub.BuildConfig
import me.rerere.rikkahub.utils.Version
import me.rerere.rikkahub.utils.onSuccess
import coil3.compose.AsyncImage
import kotlin.uuid.Uuid

@Composable
fun ChatDrawerContent(
    navController: NavHostController,
    vm: ChatVM,
    settings: Settings,
    current: Conversation,
    inputState: ChatInputState,
    activePersistenceMode: ChatPersistenceMode,
    drawerState: androidx.compose.material3.DrawerState? = null,  // Optional for animated close
    presentation: ChatDrawerPresentation = ChatDrawerPresentation.Modal,
    collapsedWidth: Dp = 320.dp,
    expandedWidth: Dp = 600.dp,
    onCollapseRequest: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val toaster = me.rerere.rikkahub.ui.context.LocalToaster.current
    val isPlayStore = rememberIsPlayStoreVersion()
    val currentAssistant = settings.getAssistantById(current.assistantId) ?: settings.getCurrentAssistant()
    val farmerPrefs = remember(context.applicationContext) { UserPrefsStore(context.applicationContext) }
    val savedFarmerName by farmerPrefs.displayNameFlow.collectAsStateWithLifecycle(initialValue = null)
    val hostNickname = normalizeFarmerDisplayName(settings.displaySetting.userNickname)
    val displayName = savedFarmerName ?: hostNickname
    // Migrate a legacy host name once; never overwrite or reinsert a name cleared in Farm Profile.
    LaunchedEffect(hostNickname) {
        try {
            farmerPrefs.seedFarmerNameIfAbsent(hostNickname)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // The existing host display name remains visible if optional migration cannot be stored.
        }
    }

    // Search expansion state - hoisted here so drawer width can animate
    var showLanguagePicker by remember { mutableStateOf(false) }
    var pendingLanguage by remember { mutableStateOf(FarmHostSetup.language(context) ?: "en") }
    var isSearchExpanded by remember(vm) { mutableStateOf(false) }
    val drawerWidth by animateDpAsState(
        targetValue = if (isSearchExpanded) expandedWidth else collapsedWidth,
        animationSpec = if (isSearchExpanded) {
            spring(dampingRatio = 0.8f, stiffness = 400f)
        } else {
            androidx.compose.animation.core.tween(durationMillis = 250, easing = androidx.compose.animation.core.FastOutSlowInEasing)
        },
        label = "drawer_width"
    )

    val conversations = vm.conversations.collectAsLazyPagingItems()
    val searchQuery by vm.searchQuery.collectAsStateWithLifecycle()

    val conversationJobs by vm.conversationJobs.collectAsStateWithLifecycle(
        initialValue = emptyMap(),
    )
    var completedGenerationIds by remember { mutableStateOf(emptySet<Uuid>()) }
    val viewingConversationId by rememberUpdatedState(current.id)

    LaunchedEffect(vm) {
        vm.generationDoneFlow.collect { conversationId ->
            completedGenerationIds = completedGenerationIdsAfterDone(
                currentCompleted = completedGenerationIds,
                finishedConversationId = conversationId,
                viewingConversationId = viewingConversationId,
            )
        }
    }
    LaunchedEffect(current.id) {
        completedGenerationIds = completedGenerationIds - current.id
    }
    LaunchedEffect(conversationJobs.keys.toSet()) {
        completedGenerationIds = completedGenerationIds - conversationJobs.keys
    }

    val recentlyRestoredIds by vm.recentlyRestoredIds.collectAsStateWithLifecycle()

    fun dismissDrawerAfterSelection() {
        when (presentation) {
            ChatDrawerPresentation.Modal -> drawerState?.let { state ->
                scope.launch { state.close() }
            }

            ChatDrawerPresentation.PermanentPane -> onCollapseRequest?.invoke()
        }
    }

    // 昵称编辑状态
    val nicknameEditState = useEditState<String> { newNickname ->
        val name = normalizeFarmerDisplayName(newNickname)
        scope.launch {
            try {
                farmerPrefs.setFarmerName(name)
                vm.updateSettings { latest -> latest.copy(displaySetting = latest.displaySetting.copy(userNickname = name)) }
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                Toast.makeText(context, context.getString(R.string.drawer_name_save_failed), Toast.LENGTH_SHORT).show()
            }
        }
    }

    val drawerContent: @Composable () -> Unit = {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 用户头像和昵称自定义区域
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val headerActionColor = MaterialTheme.colorScheme.surfaceContainerHighest
                UIAvatar(
                    name = displayName.ifBlank { stringResource(R.string.drawer_farmer_default_name) },
                    value = settings.displaySetting.userAvatar,
                    onUpdate = { newAvatar ->
                        vm.updateSettings { settings -> settings.copy(
                                displaySetting = settings.displaySetting.copy(
                                    userAvatar = newAvatar
                                )
                            ) }
                    },
                    modifier = Modifier.size(50.dp),
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = displayName.ifBlank { stringResource(R.string.drawer_farmer_default_name) },
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("drawer_farmer_name").clickable {
                                nicknameEditState.open(displayName)
                            }
                    )
                    }
                    Greeting(
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium
                        ),
                        assistant = currentAssistant
                    )
                }

                if (onCollapseRequest != null) {
                    DrawerAction(
                        icon = {
                            Icon(Icons.Rounded.ChevronLeft, null)
                        },
                        label = stringResource(R.string.activity_timeline_collapse),
                        onClick = onCollapseRequest,
                        containerColor = headerActionColor,
                        size = 42.dp
                    )
                }
            }

            ConversationList(
                current = current,
                conversations = conversations,
                conversationJobs = conversationJobs.keys,
                completedGenerationIds = completedGenerationIds,
                recentlyRestoredIds = recentlyRestoredIds,
                searchQuery = searchQuery,
                onSearchQueryChange = { vm.updateSearchQuery(it) },
                isSearchExpanded = isSearchExpanded,
                onSearchExpandedChange = { isSearchExpanded = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                onClick = {
                    completedGenerationIds = completedGenerationIds - it.id
                    // Only pass search query if the match was from message content (not title)
                    // This scrolls to the matching message; for title matches, just open normally
                    val selectedSearchQuery = searchQuery.ifBlank { null }
                    val titleMatches = selectedSearchQuery != null &&
                        it.title.contains(selectedSearchQuery, ignoreCase = true)
                    vm.updateSearchQuery("")
                    isSearchExpanded = false
                    navigateToChatPage(
                        navController,
                        it.id,
                        searchQuery = if (titleMatches) null else selectedSearchQuery,
                    )
                    dismissDrawerAfterSelection()
                },
                onRegenerateTitle = {
                    vm.generateTitle(it, true)
                },
                onEditTitle = { conversation, title ->
                    vm.updateConversationTitle(conversation, title)
                },
                onDelete = {
                    vm.deleteConversation(it)
                    toaster.show(
                        message = context.getString(R.string.conversation_deleted),
                        duration = me.rerere.rikkahub.data.deletion.DESTRUCTIVE_UNDO_WINDOW_MS,
                        action = me.rerere.rikkahub.ui.components.ui.ToastAction(
                            label = context.getString(R.string.undo),
                            onClick = {
                                if (!vm.undoDeleteConversation(it.id)) {
                                    toaster.show(
                                        message = context.getString(R.string.undo_no_longer_available),
                                        type = me.rerere.rikkahub.ui.components.ui.ToastType.Error,
                                    )
                                }
                            }
                        )
                    )
                    if (it.id == current.id) {
                        navigateToChatPage(navController)
                        dismissDrawerAfterSelection()
                    }
                },
                onPin = {
                    vm.updatePinnedStatus(it)
                },
                // Drawer shortcuts (visibility handled by ConversationList)
                quickActions = {
                    val haptics = rememberPremiumHaptics()
                    LastChatDrawerQuickActionGroup {
                        val directoryColor = if (LocalDarkMode.current) Color(0xFF20362C) else Color(0xFFE3F3E7)
                        val directoryInk = if (LocalDarkMode.current) Color(0xFFE0FFE7) else Color(0xFF204E36)
                        // Single, prominent route to the existing native tools directory.
                        Surface(
                            onClick = {
                                haptics.perform(HapticPattern.Tick)
                                openFarmTools(context, FarmEntry.Tools)
                                dismissDrawerAfterSelection()
                            },
                            color = directoryColor,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().testTag("drawer_all_agro_features"),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                Icon(Icons.Rounded.Apps, null, tint = directoryInk, modifier = Modifier.size(24.dp))
                                Text(
                                    text = stringResource(R.string.drawer_all_agro_features),
                                    color = directoryInk,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        LastChatDrawerQuickAction(
                            label = stringResource(R.string.wx_drawer),
                            onClick = {
                                navController.navigate(Screen.Weather) { launchSingleTop = true }
                                dismissDrawerAfterSelection()
                            },
                            onHaptic = { haptics.perform(HapticPattern.Tick) },
                            icon = { Icon(Icons.Rounded.WbSunny, null, modifier = Modifier.size(24.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                            modifier = Modifier.testTag("drawer_weather"),
                        )
                        LastChatDrawerQuickAction(
                            label = stringResource(R.string.drawer_crop_scanner),
                            onClick = { openFarmTools(context, FarmEntry.CropObservation); dismissDrawerAfterSelection() },
                            onHaptic = { haptics.perform(HapticPattern.Tick) },
                            icon = { Icon(Icons.Rounded.CenterFocusStrong, null, modifier = Modifier.size(24.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                            modifier = Modifier.testTag("drawer_crop_scanner"),
                        )
                        LastChatDrawerQuickAction(
                            label = stringResource(R.string.drawer_my_farms_crops),
                            onClick = { openFarmTools(context, FarmEntry.MyFarms); dismissDrawerAfterSelection() },
                            onHaptic = { haptics.perform(HapticPattern.Tick) },
                            icon = { Icon(Icons.Rounded.Map, null, modifier = Modifier.size(24.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                            modifier = Modifier.testTag("drawer_my_farms_crops"),
                        )
                        LastChatDrawerQuickAction(
                            label = stringResource(R.string.drawer_library),
                            onClick = {
                                navController.navigate(Screen.ChatPhotoLibrary) { launchSingleTop = true }
                                dismissDrawerAfterSelection()
                            },
                            onHaptic = { haptics.perform(HapticPattern.Tick) },
                            icon = { Icon(Icons.Rounded.Image, null, modifier = Modifier.size(24.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                            modifier = Modifier.testTag("drawer_library"),
                        )
                    }
                },
                bottomContentPadding = 138.dp,
                bottomContent = {
                    Column(
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 8.dp).zIndex(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val profileHaptics = rememberPremiumHaptics()
                        LastChatDrawerQuickAction(
                            label = stringResource(R.string.drawer_farm_profile),
                            onClick = { openFarmTools(context, FarmEntry.Profile); dismissDrawerAfterSelection() },
                            onHaptic = { profileHaptics.perform(HapticPattern.Tick) },
                            icon = { Icon(Icons.Rounded.Person, null, modifier = Modifier.size(24.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                            modifier = Modifier.testTag("drawer_farm_profile"),
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            val itemColor = MaterialTheme.colorScheme.surfaceContainerHighest
                            LastChatDrawerQuickAction(
                                label = stringResource(R.string.settings),
                                onClick = {
                                    navController.navigate(Screen.Setting) { launchSingleTop = true }
                                    dismissDrawerAfterSelection()
                                },
                                onHaptic = { profileHaptics.perform(HapticPattern.Tick) },
                                icon = { LastChatSettingsIcon(contentDescription = null) },
                                modifier = Modifier.weight(1f).testTag("drawer_settings"),
                            )
                            DrawerGenericalShortcut(
                                assistantName = currentAssistant.name,
                                visible = drawerState?.isOpen != false,
                                onClick = {
                                    navController.navigate(Screen.AssistantDetail(id = currentAssistant.id.toString())) { launchSingleTop = true }
                                    dismissDrawerAfterSelection()
                                },
                            )
                            DrawerAction(
                                icon = { Icon(Icons.Rounded.Language, contentDescription = null) },
                                label = stringResource(R.string.drawer_app_language),
                                onClick = {
                                    pendingLanguage = FarmHostSetup.language(context) ?: "en"
                                    showLanguagePicker = true
                                },
                                containerColor = itemColor,
                                size = 42.dp,
                            )
                        }
                    }
                },
            )

            if (showLanguagePicker) {
                AlertDialog(
                    onDismissRequest = { showLanguagePicker = false },
                    title = { Text(stringResource(R.string.drawer_app_language)) },
                    text = {
                        Column {
                            listOf("hi" to "हिन्दी", "en" to "English").forEach { (code, label) ->
                                Row(
                                    Modifier.fillMaxWidth().selectable(selected = pendingLanguage == code,
                                        onClick = { pendingLanguage = code }).padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(selected = pendingLanguage == code, onClick = null)
                                    Spacer(Modifier.width(12.dp))
                                    Text(label)
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            if (FarmHostSetup.saveLanguage(context, pendingLanguage)) {
                                ChatSessionDraftStore.put(current.id, inputState.toDraft())
                                showLanguagePicker = false
                                context.getActivity()?.recreate()
                            } else Toast.makeText(context, R.string.drawer_app_language_save_failed, Toast.LENGTH_SHORT).show()
                        }) { Text(stringResource(R.string.save)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showLanguagePicker = false }) { Text(stringResource(R.string.cancel)) }
                    },
                )
            }

        }
    }

    // 昵称编辑对话框
    when (presentation) {
        ChatDrawerPresentation.Modal -> {
            LastChatModalDrawerSheet(
                modifier = Modifier.widthIn(max = drawerWidth),
            ) {
                drawerContent()
            }
        }

        ChatDrawerPresentation.PermanentPane -> {
            Surface(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(drawerWidth)
                    .statusBarsPadding()
                    .padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
                shape = RoundedCornerShape(32.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 1.dp,
            ) {
                drawerContent()
            }
        }
    }

    nicknameEditState.EditStateContent { nickname, onUpdate ->
        AlertDialog(
            onDismissRequest = {
                nicknameEditState.dismiss()
            },
            title = {
                Text(stringResource(R.string.chat_page_edit_nickname))
            },
            text = {
                OutlinedTextField(
                    value = nickname,
                    onValueChange = onUpdate,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.chat_page_nickname_placeholder)) },
                    shape = me.rerere.rikkahub.ui.theme.AppShapes.InputField
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        nicknameEditState.confirm()
                    }
                ) {
                    Text(stringResource(R.string.chat_page_save))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        nicknameEditState.dismiss()
                    }
                ) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            }
        )
    }
}

enum class ChatDrawerPresentation {
    Modal,
    PermanentPane
}

@Composable
fun CollapsedChatSideRail(
    current: Conversation,
    settings: Settings,
    onExpand: () -> Unit,
    onOpenImageGen: () -> Unit,
    onOpenStatistics: () -> Unit,
    onOpenWeather: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAssistant: () -> Unit,
    vm: ChatVM,
    modifier: Modifier = Modifier,
) {
    val railContext = LocalContext.current
    val currentAssistant = settings.getAssistantById(current.assistantId) ?: settings.getCurrentAssistant()
    val defaultAssistantName = stringResource(R.string.assistant_page_default_assistant)
    val assistantName = currentAssistant.name.ifEmpty { defaultAssistantName }
    val isPlayStore = rememberIsPlayStoreVersion()

    Surface(
        modifier = modifier
            .fillMaxHeight()
            .width(80.dp)
            .statusBarsPadding()
            .padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
        shape = me.rerere.rikkahub.ui.theme.AppShapes.ButtonPill,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DrawerAction(
                icon = { Icon(Icons.Rounded.ChevronRight, null) },
                label = stringResource(R.string.activity_timeline_expand),
                onClick = onExpand,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                size = 48.dp
            )
            Column(
                modifier = Modifier.clip(me.rerere.rikkahub.ui.theme.AppShapes.CardMedium),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                DrawerAction(
                    icon = { Icon(Icons.Rounded.WbSunny, null) },
                    label = stringResource(R.string.wx_drawer),
                    onClick = onOpenWeather,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(10.dp),
                    size = 48.dp
                )
                DrawerAction(
                    icon = { Icon(Icons.Rounded.Agriculture, null) },
                    label = stringResource(R.string.drawer_all_agro_features),
                    onClick = { openFarmTools(railContext, FarmEntry.Tools) },
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(10.dp),
                    size = 48.dp
                )
            }

            Spacer(Modifier.weight(1f))

            DrawerAction(
                icon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                label = stringResource(R.string.drawer_farm_profile),
                onClick = { openFarmTools(railContext, FarmEntry.Profile) },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                size = 48.dp
            )
            DrawerAction(
                icon = { LastChatSettingsIcon(contentDescription = null) },
                label = stringResource(R.string.settings),
                onClick = onOpenSettings,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                size = 48.dp
            )
            DrawerGenericalShortcut(
                assistantName = assistantName,
                visible = true,
                onClick = onOpenAssistant,
            )
        }
    }
}

/** Familiar stock mark is a shortcut, never a saved assistant avatar mutation. */
@Composable
internal fun DrawerGenericalShortcut(
    assistantName: String,
    visible: Boolean,
    onClick: () -> Unit,
) {
    val label = stringResource(R.string.settings_edit_active_character) +
        " · " + assistantName.ifBlank { stringResource(R.string.assistant_page_default_assistant) }
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val animate = visible && lifecycleState.isAtLeast(Lifecycle.State.RESUMED) &&
        android.animation.ValueAnimator.areAnimatorsEnabled() &&
        !me.rerere.rikkahub.ui.motion.LocalMotionPolicy.current.reduceMotion
    val stockMark = remember { Avatar.Animated.defaultGenerical() }
    val haptics = rememberPremiumHaptics()
    LastChatDrawerAction(
        onClick = onClick,
        onHaptic = { haptics.perform(HapticPattern.Pop) },
        modifier = Modifier.testTag("drawer_generical_details")
            .semantics { contentDescription = label },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        size = 48.dp,
    ) { containerSize, _ ->
        Tooltip(tooltip = { Text(label) }) {
            Box(Modifier.size(containerSize), contentAlignment = Alignment.Center) {
                CompositionLocalProvider(me.rerere.rikkahub.ui.components.avatar.animated.LocalAvatarAnimate provides animate) {
                    UIAvatar(name = assistantName, value = stockMark, modifier = Modifier.size(34.dp))
                }
            }
        }
    }
}

@Composable
private fun DrawerAction(
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
    label: String,
    onClick: () -> Unit,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    shape: Shape = CircleShape,
    size: Dp = 42.dp,
) {
    val haptics = rememberPremiumHaptics()
    LastChatDrawerAction(
        onClick = onClick,
        onHaptic = { haptics.perform(HapticPattern.Pop) },
        modifier = modifier.semantics { contentDescription = label },
        containerColor = containerColor,
        shape = shape,
        size = size,
    ) {
        containerSize, iconSize ->
        Tooltip(tooltip = { Text(label) }) {
            Box(
                modifier = Modifier.size(containerSize),
                contentAlignment = Alignment.Center,
            ) {
                Box(modifier = Modifier.size(iconSize)) {
                    icon()
                }
            }
        }
    }
}

/** Bottom bar of the expanded drawer: character name (opens the picker) + avatar. */
@Composable
internal fun DrawerAssistantPill(
    assistantName: String,
    avatar: Avatar,
    containerColor: Color,
    avatarSize: Dp,
    onNameClick: () -> Unit,
    onAvatarClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = containerColor,
        shape = me.rerere.rikkahub.ui.theme.AppShapes.ButtonPill,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onNameClick),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = assistantName,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            val avatarIsMark = avatar is Avatar.Animated
            Box(
                modifier = Modifier
                    .size(avatarSize)
                    .then(
                        // Animated marks float free (no crop); an unbounded ripple
                        // stands in for the shape.
                        if (avatarIsMark) {
                            Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = ripple(bounded = false, radius = avatarSize / 2 + 4.dp),
                                onClick = onAvatarClick,
                            )
                        } else {
                            Modifier
                                .clip(rememberAvatarShape(false))
                                .clickable(onClick = onAvatarClick)
                        }
                    ),
                contentAlignment = Alignment.Center,
            ) {
                DrawerAvatarVisual(
                    name = assistantName,
                    avatar = avatar,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

/** Character button at the bottom of the collapsed side rail. */
@Composable
internal fun DrawerRailAssistantButton(
    assistantName: String,
    avatar: Avatar,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (avatar is Avatar.Animated) {
        // Animated mark: no circular surface clipping it; it floats like in chat.
        Box(
            modifier = modifier
                .size(48.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(bounded = false, radius = 28.dp),
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center
        ) {
            DrawerAvatarVisual(
                name = assistantName,
                avatar = avatar,
                modifier = Modifier.size(40.dp),
            )
        }
    } else {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = Color.Transparent,
            modifier = modifier.size(48.dp)
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                DrawerAvatarVisual(
                    name = assistantName,
                    avatar = avatar,
                    modifier = Modifier.fillMaxSize(),
                    forceCircle = true
                )
            }
        }
    }
}

@Composable
private fun DrawerAvatarVisual(
    name: String,
    avatar: Avatar,
    modifier: Modifier = Modifier,
    forceCircle: Boolean = false
) {
    val shapeModifier = if (avatar is Avatar.Animated) {
        modifier // floating mark — do not circle-crop
    } else {
        modifier.clip(if (forceCircle) CircleShape else rememberAvatarShape(false))
    }
    Box(
        modifier = shapeModifier,
        contentAlignment = Alignment.Center
    ) {
        when (avatar) {
            is Avatar.Image -> {
                AsyncImage(
                    model = avatar.url,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }

            is Avatar.Resource -> {
                AsyncImage(
                    model = avatar.id,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }

            is Avatar.Emoji -> {
                Text(
                    text = avatar.content,
                    style = MaterialTheme.typography.titleLarge
                )
            }

            is Avatar.Animated -> {
                me.rerere.rikkahub.ui.components.avatar.animated.AnimatedMarkAvatar(
                    shapeId = avatar.shape,
                    eyeType = avatar.eyeType,
                    colorHex = avatar.colorHex,
                    colorPreset = avatar.colorPreset,
                    eyeColorHex = avatar.eyeColorHex,
                eyeShade = avatar.eyeShade,
                    isLoading = false,
                    modifier = Modifier.fillMaxSize()
                )
            }

            is Avatar.Dummy -> {
                Text(
                    text = name
                        .ifBlank { "A" }
                        .take(1)
                        .uppercase(),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                )
            }
        }
    }
}
