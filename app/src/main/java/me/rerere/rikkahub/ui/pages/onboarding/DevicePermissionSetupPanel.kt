package me.rerere.rikkahub.ui.pages.onboarding

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.luminance
import me.rerere.rikkahub.ui.motion.rememberSystemMotionPolicy
import me.rerere.rikkahub.ui.context.LocalChatAnimationsEnabled
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ramagro.ai.FarmPublicMapConsent
import me.rerere.rikkahub.R
import me.rerere.rikkahub.FarmerEditionPolicy
import me.rerere.rikkahub.phoneuse.PhoneAccessibilityPermissionCard
import me.rerere.rikkahub.phoneuse.PhonePermissionStatus
import me.rerere.rikkahub.phoneuse.openPhoneAccessibilitySettings
import me.rerere.rikkahub.phoneuse.rememberPhonePermissionStatus
import me.rerere.rikkahub.service.AssistantNotificationListener
import me.rerere.rikkahub.ui.hooks.HapticPattern
import me.rerere.rikkahub.ui.hooks.rememberPremiumHaptics
import me.rerere.rikkahub.ui.theme.AppShapes
import me.rerere.rikkahub.utils.PermissionChecker
import me.rerere.rikkahub.weather.WeatherAndroid

private fun openPermissionSettings(context: Context, notifications: Boolean) {
    val appSettings = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    val destination = if (notifications) {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    } else appSettings
    runCatching { context.startActivity(destination.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure {
        runCatching { context.startActivity(appSettings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure {
            Toast.makeText(context, R.string.device_permission_open_failed, Toast.LENGTH_LONG).show()
        }
    }
}

private fun openBatterySettings(context: Context) {
    if (!DevicePermissionPrefs.openBatteryReview(context)) {
        Toast.makeText(context, R.string.device_permission_open_failed, Toast.LENGTH_LONG).show()
    }
}

private fun openBatteryAppInfo(context: Context) {
    if (!DevicePermissionPrefs.openBatteryAppInfo(context)) {
        Toast.makeText(context, R.string.device_permission_open_failed, Toast.LENGTH_LONG).show()
    }
}

/**
 * Unified, animated Permissions & Connections hub.
 * - Persists attempted runtime prompts via [DevicePermissionPrefs] so users are not prompted repeatedly.
 * - Supports one-tap batch request for un-attempted core runtime permissions.
 * - Keeps privacy-sensitive optional accesses (Accessibility, Notification Listener) explicitly separate.
 * - Never requests any permission automatically without an explicit user tap.
 */
@Composable
internal fun DevicePermissionSetupPanel(modifier: Modifier = Modifier, firstLaunch: Boolean = false,
    showAdvanced: Boolean = true, hapticsEnabled: Boolean? = null,
    aiConnection: (@Composable () -> Unit)? = null) {
    val legacyAllowed = showAdvanced && FarmerEditionPolicy.legacyIntegrationEnabled
    val compact = !FarmerEditionPolicy.legacyIntegrationEnabled
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = rememberPremiumHaptics(enabled = hapticsEnabled)
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) revision++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationRuntimeSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val notificationsGranted = remember(context, revision) {
        !notificationRuntimeSupported || DevicePermissionPrefs.isPermissionGranted(context, Manifest.permission.POST_NOTIFICATIONS)
    }
    val notificationsEnabled = remember(context, revision, notificationsGranted) {
        DevicePermissionPrefs.isNotificationsEnabled(context)
    }
    val cameraGranted = remember(context, revision) { DevicePermissionPrefs.isCameraGranted(context) }
    // Voice is optional and not in the first-launch or batch permission plan.
    // Show status only when the installed variant actually declares the mic permission.
    val showVoiceStatus = remember(context, firstLaunch) {
        !firstLaunch && runCatching {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
                .requestedPermissions.orEmpty().contains(Manifest.permission.RECORD_AUDIO)
        }.getOrDefault(false)
    }
    val voiceGranted = remember(context, revision, showVoiceStatus) {
        showVoiceStatus && DevicePermissionPrefs.isPermissionGranted(context, Manifest.permission.RECORD_AUDIO)
    }
    val locationGranted = remember(context, revision) { DevicePermissionPrefs.isLocationGranted(context) }
    val locationServiceEnabled = remember(context, revision) { DevicePermissionPrefs.isLocationServiceEnabled(context) }
    val locationReady = locationGranted && locationServiceEnabled
    val photoAvailable = remember(context, revision) { DevicePermissionPrefs.isPhotoPickerAvailable(context) }
    val filesAvailable = remember(context, revision) { DevicePermissionPrefs.isFileChooserAvailable(context) }
    val storageReady = photoAvailable || filesAvailable
    var chooserHint by remember { mutableStateOf<String?>(null) }
    val photoTest = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        chooserHint = context.getString(if (uri != null) R.string.device_permission_chooser_test_ok else R.string.device_permission_chooser_cancelled)
    }
    val filesTest = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        chooserHint = context.getString(if (uri != null) R.string.device_permission_chooser_test_ok else R.string.device_permission_chooser_cancelled)
    }
    val batteryUnrestricted = remember(context, revision) { DevicePermissionPrefs.isBatteryUnrestricted(context) }
    val publicMapEnabled = remember(context, revision) { FarmPublicMapConsent.enabled(context) }
    val phoneStatus = if (legacyAllowed) rememberPhonePermissionStatus() else PhonePermissionStatus.UNSUPPORTED
    val notificationAccessGranted = remember(context, revision, legacyAllowed) { legacyAllowed && PermissionChecker.hasNotificationListenerAccess(context) }
    val notificationReaderSupported = remember(context, legacyAllowed) {
        legacyAllowed && runCatching {
            context.packageManager.getServiceInfo(ComponentName(context, AssistantNotificationListener::class.java), 0).enabled
        }.getOrDefault(false)
    }
    val availableFirstLaunch = firstLaunchPermissionOptions(
        phoneSupported = phoneStatus != PhonePermissionStatus.UNSUPPORTED,
        notificationReaderSupported = notificationReaderSupported || notificationAccessGranted,
    )

    val coreStates = listOf(notificationsEnabled, locationReady, cameraGranted)
    val readyCount = coreStates.count { it }
    val totalCount = coreStates.size
    val animatedProgress by animateFloatAsState(
        targetValue = readyCount.toFloat() / totalCount.toFloat(),
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow),
        label = "permission_progress",
    )

    // Record attempts only on an actual result. A failed launcher or rapid double-tap
    // must not mark permissions as permanently denied or launch another dialog.
    var requesting by remember { mutableStateOf(false) }
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        requesting = false
        DevicePermissionPrefs.markAttempted(context, DevicePermissionPrefs.KEY_NOTIFICATIONS)
        revision++
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        requesting = false
        DevicePermissionPrefs.markAttempted(context, DevicePermissionPrefs.KEY_CAMERA)
        revision++
    }
    var weatherRequestPending by rememberSaveable { mutableStateOf(false) }
    var weatherOptedIn by rememberSaveable { mutableStateOf(false) }
    val batchLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        requesting = false
        results.keys.forEach { perm ->
            DevicePermissionPrefs.permissionKeyFor(perm)?.let { DevicePermissionPrefs.markAttempted(context, it) }
        }
        if (weatherRequestPending && firstLaunch && DevicePermissionPrefs.isLocationServiceEnabled(context) &&
            (results[Manifest.permission.ACCESS_FINE_LOCATION] == true || results[Manifest.permission.ACCESS_COARSE_LOCATION] == true)
        ) {
            WeatherAndroid.allowInitialLocation(context)
            weatherOptedIn = true
        }
        weatherRequestPending = false
        revision++
    }

    var notificationDisclosure by rememberSaveable { mutableStateOf(false) }
    var phoneDisclosure by rememberSaveable { mutableStateOf(false) }
    val pendingBatch = remember(context, revision) {
        DevicePermissionPrefs.pendingCoreRuntimePermissions(context, includeAlreadyAttempted = false)
    }

    val requestNotifications = shouldRequestDevicePermission(notificationRuntimeSupported, notificationsGranted,
        DevicePermissionPrefs.hasAttempted(context, DevicePermissionPrefs.KEY_NOTIFICATIONS),
        DevicePermissionPrefs.rationale(context, Manifest.permission.POST_NOTIFICATIONS))
    val requestCamera = shouldRequestDevicePermission(true, cameraGranted,
        DevicePermissionPrefs.hasAttempted(context, DevicePermissionPrefs.KEY_CAMERA),
        DevicePermissionPrefs.rationale(context, Manifest.permission.CAMERA))
    val requestLocation = shouldRequestDevicePermission(true, locationGranted,
        DevicePermissionPrefs.hasAttempted(context, DevicePermissionPrefs.KEY_LOCATION),
        DevicePermissionPrefs.rationale(context, Manifest.permission.ACCESS_COARSE_LOCATION))
    fun canRequest() = !requesting && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)

    fun setupNotifications() {
        if (!canRequest()) return
        haptics.perform(HapticPattern.Tick)
        if (requestNotifications) {
            requesting = true
            runCatching { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }.onFailure {
                requesting = false
                openPermissionSettings(context, notifications = true)
            }
        } else openPermissionSettings(context, notifications = true)
    }

    fun setupCamera() {
        if (!canRequest()) return
        haptics.perform(HapticPattern.Tick)
        if (requestCamera) {
            requesting = true
            runCatching { cameraLauncher.launch(Manifest.permission.CAMERA) }.onFailure {
                requesting = false
                openPermissionSettings(context, notifications = false)
            }
        } else openPermissionSettings(context, notifications = false)
    }

    fun setupLocation() {
        if (!canRequest()) return
        haptics.perform(HapticPattern.Tick)
        if (locationGranted && !locationServiceEnabled) {
            if (!DevicePermissionPrefs.openLocationReview(context)) {
                Toast.makeText(context, R.string.device_permission_open_failed, Toast.LENGTH_LONG).show()
            }
            return
        }
        if (firstLaunch && DevicePermissionPrefs.isLocationGranted(context)) {
            WeatherAndroid.allowInitialLocation(context)
            weatherOptedIn = true
            revision++
        } else if (requestLocation) {
            requesting = true
            weatherRequestPending = firstLaunch
            runCatching { batchLauncher.launch(DevicePermissionPrefs.locationRequestPermissions()) }.onFailure {
                requesting = false
                weatherRequestPending = false
                openPermissionSettings(context, notifications = false)
            }
        } else openPermissionSettings(context, notifications = false)
    }

    fun openNotificationAccess() {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Toast.makeText(context, R.string.device_permission_open_failed, Toast.LENGTH_LONG).show() }
    }

    if (compact) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Surface(Modifier.fillMaxWidth(), shape = AppShapes.CardLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.device_permission_summary_heading),
                                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(stringResource(R.string.farmer_core_permission_count, readyCount, totalCount),
                                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            Text(stringResource(R.string.device_permission_compact_explanation),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        PermissionGreetingMascot(Modifier.size(78.dp))
                    }
                    LinearProgressIndicator(progress = { animatedProgress },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                        strokeCap = StrokeCap.Round,
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest)
                }
            }
            val farmChannel = remember(context, revision) { DevicePermissionPrefs.channelStatus(context, "ram_agro_alerts") }
            val replyChannel = remember(context, revision) { DevicePermissionPrefs.channelStatus(context, "active_chat_replies") }
            val completedChannel = remember(context, revision) {
                DevicePermissionPrefs.channelStatus(context, me.rerere.rikkahub.CHAT_COMPLETED_NOTIFICATION_CHANNEL_ID)
            }
            FarmerPermissionRow(Icons.Rounded.Notifications, Color(0xFFECCB67),
                stringResource(R.string.device_permission_notifications),
                stringResource(DevicePermissionPrefs.status(context, DevicePermissionPrefs.KEY_NOTIFICATIONS,
                    notificationsGranted, Manifest.permission.POST_NOTIFICATIONS, notificationRuntimeSupported,
                    serviceEnabled = notificationsEnabled).label),
                notificationsEnabled) {
                Text(stringResource(R.string.device_permission_notifications_use), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.farmer_notification_channels), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.farmer_farm_channel_status, stringResource(farmChannel.label)),
                    style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.farmer_reply_channel_status, stringResource(replyChannel.label)),
                    style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.farmer_completed_channel_status, stringResource(completedChannel.label)),
                    style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.farmer_notification_channels_note),
                    style = MaterialTheme.typography.bodySmall)
                FarmerPermissionAction(requestNotifications, onClick = ::setupNotifications)
            }
            FarmerPermissionRow(Icons.Rounded.LocationOn, Color(0xFF8BB8FA),
                stringResource(R.string.device_permission_location),
                stringResource(DevicePermissionPrefs.status(context, DevicePermissionPrefs.KEY_LOCATION,
                    locationGranted, Manifest.permission.ACCESS_COARSE_LOCATION,
                    serviceEnabled = locationServiceEnabled).label), locationReady) {
                Text(stringResource(if (firstLaunch) R.string.device_permission_initial_weather_use
                    else R.string.device_permission_location_use), style = MaterialTheme.typography.bodySmall)
                if (!firstLaunch || !weatherOptedIn || !locationReady) FarmerPermissionAction(requestLocation, onClick = ::setupLocation,
                    label = when {
                        locationGranted && !locationServiceEnabled -> stringResource(R.string.device_permission_location_settings)
                        firstLaunch && (locationGranted || requestLocation) -> stringResource(R.string.device_permission_initial_weather_action)
                        else -> null
                    })
            }
            FarmerPermissionRow(Icons.Rounded.CameraAlt, Color(0xFFB6A0F6),
                stringResource(R.string.device_permission_camera),
                stringResource(DevicePermissionPrefs.status(context, DevicePermissionPrefs.KEY_CAMERA,
                    cameraGranted, Manifest.permission.CAMERA).label), cameraGranted) {
                Text(stringResource(R.string.device_permission_camera_use), style = MaterialTheme.typography.bodySmall)
                FarmerPermissionAction(requestCamera, onClick = ::setupCamera)
            }
            if (showVoiceStatus) FarmerPermissionRow(Icons.Rounded.Mic, Color(0xFF8BD7A9),
                stringResource(R.string.device_permission_voice),
                stringResource(if (voiceGranted) R.string.device_permission_granted else R.string.device_permission_off),
                voiceGranted) {
                Text(stringResource(R.string.device_permission_voice_use), style = MaterialTheme.typography.bodySmall)
                FarmerPermissionAction(false, onClick = {
                    if (canRequest()) openPermissionSettings(context, notifications = false)
                }, label = stringResource(R.string.device_permission_settings))
            }
            FarmerPermissionRow(Icons.Rounded.FolderOpen, Color(0xFFF1AA73),
                stringResource(R.string.device_permission_storage),
                stringResource(if (storageReady) R.string.farmer_chooser_available_compact
                    else R.string.device_permission_chooser_unavailable), false) {
                Text(stringResource(R.string.device_permission_storage_use), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(if (storageReady) R.string.device_permission_storage_ready
                    else R.string.device_permission_chooser_unavailable), style = MaterialTheme.typography.bodySmall)
                if (photoAvailable) OutlinedButton(onClick = {
                    runCatching { photoTest.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        .onFailure { chooserHint = context.getString(R.string.device_permission_chooser_unavailable) }
                }) { Text(stringResource(R.string.device_permission_test_photo)) }
                if (filesAvailable) OutlinedButton(onClick = {
                    runCatching { filesTest.launch(arrayOf("*/*")) }
                        .onFailure { chooserHint = context.getString(R.string.device_permission_chooser_unavailable) }
                }) { Text(stringResource(R.string.device_permission_test_file)) }
                chooserHint?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
            FarmerPermissionRow(Icons.Rounded.BatteryChargingFull, Color(0xFF8BD7A9),
                stringResource(R.string.device_permission_battery),
                stringResource(if (batteryUnrestricted) R.string.wizard_bg_ready
                    else R.string.device_permission_battery_optimized), batteryUnrestricted) {
                Text(stringResource(R.string.device_permission_battery_use), style = MaterialTheme.typography.bodySmall)
                FarmerPermissionAction(false, onClick = {
                    haptics.perform(HapticPattern.Tick); openBatterySettings(context)
                }, label = stringResource(R.string.wizard_bg_allow_btn))
                TextButton(onClick = {
                    if (canRequest()) {
                        haptics.perform(HapticPattern.Tick)
                        openBatteryAppInfo(context)
                    }
                }) { Text(stringResource(R.string.device_permission_battery_app_info)) }
            }
            FarmerPermissionRow(Icons.Rounded.Map, Color(0xFF62C8D9),
                stringResource(R.string.device_permission_public_map),
                stringResource(if (publicMapEnabled) R.string.device_permission_map_enabled
                    else R.string.device_permission_map_disabled), publicMapEnabled) {
                Text(stringResource(R.string.device_permission_public_map_use), style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.device_permission_public_map), Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = publicMapEnabled, onCheckedChange = { enabled ->
                        haptics.perform(HapticPattern.Tick)
                        if (!FarmPublicMapConsent.setEnabled(context, enabled)) {
                            android.widget.Toast.makeText(context, R.string.wizard_map_save_failed, android.widget.Toast.LENGTH_LONG).show()
                        }
                        revision++
                    }, modifier = Modifier.semantics {
                        contentDescription = context.getString(R.string.device_permission_public_map)
                    })
                }
            }
            aiConnection?.invoke()
        }
        return
    }

    Column(
        modifier.fillMaxWidth().animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)),
        verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
    ) {
        // Premium Hero Summary Card with animated progress bar & one-tap batch button
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = AppShapes.CardLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(
                1.dp,
                if (readyCount == totalCount) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                else MaterialTheme.colorScheme.outlineVariant,
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                MaterialTheme.colorScheme.surfaceContainerHigh,
                            )
                        )
                    )
                    .padding(if (compact) 14.dp else 18.dp),
                verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val badgeColor by animateColorAsState(
                        targetValue = if (readyCount == totalCount) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.primaryContainer,
                        animationSpec = tween(300),
                        label = "hero_badge_color",
                    )
                    val iconTint by animateColorAsState(
                        targetValue = if (readyCount == totalCount) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onPrimaryContainer,
                        animationSpec = tween(300),
                        label = "hero_icon_tint",
                    )
                    Box(
                        modifier = Modifier.size(if (compact) 40.dp else 48.dp).clip(CircleShape).background(badgeColor),
                        contentAlignment = Alignment.Center,
                    ) {
                        AnimatedContent(
                            targetState = readyCount == totalCount,
                            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                            label = "hero_icon",
                        ) { allDone ->
                            Icon(
                                imageVector = if (allDone) Icons.Rounded.VerifiedUser else Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(if (compact) R.string.device_permission_summary_heading else R.string.device_permission_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        AnimatedContent(
                            targetState = readyCount == totalCount,
                            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
                            label = "progress_label",
                        ) { allDone ->
                            Text(
                                text = if (compact) stringResource(R.string.farmer_core_permission_count, readyCount, totalCount)
                                else if (allDone) stringResource(R.string.device_permission_all_ready)
                                else stringResource(R.string.device_permission_progress, readyCount, totalCount),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (allDone) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                    strokeCap = StrokeCap.Round,
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
                Text(
                    text = stringResource(
                        if (compact) R.string.device_permission_compact_explanation
                        else if (firstLaunch) R.string.device_permission_first_launch_explanation
                        else R.string.device_permission_explanation
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                AnimatedVisibility(
                    visible = pendingBatch.isNotEmpty(),
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Button(
                        enabled = !requesting,
                        onClick = {
                            if (!canRequest()) return@Button
                            haptics.perform(HapticPattern.Pop)
                            requesting = true
                            weatherRequestPending = firstLaunch && Manifest.permission.ACCESS_COARSE_LOCATION in pendingBatch
                            runCatching { batchLauncher.launch(pendingBatch.toTypedArray()) }.onFailure {
                                requesting = false
                                weatherRequestPending = false
                                openPermissionSettings(context, notifications = false)
                            }
                        },
                        shape = AppShapes.ButtonRounded,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    ) {
                        Icon(Icons.Rounded.VerifiedUser, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.device_permission_setup_all))
                    }
                }
            }
        }

        // Core Connections Section
        Text(
            text = stringResource(R.string.device_permission_section_core),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp),
        )
        AnimatedPermissionCard(
            icon = Icons.Rounded.Notifications,
            title = stringResource(R.string.device_permission_notifications),
            description = stringResource(R.string.device_permission_notifications_use),
            granted = notificationsEnabled,
            request = requestNotifications,
            showGrantedSettings = true,
            statusOverride = stringResource(DevicePermissionPrefs.status(context, DevicePermissionPrefs.KEY_NOTIFICATIONS,
                notificationsGranted, Manifest.permission.POST_NOTIFICATIONS, notificationRuntimeSupported,
                    serviceEnabled = notificationsEnabled).label),
            onSetup = ::setupNotifications,
        )
        if (compact) {
            val farmChannel = remember(context, revision) { DevicePermissionPrefs.channelStatus(context, "ram_agro_alerts") }
            val replyChannel = remember(context, revision) { DevicePermissionPrefs.channelStatus(context, "active_chat_replies") }
            val completedChannel = remember(context, revision) {
                DevicePermissionPrefs.channelStatus(context, me.rerere.rikkahub.CHAT_COMPLETED_NOTIFICATION_CHANNEL_ID)
            }
            Surface(Modifier.fillMaxWidth(), shape = AppShapes.CardMedium,
                color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(stringResource(R.string.farmer_notification_channels), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.farmer_farm_channel_status, stringResource(farmChannel.label)),
                        style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.farmer_reply_channel_status, stringResource(replyChannel.label)),
                        style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.farmer_completed_channel_status, stringResource(completedChannel.label)),
                        style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.farmer_notification_channels_note),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        AnimatedPermissionCard(
            icon = Icons.Rounded.LocationOn,
            title = stringResource(R.string.device_permission_location),
            description = stringResource(if (firstLaunch) R.string.device_permission_initial_weather_use else R.string.device_permission_location_use),
            granted = locationReady,
            request = requestLocation,
            showGrantedSettings = !firstLaunch || !weatherOptedIn || !locationReady,
            actionLabel = if (locationGranted && !locationServiceEnabled) stringResource(R.string.device_permission_location_settings)
            else if (firstLaunch) stringResource(
                if (locationGranted || requestLocation) R.string.device_permission_initial_weather_action
                else R.string.device_permission_settings
            ) else null,
            statusOverride = stringResource(DevicePermissionPrefs.status(context, DevicePermissionPrefs.KEY_LOCATION,
                locationGranted, Manifest.permission.ACCESS_COARSE_LOCATION,
                serviceEnabled = locationServiceEnabled).label),
            onSetup = ::setupLocation,
        )
        AnimatedPermissionCard(
            icon = Icons.Rounded.CameraAlt,
            title = stringResource(R.string.device_permission_camera),
            description = stringResource(R.string.device_permission_camera_use),
            granted = cameraGranted,
            request = requestCamera,
            showGrantedSettings = true,
            statusOverride = stringResource(DevicePermissionPrefs.status(context, DevicePermissionPrefs.KEY_CAMERA,
                cameraGranted, Manifest.permission.CAMERA).label),
            onSetup = ::setupCamera,
        )
        if (showVoiceStatus) AnimatedPermissionCard(
            icon = Icons.Rounded.Mic,
            title = stringResource(R.string.device_permission_voice),
            description = stringResource(R.string.device_permission_voice_use),
            granted = voiceGranted,
            request = false,
            showGrantedSettings = true,
            statusOverride = stringResource(if (voiceGranted) R.string.device_permission_granted else R.string.device_permission_off),
            actionLabel = stringResource(R.string.device_permission_settings),
            onSetup = { if (canRequest()) openPermissionSettings(context, notifications = false) },
        )
        // Chooser capability is separate from the actual permission grant total.
        Surface(Modifier.fillMaxWidth(), shape = AppShapes.CardMedium,
            color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.device_permission_storage), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.device_permission_storage_use), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(if (storageReady) R.string.device_permission_storage_ready
                    else R.string.device_permission_chooser_unavailable), style = MaterialTheme.typography.labelSmall)
                if (photoAvailable) OutlinedButton(onClick = {
                    runCatching { photoTest.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        .onFailure { chooserHint = context.getString(R.string.device_permission_chooser_unavailable) }
                }) { Text(stringResource(R.string.device_permission_test_photo)) }
                if (filesAvailable) OutlinedButton(onClick = {
                    runCatching { filesTest.launch(arrayOf("*/*")) }
                        .onFailure { chooserHint = context.getString(R.string.device_permission_chooser_unavailable) }
                }) { Text(stringResource(R.string.device_permission_test_file)) }
                chooserHint?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }

        // Public Online Map toggle (OpenStreetMap)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = AppShapes.CardMedium,
            color = if (publicMapEnabled) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
            else MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(
                1.dp,
                if (publicMapEnabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            ),
        ) {
            Row(
                Modifier.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape)
                        .background(
                            if (publicMapEnabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                            else MaterialTheme.colorScheme.surfaceContainerHighest
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Map,
                        contentDescription = null,
                        tint = if (publicMapEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(stringResource(R.string.device_permission_public_map), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.device_permission_public_map_use),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = publicMapEnabled,
                    onCheckedChange = { enabled ->
                        haptics.perform(HapticPattern.Tick)
                        if (!FarmPublicMapConsent.setEnabled(context, enabled)) {
                            android.widget.Toast.makeText(context, R.string.wizard_map_save_failed, android.widget.Toast.LENGTH_LONG).show()
                        }
                        revision++
                    },
                    modifier = Modifier.semantics {
                        contentDescription = context.getString(R.string.device_permission_public_map)
                    },
                )
            }
        }

        // Background Reliability (Battery Optimization)
        AnimatedPermissionCard(
            icon = Icons.Rounded.BatteryChargingFull,
            title = stringResource(R.string.device_permission_battery),
            description = stringResource(R.string.device_permission_battery_use),
            granted = batteryUnrestricted,
            request = false,
            showGrantedSettings = true,
            statusOverride = if (batteryUnrestricted) stringResource(R.string.wizard_bg_ready)
                else stringResource(R.string.device_permission_battery_optimized),
            actionLabel = stringResource(R.string.wizard_bg_allow_btn),
            onSetup = { haptics.perform(HapticPattern.Tick); openBatterySettings(context) },
        )
        TextButton(onClick = {
            if (canRequest()) {
                haptics.perform(HapticPattern.Tick)
                openBatteryAppInfo(context)
            }
        }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.device_permission_battery_app_info))
        }

        aiConnection?.invoke()

        // Optional Advanced Access Section
        val showPhone = legacyAllowed && DeviceSetupPermission.PHONE_CONTROL in availableFirstLaunch
        val showReader = legacyAllowed && DeviceSetupPermission.NOTIFICATION_ACCESS in availableFirstLaunch
        if (showPhone || showReader) {
            Text(
                text = stringResource(R.string.device_permission_section_advanced),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 6.dp),
            )
            if (showPhone) PhoneAccessibilityPermissionCard(inlineDisclosure = firstLaunch)
            if (showReader) AnimatedPermissionCard(
                icon = Icons.Rounded.NotificationsActive,
                title = stringResource(R.string.device_permission_notification_access),
                description = stringResource(R.string.device_permission_notification_access_use),
                granted = notificationAccessGranted,
                request = false,
                onSetup = { if (firstLaunch) openNotificationAccess() else notificationDisclosure = true },
            )
        }
        if (!firstLaunch && legacyAllowed) {
            Text(
                stringResource(R.string.device_permission_email_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
    }

    if (legacyAllowed && notificationDisclosure) AlertDialog(
        onDismissRequest = { notificationDisclosure = false },
        title = { Text(stringResource(R.string.device_permission_notification_access)) },
        text = { Text(stringResource(R.string.device_permission_notification_access_use)) },
        confirmButton = {
            TextButton(onClick = {
                notificationDisclosure = false
                openNotificationAccess()
            }) { Text(stringResource(R.string.device_permission_settings)) }
        },
        dismissButton = {
            TextButton(onClick = { notificationDisclosure = false }) {
                Text(stringResource(R.string.device_permission_skip_step))
            }
        },
    )

    if (legacyAllowed && phoneDisclosure) AlertDialog(
        onDismissRequest = { phoneDisclosure = false },
        title = { Text(stringResource(R.string.phone_permission_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.phone_permission_disclosure))
                Text(stringResource(R.string.phone_permission_find_service, stringResource(R.string.phone_use_accessibility_label)))
                Text(stringResource(R.string.phone_permission_character_requirement))
            }
        },
        confirmButton = {
            TextButton(onClick = {
                phoneDisclosure = false
                openPhoneAccessibilitySettings(context)
            }) { Text(stringResource(R.string.phone_permission_open)) }
        },
        dismissButton = {
            TextButton(onClick = { phoneDisclosure = false }) {
                Text(stringResource(R.string.device_permission_skip_step))
            }
        },
    )
}

/** A brief local greeting motion of the actual bundled, silent farmer illustration.
 * No looping animation or frame decoding; off-screen, paused and reduced-motion users stay still. */
@Composable
private fun PermissionGreetingMascot(modifier: Modifier) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val motion = rememberSystemMotionPolicy()
    val animationsEnabled = LocalChatAnimationsEnabled.current
    var resumed by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var visible by remember { mutableStateOf(false) }
    var greeted by remember { mutableStateOf(false) }
    val scale = remember { Animatable(1f) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val powerSaver = com.ramagro.ai.ui.components.rememberFarmMascotPowerSaverActive()
    val animate = resumed && visible && !motion.reduceMotion && animationsEnabled && !powerSaver
    LaunchedEffect(animate) {
        scale.snapTo(1f)
        if (animate && !greeted) {
            greeted = true
            scale.animateTo(0.94f, tween(180))
            scale.animateTo(1f, tween(260))
        }
    }
    Image(painterResource(com.ramagro.ai.R.drawable.farmer_mascot), null,
        modifier.onGloballyPositioned { visible = it.isAttached && !it.boundsInWindow().isEmpty }
            .graphicsLayer {
                scaleX = if (animate) scale.value else 1f
                scaleY = if (animate) scale.value else 1f
            }, contentScale = androidx.compose.ui.layout.ContentScale.Fit)
}

/** Compact entry; expanding reveals disclosure and a separate explicit action.
 * The header never launches an Android permission request or changes a grant. */
@Composable
internal fun FarmerPermissionRow(icon: ImageVector, accent: Color, title: String, status: String,
    ready: Boolean = false, details: @Composable () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val iconTint = if (MaterialTheme.colorScheme.surfaceContainerHigh.luminance() > 0.5f)
        Color(accent.red * 0.50f, accent.green * 0.50f, accent.blue * 0.50f) else accent
    Surface(Modifier.fillMaxWidth(), shape = AppShapes.CardMedium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, if (ready) MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))) {
        Column {
            Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(iconTint.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = iconTint, modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(status, style = MaterialTheme.typography.labelSmall,
                        color = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (expanded) Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)) { details() }
        }
    }
}

@Composable
private fun FarmerPermissionAction(request: Boolean, onClick: () -> Unit, label: String? = null) {
    OutlinedButton(onClick = onClick, shape = AppShapes.ButtonRounded) {
        Text(label ?: stringResource(if (request) R.string.device_permission_request else R.string.device_permission_settings))
    }
}

@Composable
internal fun FarmerPermissionAIConnection(keySaved: Boolean, enabled: Boolean = true,
    actionLabel: String, onOpen: () -> Unit) {
    FarmerPermissionRow(Icons.Rounded.AutoAwesome, Color(0xFFA7DA77),
        stringResource(R.string.device_permission_ai_connection),
        stringResource(if (keySaved) R.string.farmer_ai_key_saved_compact else R.string.farmer_ai_key_missing_compact)) {
        Text(stringResource(if (keySaved) R.string.wizard_key_saved_unverified else R.string.wizard_key_not_saved),
            style = MaterialTheme.typography.bodySmall)
        OutlinedButton(enabled = enabled, onClick = onOpen, shape = AppShapes.ButtonRounded) { Text(actionLabel) }
    }
}

@Composable
private fun AnimatedPermissionCard(
    icon: ImageVector,
    title: String,
    description: String,
    granted: Boolean,
    request: Boolean,
    showGrantedSettings: Boolean = true,
    statusOverride: String? = null,
    actionLabel: String? = null,
    onSetup: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && (!granted || showGrantedSettings)) 0.98f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 450f),
        label = "perm_card_scale",
    )
    val bgColor by animateColorAsState(
        targetValue = if (granted) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
        else MaterialTheme.colorScheme.surfaceContainerHigh,
        animationSpec = tween(260),
        label = "perm_card_bg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (granted) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        animationSpec = tween(260),
        label = "perm_card_border",
    )
    val statusText = statusOverride ?: stringResource(if (granted) R.string.device_permission_enabled else R.string.device_permission_off)
    val canClick = !granted || showGrantedSettings

    Card(
        onClick = { if (canClick) onSetup() },
        enabled = canClick,
        interactionSource = interaction,
        modifier = Modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale },
        shape = AppShapes.CardMedium,
        border = BorderStroke(1.dp, borderColor),
        colors = CardDefaults.cardColors(containerColor = bgColor, disabledContainerColor = bgColor),
    ) {
        Row(
            modifier = Modifier.padding(if (FarmerEditionPolicy.legacyIntegrationEnabled) 14.dp else 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(
                        if (granted) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                        else MaterialTheme.colorScheme.surfaceContainerHighest
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (granted) Icons.Rounded.CheckCircle else icon,
                    contentDescription = null,
                    tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (granted) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                        else MaterialTheme.colorScheme.surfaceContainerHighest,
                    ) {
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (granted) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (canClick) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                        OutlinedButton(
                            onClick = onSetup,
                            shape = AppShapes.ButtonRounded,
                            modifier = Modifier.padding(top = 4.dp),
                        ) {
                            Text(
                                actionLabel ?: stringResource(
                                    if (granted || !request) R.string.device_permission_settings
                                    else R.string.device_permission_request
                                ),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Real status for the tool list; granting remains in the shared permission review. */
@Composable
internal fun rememberNotificationSetupIncomplete(): Boolean {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) revision++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return remember(context, revision) {
        !DevicePermissionPrefs.isNotificationsEnabled(context)
    }
}
