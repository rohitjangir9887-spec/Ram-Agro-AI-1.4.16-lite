package me.rerere.rikkahub.ui.pages.onboarding

import android.Manifest
import android.content.ComponentName
import me.rerere.rikkahub.service.AssistantNotificationListener
import me.rerere.rikkahub.utils.PermissionChecker
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ramagro.ai.FarmPublicMapConsent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.hooks.HapticPattern
import me.rerere.rikkahub.ui.hooks.rememberPremiumHaptics
import me.rerere.rikkahub.ui.theme.AppShapes
import me.rerere.rikkahub.weather.AndroidWeatherLocation
import me.rerere.rikkahub.weather.DeviceLocationResult
import me.rerere.rikkahub.weather.WeatherAndroid
import me.rerere.rikkahub.weather.locateForWeather

private enum class PermissionWizardStep {
    NOTIFICATIONS,
    LOCATION,
    CAMERA,
    STORAGE,
    BACKGROUND_AND_MAP,
}

/**
 * Brand-new step-by-step Ram Agro AI onboarding permission wizard.
 * - Proper statusBarsPadding() + navigationBarsPadding() so system bar never overlaps content.
 * - Triggers each real Android system popup directly when the user taps "Allow & Next".
 * - Supports Next, Skip, Back, and Skip all on every step.
 * - Immediately resolves & caches rounded local weather location when Location is granted.
 * - Keeps Accessibility in Settings; notification reading is a separate optional choice.
 */
@Composable
internal fun RamAgroPermissionWizard(
    onComplete: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = rememberPremiumHaptics()
    val scope = rememberCoroutineScope()
    val areaLabel = stringResource(R.string.wx_current_area)

    val steps = PermissionWizardStep.entries
    var stepIndex by rememberSaveable { mutableIntStateOf(0) }
    var movingForward by rememberSaveable { mutableStateOf(true) }
    var revision by remember { mutableIntStateOf(0) }

    var weatherFinding by rememberSaveable { mutableStateOf(false) }
    var weatherFound by rememberSaveable {
        mutableStateOf(WeatherAndroid.repository(context).selectedPlace() != null)
    }
    var weatherStatusHint by rememberSaveable { mutableStateOf<String?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) revision++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationRuntimeSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val notificationsReady = remember(context, revision) {
        DevicePermissionPrefs.isNotificationsEnabled(context)
    }
    val notificationAccessGranted = remember(context, revision) { PermissionChecker.hasNotificationListenerAccess(context) }
    val notificationReaderSupported = remember(context) {
        runCatching {
            context.packageManager.getServiceInfo(ComponentName(context, AssistantNotificationListener::class.java), 0).enabled
        }.getOrDefault(false)
    }
    val locationReady = remember(context, revision) {
        DevicePermissionPrefs.isLocationGranted(context)
    }
    val cameraReady = remember(context, revision) {
        DevicePermissionPrefs.isCameraGranted(context)
    }
    val storageReady = remember(context, revision) {
        DevicePermissionPrefs.isStorageReady(context)
    }
    val batteryUnrestricted = remember(context, revision) {
        DevicePermissionPrefs.isBatteryUnrestricted(context)
    }
    val publicMapEnabled = remember(context, revision) {
        FarmPublicMapConsent.enabled(context)
    }

    fun goNext() {
        movingForward = true
        if (stepIndex < steps.lastIndex) {
            stepIndex++
        } else {
            DevicePermissionPrefs.markSetupReviewed(context)
            onComplete()
        }
    }

    fun goBack() {
        movingForward = false
        if (stepIndex > 0) stepIndex-- else onBack()
    }

    fun findWeatherImmediately() {
        if (weatherFinding) return
        weatherFinding = true
        weatherStatusHint = null
        WeatherAndroid.allowInitialLocation(context)
        scope.launch {
            val source = AndroidWeatherLocation(context.applicationContext)
            val result = locateForWeather(source, areaLabel, overallTimeoutMs = 12_000L)
            when (result) {
                is DeviceLocationResult.Area -> {
                    val saved = withContext(Dispatchers.IO) {
                        val ok = WeatherAndroid.chooseInitialLocation(context, result.place)
                        WeatherAndroid.repository(context).refreshSelectedHome()
                        ok || WeatherAndroid.repository(context).selectedPlace() != null
                    }
                    weatherFound = saved
                    weatherStatusHint = if (saved) context.getString(R.string.wizard_loc_found) else null
                }
                is DeviceLocationResult.Failed -> {
                    weatherStatusHint = context.getString(R.string.wizard_loc_failed_turn_on)
                }
            }
            weatherFinding = false
            revision++
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        DevicePermissionPrefs.markAttempted(context, DevicePermissionPrefs.KEY_NOTIFICATIONS)
        revision++
        goNext()
    }

    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        DevicePermissionPrefs.markAttempted(context, DevicePermissionPrefs.KEY_LOCATION)
        val granted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            findWeatherImmediately()
        }
        revision++
        goNext()
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        DevicePermissionPrefs.markAttempted(context, DevicePermissionPrefs.KEY_CAMERA)
        revision++
        goNext()
    }

    val batteryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        DevicePermissionPrefs.markAttempted(context, DevicePermissionPrefs.KEY_BATTERY)
        revision++
    }

    fun launchBatteryPopup() {
        haptics.perform(HapticPattern.Pop)
        DevicePermissionPrefs.markAttempted(context, DevicePermissionPrefs.KEY_BATTERY)
        val popupIntent = DevicePermissionPrefs.createBatteryPopupIntent(context)
        runCatching { batteryLauncher.launch(popupIntent) }.onFailure {
            val listIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(listIntent) }.onFailure {
                val appIntent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(appIntent) }.onFailure {
                    Toast.makeText(context, R.string.device_permission_open_failed, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val currentStep = steps[stepIndex]

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        // Top header: logo + step counter + Skip all
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Image(
                    painter = painterResource(R.mipmap.ic_launcher_lastchat_foreground),
                    contentDescription = stringResource(R.string.app_name),
                    modifier = Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)),
                )
                Column {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = stringResource(R.string.wizard_step_counter, stepIndex + 1, steps.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            TextButton(
                onClick = {
                    haptics.perform(HapticPattern.Tick)
                    DevicePermissionPrefs.markSetupReviewed(context)
                    onComplete()
                },
            ) {
                Text(stringResource(R.string.wizard_skip_all))
            }
        }

        Spacer(Modifier.height(14.dp))

        // Animated segmented step progress pills
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            steps.forEachIndexed { idx, _ ->
                val active = idx == stepIndex
                val completed = idx < stepIndex
                val barColor by animateColorAsState(
                    targetValue = when {
                        active -> MaterialTheme.colorScheme.primary
                        completed -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                        else -> MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    animationSpec = tween(260),
                    label = "pill_color_$idx",
                )
                val barHeight by animateDpAsState(
                    targetValue = if (active) 6.dp else 4.dp,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "pill_height_$idx",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(barHeight)
                        .align(Alignment.CenterVertically)
                        .clip(RoundedCornerShape(50))
                        .background(barColor),
                )
            }
        }

        // Animated step content area
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = currentStep,
                transitionSpec = {
                    val dir = if (movingForward) 1 else -1
                    (fadeIn(tween(260)) + slideInHorizontally(tween(300)) { dir * it / 5 }) togetherWith
                        (fadeOut(tween(180)) + slideOutHorizontally(tween(220)) { -dir * it / 5 })
                },
                label = "permission_wizard_step",
            ) { step ->
                val scroll = rememberScrollState()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(scroll),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    val (icon, title, desc, ready, statusText) = when (step) {
                        PermissionWizardStep.NOTIFICATIONS -> StepMeta(
                            icon = Icons.Rounded.NotificationsActive,
                            title = stringResource(R.string.wizard_notif_title),
                            desc = stringResource(R.string.wizard_notif_desc),
                            ready = notificationsReady,
                            statusText = stringResource(
                                if (notificationsReady) R.string.device_permission_enabled
                                else R.string.device_permission_off
                            ),
                        )
                        PermissionWizardStep.LOCATION -> StepMeta(
                            icon = Icons.Rounded.LocationOn,
                            title = stringResource(R.string.wizard_loc_title),
                            desc = stringResource(R.string.wizard_loc_desc),
                            ready = locationReady,
                            statusText = when {
                                weatherFinding -> stringResource(R.string.wizard_loc_finding)
                                weatherFound -> stringResource(R.string.wizard_loc_found)
                                locationReady -> stringResource(R.string.device_permission_enabled)
                                else -> stringResource(R.string.device_permission_off)
                            },
                        )
                        PermissionWizardStep.CAMERA -> StepMeta(
                            icon = Icons.Rounded.CameraAlt,
                            title = stringResource(R.string.wizard_cam_title),
                            desc = stringResource(R.string.wizard_cam_desc),
                            ready = cameraReady,
                            statusText = stringResource(
                                if (cameraReady) R.string.device_permission_enabled
                                else R.string.device_permission_off
                            ),
                        )
                        PermissionWizardStep.STORAGE -> StepMeta(
                            icon = Icons.Rounded.FolderOpen,
                            title = stringResource(R.string.wizard_storage_title),
                            desc = stringResource(R.string.wizard_storage_desc),
                            ready = storageReady,
                            statusText = stringResource(R.string.device_permission_storage_ready),
                        )
                        PermissionWizardStep.BACKGROUND_AND_MAP -> StepMeta(
                            icon = Icons.Rounded.BatteryChargingFull,
                            title = stringResource(R.string.wizard_bg_title),
                            desc = stringResource(R.string.wizard_bg_desc),
                            ready = batteryUnrestricted && publicMapEnabled,
                            statusText = stringResource(
                                if (batteryUnrestricted) R.string.wizard_bg_ready
                                else R.string.device_permission_battery_optimized
                            ),
                        )
                    }

                    // Animated pulsing hero icon badge
                    WizardHeroBadge(icon = icon, ready = ready)

                    // Status chip
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (ready) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            1.dp,
                            if (ready) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        ),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (step == PermissionWizardStep.LOCATION && weatherFinding) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            } else if (ready) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (ready) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    // Title & description
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(horizontal = 6.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = desc,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }

                    if (step == PermissionWizardStep.NOTIFICATIONS && (notificationReaderSupported || notificationAccessGranted)) {
                        WizardNotificationReaderChoice(notificationAccessGranted) {
                            runCatching {
                                context.startActivity(PermissionChecker.createSpecialAccessIntent(PermissionChecker.SpecialAccess.NotificationListener)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }.onFailure { Toast.makeText(context, R.string.device_permission_open_failed, Toast.LENGTH_LONG).show() }
                        }
                    }

                    // Extra interactive controls per step
                    AnimatedVisibility(visible = step == PermissionWizardStep.LOCATION && locationReady && !weatherFound) {
                        OutlinedButton(
                            onClick = ::findWeatherImmediately,
                            enabled = !weatherFinding,
                            shape = AppShapes.ButtonRounded,
                        ) {
                            Icon(Icons.Rounded.LocationOn, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.wizard_find_now))
                        }
                    }
                    if (step == PermissionWizardStep.LOCATION && weatherStatusHint != null) {
                        Text(
                            text = weatherStatusHint.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (weatherFound) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }

                    if (step == PermissionWizardStep.BACKGROUND_AND_MAP) {
                        // Direct battery optimization popup card + Online Public Map toggle
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = AppShapes.CardLarge,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (publicMapEnabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                                else MaterialTheme.colorScheme.surfaceContainerHighest
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            Icons.Rounded.Map,
                                            contentDescription = null,
                                            tint = if (publicMapEnabled) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.device_permission_public_map),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = stringResource(R.string.device_permission_public_map_use),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Switch(
                                        checked = publicMapEnabled,
                                        onCheckedChange = { enabled ->
                                            haptics.perform(HapticPattern.Tick)
                                            FarmPublicMapConsent.setEnabled(context, enabled)
                                            revision++
                                        },
                                        modifier = Modifier.semantics {
                                            contentDescription = context.getString(R.string.device_permission_public_map)
                                        },
                                    )
                                }
                                if (!batteryUnrestricted) {
                                    OutlinedButton(
                                        onClick = ::launchBatteryPopup,
                                        shape = AppShapes.ButtonRounded,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Icon(Icons.Rounded.BatteryChargingFull, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(stringResource(R.string.wizard_bg_allow_btn))
                                    }
                                }
                            }
                        }
                        Text(
                            text = stringResource(R.string.wizard_advanced_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 8.dp),
                        )
                    }
                }
            }
        }

        // Bottom controls: primary Allow & Next / Finish + secondary Back & Skip
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val primaryNeedsPopup = when (currentStep) {
                PermissionWizardStep.NOTIFICATIONS -> notificationRuntimeSupported && !notificationsReady
                PermissionWizardStep.LOCATION -> !locationReady
                PermissionWizardStep.CAMERA -> !cameraReady
                PermissionWizardStep.STORAGE -> false
                PermissionWizardStep.BACKGROUND_AND_MAP -> false
            }
            val primaryLabel = when {
                currentStep == PermissionWizardStep.BACKGROUND_AND_MAP -> stringResource(R.string.wizard_finish)
                primaryNeedsPopup -> stringResource(R.string.wizard_allow_and_next)
                else -> stringResource(R.string.wizard_next)
            }
            Button(
                onClick = {
                    haptics.perform(HapticPattern.Pop)
                    when (currentStep) {
                        PermissionWizardStep.NOTIFICATIONS -> {
                            if (notificationRuntimeSupported && !notificationsReady) {
                                DevicePermissionPrefs.markAttempted(context, DevicePermissionPrefs.KEY_NOTIFICATIONS)
                                runCatching { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                                    .onFailure { goNext() }
                            } else goNext()
                        }
                        PermissionWizardStep.LOCATION -> {
                            if (!locationReady) {
                                DevicePermissionPrefs.markAttempted(context, DevicePermissionPrefs.KEY_LOCATION)
                                runCatching { locationLauncher.launch(DevicePermissionPrefs.locationRequestPermissions()) }
                                    .onFailure { goNext() }
                            } else {
                                if (!weatherFound) findWeatherImmediately()
                                goNext()
                            }
                        }
                        PermissionWizardStep.CAMERA -> {
                            if (!cameraReady) {
                                DevicePermissionPrefs.markAttempted(context, DevicePermissionPrefs.KEY_CAMERA)
                                runCatching { cameraLauncher.launch(Manifest.permission.CAMERA) }
                                    .onFailure { goNext() }
                            } else goNext()
                        }
                        PermissionWizardStep.STORAGE -> goNext()
                        PermissionWizardStep.BACKGROUND_AND_MAP -> goNext()
                    }
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = AppShapes.ButtonRounded,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            ) {
                Text(primaryLabel, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(8.dp))
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { haptics.perform(HapticPattern.Tick); goBack() }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.wizard_back))
                }
                if (currentStep != PermissionWizardStep.BACKGROUND_AND_MAP) {
                    TextButton(onClick = { haptics.perform(HapticPattern.Tick); goNext() }) {
                        Text(stringResource(R.string.wizard_skip))
                    }
                }
            }
        }
    }
}

@Composable
internal fun WizardNotificationReaderChoice(granted: Boolean, onOpenSettings: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = AppShapes.CardLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.device_permission_notification_access), fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.wizard_notification_reader_disclosure), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(if (granted) R.string.device_permission_enabled else R.string.device_permission_off),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth(), shape = AppShapes.ButtonRounded) {
                Text(stringResource(R.string.wizard_notification_reader_settings))
            }
        }
    }
}

private data class StepMeta(
    val icon: ImageVector,
    val title: String,
    val desc: String,
    val ready: Boolean,
    val statusText: String,
)

@Composable
private fun WizardHeroBadge(icon: ImageVector, ready: Boolean) {
    val pulse = rememberInfiniteTransition(label = "wizard_pulse")
    val ringScale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "ring_scale",
    )
    val ringAlpha by pulse.animateFloat(
        initialValue = 0.28f,
        targetValue = 0.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "ring_alpha",
    )
    val coreBg by animateColorAsState(
        targetValue = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
        animationSpec = tween(300),
        label = "hero_bg",
    )
    val coreTint by animateColorAsState(
        targetValue = if (ready) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer,
        animationSpec = tween(300),
        label = "hero_tint",
    )

    Box(modifier = Modifier.size(132.dp), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(116.dp)
                .graphicsLayer {
                    scaleX = ringScale
                    scaleY = ringScale
                    alpha = ringAlpha
                }
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0f),
                        )
                    )
                ),
        )
        Box(
            modifier = Modifier
                .size(86.dp)
                .clip(CircleShape)
                .background(coreBg),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = ready,
                transitionSpec = {
                    (fadeIn(tween(220)) + scaleIn(initialScale = 0.72f)) togetherWith fadeOut(tween(150))
                },
                label = "wizard_hero_icon",
            ) { isReady ->
                Icon(
                    imageVector = if (isReady) Icons.Rounded.CheckCircle else icon,
                    contentDescription = null,
                    tint = coreTint,
                    modifier = Modifier.size(42.dp),
                )
            }
        }
    }
}
