package me.rerere.rikkahub.ui.pages.onboarding

import android.Manifest
import android.content.Context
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.LaunchedEffect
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.R
import me.rerere.rikkahub.utils.LocalCrashDiagnostics
import me.rerere.rikkahub.ui.hooks.HapticPattern
import me.rerere.rikkahub.ui.hooks.rememberPremiumHaptics
import me.rerere.rikkahub.ui.theme.AppShapes
import me.rerere.rikkahub.weather.AndroidWeatherLocation
import me.rerere.rikkahub.weather.DeviceLocationResult
import me.rerere.rikkahub.weather.WeatherAndroid
import me.rerere.rikkahub.weather.WeatherLocationSource
import me.rerere.rikkahub.ui.pages.weather.ManualWeatherTownChooser
import me.rerere.rikkahub.weather.locateForWeather

private enum class PermissionWizardStep {
    NOTIFICATIONS,
    LOCATION,
    CAMERA,
    STORAGE,
    BATTERY,
    ONLINE_MAP,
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
    weatherLocationSource: (Context) -> WeatherLocationSource = { AndroidWeatherLocation(it.applicationContext) },
    hapticsEnabled: Boolean? = null,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = rememberPremiumHaptics(hapticsEnabled)
    val scope = rememberCoroutineScope()
    val areaLabel = stringResource(R.string.wx_current_area)

    val steps = PermissionWizardStep.entries
    var savedStep by rememberSaveable {
        val checkpoint = DevicePermissionPrefs.openStep(context)
        mutableIntStateOf(steps.indexOfFirst { it.name == checkpoint }.coerceAtLeast(0))
    }
    val stepIndex = savedStep.coerceIn(0, steps.lastIndex)
    LaunchedEffect(stepIndex) {
        LocalCrashDiagnostics.stage = LocalCrashDiagnostics.Stage.valueOf(steps[stepIndex].name)
        if (savedStep !in steps.indices) savedStep = stepIndex
        DevicePermissionPrefs.rememberStep(context, steps[stepIndex].name)
    }
    var movingForward by rememberSaveable { mutableStateOf(true) }
    var revision by remember { mutableIntStateOf(0) }
    var requesting by remember { mutableStateOf(false) }

    var weatherFinding by remember { mutableStateOf(false) }
    var weatherAttemptedThisWizard by remember { mutableStateOf(false) }
    var weatherJob by remember { mutableStateOf<Job?>(null) }
    var weatherGeneration by remember { mutableIntStateOf(0) }
    var pendingWeatherStart by remember { mutableStateOf(false) }
    var chooserHint by remember { mutableStateOf<String?>(null) }
    var showManualWeatherTown by remember { mutableStateOf(false) }
    var showBatteryReview by remember { mutableStateOf(false) }
    var showMapConsent by remember { mutableStateOf(false) }
    var mapSaving by remember { mutableStateOf(false) }
    var completing by remember { mutableStateOf(false) }
    fun areaSaved() = runCatching { WeatherAndroid.repository(context).selectedPlace() != null }
        .getOrDefault(false)
    var weatherFound by remember { mutableStateOf(areaSaved()) }
    var weatherStatusHint by rememberSaveable { mutableStateOf<String?>(null) }

    val notificationRuntimeSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val notificationsReady = remember(context, revision) {
        DevicePermissionPrefs.isNotificationsEnabled(context)
    }
    val locationReady = remember(context, revision) {
        DevicePermissionPrefs.isLocationGranted(context)
    }
    val locationServiceEnabled = remember(context, revision) {
        DevicePermissionPrefs.isLocationServiceEnabled(context)
    }
    val cameraReady = remember(context, revision) {
        DevicePermissionPrefs.isCameraGranted(context)
    }
    val photoAvailable = remember(context, revision) { DevicePermissionPrefs.isPhotoPickerAvailable(context) }
    val filesAvailable = remember(context, revision) { DevicePermissionPrefs.isFileChooserAvailable(context) }
    val storageReady = photoAvailable || filesAvailable
    val notificationRuntimeGranted = !notificationRuntimeSupported ||
        DevicePermissionPrefs.isPermissionGranted(context, Manifest.permission.POST_NOTIFICATIONS)
    val notificationStatus = DevicePermissionPrefs.status(context, DevicePermissionPrefs.KEY_NOTIFICATIONS,
        notificationRuntimeGranted, Manifest.permission.POST_NOTIFICATIONS,
        runtimeSupported = notificationRuntimeSupported, serviceEnabled = notificationsReady)
    val locationStatus = DevicePermissionPrefs.status(context, DevicePermissionPrefs.KEY_LOCATION,
        locationReady, Manifest.permission.ACCESS_COARSE_LOCATION, serviceEnabled = locationServiceEnabled)
    val cameraStatus = DevicePermissionPrefs.status(context, DevicePermissionPrefs.KEY_CAMERA,
        cameraReady, Manifest.permission.CAMERA)
    val photoTest = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        chooserHint = context.getString(if (uri != null) R.string.device_permission_chooser_test_ok else R.string.device_permission_chooser_cancelled)
        // No read, import, retained grant, upload or history entry.
    }
    val filesTest = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        chooserHint = context.getString(if (uri != null) R.string.device_permission_chooser_test_ok else R.string.device_permission_chooser_cancelled)
    }
    fun openAppSettings(notifications: Boolean = false) {
        val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        val target = if (notifications) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName) else fallback
        runCatching { context.startActivity(target) }.onFailure {
            runCatching { context.startActivity(fallback) }.onFailure {
                Toast.makeText(context, R.string.device_permission_open_failed, Toast.LENGTH_LONG).show()
            }
        }
    }
    fun openLocationSettings() {
        if (!DevicePermissionPrefs.openLocationReview(context)) {
            Toast.makeText(context, R.string.device_permission_open_failed, Toast.LENGTH_LONG).show()
        }
    }
    fun cancelWeather(status: Int? = null) {
        pendingWeatherStart = false
        weatherGeneration++
        weatherJob?.cancel()
        weatherJob = null
        weatherFinding = false
        WeatherAndroid.cancelInitialLocation(context)
        weatherStatusHint = status?.let { context.getString(it) }
    }

    // Changing wizard steps does not cancel the shared one-shot foreground request.
    // A permission dialog may pause the visible activity. Only leaving the visible
    // activity (ON_STOP), disposing the wizard, or an explicit cancellation stops it.
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                revision++
                weatherFound = areaSaved()
            }
            if (event == Lifecycle.Event.ON_STOP && (weatherFinding || pendingWeatherStart)) {
                cancelWeather(R.string.wizard_loc_search_stopped)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (weatherFinding || pendingWeatherStart) cancelWeather()
        }
    }
    fun markSkippedStep(step: PermissionWizardStep) {
        when (step) {
            PermissionWizardStep.NOTIFICATIONS -> DevicePermissionPrefs.markSkipped(context, DevicePermissionPrefs.KEY_NOTIFICATIONS)
            PermissionWizardStep.LOCATION -> { DevicePermissionPrefs.markSkipped(context, DevicePermissionPrefs.KEY_LOCATION); cancelWeather() }
            PermissionWizardStep.CAMERA -> DevicePermissionPrefs.markSkipped(context, DevicePermissionPrefs.KEY_CAMERA)
            else -> Unit
        }
        revision++
    }
    val batteryUnrestricted = remember(context, revision) {
        DevicePermissionPrefs.isBatteryUnrestricted(context)
    }
    val publicMapEnabled = remember(context, revision) {
        FarmPublicMapConsent.enabled(context)
    }

    fun completeReview() {
        if (completing) return
        completing = true
        if (weatherFinding || pendingWeatherStart) cancelWeather()
        DevicePermissionPrefs.markSetupReviewed(context)
        onComplete()
    }
    fun goNext() {
        movingForward = true
        if (completing || mapSaving || savedStep != stepIndex) return
        if (stepIndex < steps.lastIndex) {
            savedStep = stepIndex + 1
        } else {
            completeReview()
        }
    }

    fun goBack() {
        if (completing || mapSaving || savedStep != stepIndex) return
        if (steps[stepIndex] == PermissionWizardStep.LOCATION) cancelWeather()
        movingForward = false
        if (stepIndex > 0) savedStep = stepIndex - 1 else onBack()
    }

    androidx.activity.compose.BackHandler(enabled = !showManualWeatherTown && !showBatteryReview && !showMapConsent) {
        if (!requesting && !completing) goBack()
    }

    fun findWeatherImmediately() {
        if (weatherFinding || !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
            !DevicePermissionPrefs.isLocationGranted(context)) return
        if (!DevicePermissionPrefs.isLocationServiceEnabled(context)) {
            weatherStatusHint = context.getString(R.string.wizard_location_services_off)
            return
        }
        if (areaSaved()) { weatherFound = true; return }
        weatherFinding = true
        weatherAttemptedThisWizard = true
        weatherStatusHint = null
        val generation = ++weatherGeneration
        weatherJob = scope.launch {
            var claim: String? = null
            try {
                // The wizard's search is one explicit attempt; a failed/cancelled
                // result cannot schedule later reads from Home or Weather.
                val source = weatherLocationSource(context)
                if (!source.hasPermission() || !source.isEnabled()) {
                    weatherStatusHint = context.getString(R.string.wizard_loc_unavailable)
                    return@launch
                }
                WeatherAndroid.allowInitialLocation(context, maxAttempts = 1)
                // Claim synchronously before starting a bounded foreground fix.
                claim = WeatherAndroid.claimInitialLocation(context, true)
                val token = claim
                if (token == null) {
                    weatherStatusHint = context.getString(R.string.wizard_loc_unavailable)
                    return@launch
                }
                when (val result = locateForWeather(source, areaLabel, overallTimeoutMs = 12_000L)) {
                    is DeviceLocationResult.Area -> {
                        ensureActive()
                        if (weatherGeneration != generation ||
                            !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) ||
                            !source.hasPermission() || !source.isEnabled()) return@launch
                        val saved = WeatherAndroid.chooseInitialLocation(context, result.place, token)
                        weatherFound = saved || WeatherAndroid.repository(context).selectedPlace() != null
                        weatherStatusHint = if (weatherFound) context.getString(R.string.wizard_loc_found)
                            else context.getString(R.string.wizard_loc_unavailable)
                    }
                    is DeviceLocationResult.Failed -> weatherStatusHint = context.getString(
                        if (result.issue == me.rerere.rikkahub.weather.DeviceLocationIssue.Disabled)
                            R.string.wizard_loc_failed_turn_on else R.string.wizard_loc_unavailable)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { weatherStatusHint = context.getString(R.string.wizard_loc_unavailable) }
            finally {
                claim?.let { WeatherAndroid.releaseInitialLocation(context, it) }
                if (weatherGeneration == generation) {
                    // If setup/claim threw before returning a token, do not leave
                    // persistent consent for a later automatic location attempt.
                    if (claim == null) WeatherAndroid.cancelInitialLocation(context)
                    weatherFinding = false
                    weatherJob = null
                    revision++
                }
            }
        }
    }

    LaunchedEffect(revision, pendingWeatherStart, stepIndex) {
        if (pendingWeatherStart && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            pendingWeatherStart = false
            findWeatherImmediately()
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        requesting = false
        DevicePermissionPrefs.markAttempted(context, DevicePermissionPrefs.KEY_NOTIFICATIONS)
        revision++
        if (steps.getOrNull(savedStep) == PermissionWizardStep.NOTIFICATIONS && DevicePermissionPrefs.isNotificationsEnabled(context)) goNext()
    }

    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        requesting = false
        DevicePermissionPrefs.markAttempted(context, DevicePermissionPrefs.KEY_LOCATION)
        val granted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted && steps.getOrNull(savedStep) == PermissionWizardStep.LOCATION) pendingWeatherStart = true
        revision++
        // Start the disclosed one-shot request; Next may move on while it runs.
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        requesting = false
        DevicePermissionPrefs.markAttempted(context, DevicePermissionPrefs.KEY_CAMERA)
        revision++
        if (steps.getOrNull(savedStep) == PermissionWizardStep.CAMERA && DevicePermissionPrefs.isCameraGranted(context)) goNext()
    }

    fun openBatteryReview() {
        if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        haptics.perform(HapticPattern.Pop)
        if (DevicePermissionPrefs.openBatteryReview(context)) {
            DevicePermissionPrefs.markAttempted(context, DevicePermissionPrefs.KEY_BATTERY)
        } else Toast.makeText(context, R.string.device_permission_open_failed, Toast.LENGTH_LONG).show()
    }

    fun openBatteryAppInfo() {
        if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        haptics.perform(HapticPattern.Tick)
        if (DevicePermissionPrefs.openBatteryAppInfo(context)) {
            DevicePermissionPrefs.markAttempted(context, DevicePermissionPrefs.KEY_BATTERY)
        } else Toast.makeText(context, R.string.device_permission_open_failed, Toast.LENGTH_LONG).show()
    }

    fun persistMapChoice(enabled: Boolean) {
        if (mapSaving || !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        mapSaving = true
        scope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    FarmPublicMapConsent.setEnabled(context.applicationContext, enabled)
                }
                if (!saved) Toast.makeText(context, R.string.wizard_map_save_failed, Toast.LENGTH_LONG).show()
                revision++
            } finally { mapSaving = false }
        }
    }

    val currentStep = steps[stepIndex]
    if (showBatteryReview && currentStep == PermissionWizardStep.BATTERY) {
        AlertDialog(
            onDismissRequest = { showBatteryReview = false },
            title = { Text(stringResource(R.string.wizard_battery_review_dialog_title)) },
            text = { Text(stringResource(R.string.wizard_battery_review_dialog_body)) },
            confirmButton = {
                TextButton(onClick = { showBatteryReview = false; openBatteryReview() }) {
                    Text(stringResource(R.string.device_permission_settings))
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatteryReview = false }) {
                    Text(stringResource(R.string.wizard_optional_not_now))
                }
            },
        )
    }
    if (showMapConsent && currentStep == PermissionWizardStep.ONLINE_MAP) {
        AlertDialog(
            onDismissRequest = { showMapConsent = false },
            title = { Text(stringResource(R.string.wizard_map_consent_dialog_title)) },
            text = { Text(stringResource(R.string.device_permission_public_map_use)) },
            confirmButton = {
                TextButton(onClick = { showMapConsent = false; persistMapChoice(true) }) {
                    Text(stringResource(R.string.wizard_map_consent_enable))
                }
            },
            dismissButton = {
                TextButton(onClick = { showMapConsent = false }) {
                    Text(stringResource(R.string.wizard_optional_not_now))
                }
            },
        )
    }
    if (showManualWeatherTown && currentStep == PermissionWizardStep.LOCATION) {
        ManualWeatherTownChooser(onDismiss = { showManualWeatherTown = false }, onChoose = { place ->
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                cancelWeather()
                weatherFound = runCatching {
                    WeatherAndroid.repository(context).choose(place)
                    areaSaved()
                }.getOrDefault(false)
                weatherStatusHint = context.getString(if (weatherFound) R.string.wizard_loc_found else R.string.wizard_loc_unavailable)
                revision++
            }
            showManualWeatherTown = false
        })
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        // Keep the skip action visible at larger font sizes.
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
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
                        text = stringResource(R.string.wizard_step_counter, stepIndex + 3, 10),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            TextButton(
                enabled = !requesting && !mapSaving && !completing,
                onClick = {
                    if (requesting || mapSaving || completing || savedStep != stepIndex) return@TextButton
                    haptics.perform(HapticPattern.Tick)
                    steps.drop(stepIndex).forEach(::markSkippedStep)
                    cancelWeather()
                    completeReview()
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
                        fadeOut(tween(0))
                },
                label = "permission_wizard_step",
            ) { step ->
                if (step != currentStep) return@AnimatedContent
                val scroll = rememberScrollState()
                val config = androidx.compose.ui.platform.LocalConfiguration.current
                val compact = config.screenHeightDp < 720 || config.fontScale > 1.1f
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(scroll),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 18.dp),
                ) {
                    val (icon, title, desc, ready, statusText) = when (step) {
                        PermissionWizardStep.NOTIFICATIONS -> StepMeta(
                            icon = Icons.Rounded.NotificationsActive,
                            title = stringResource(R.string.wizard_notif_title),
                            desc = stringResource(R.string.wizard_notif_desc),
                            ready = notificationsReady,
                            statusText = stringResource(notificationStatus.label),
                        )
                        PermissionWizardStep.LOCATION -> StepMeta(
                            icon = Icons.Rounded.LocationOn,
                            title = stringResource(R.string.wizard_loc_title),
                            desc = stringResource(R.string.wizard_loc_desc),
                            ready = locationReady && locationServiceEnabled,
                            statusText = when {
                                locationReady && !locationServiceEnabled -> stringResource(R.string.wizard_location_services_off)
                                weatherFinding -> stringResource(R.string.wizard_loc_finding)
                                !locationReady -> stringResource(locationStatus.label)
                                weatherFound -> stringResource(R.string.wizard_loc_found)
                                else -> stringResource(locationStatus.label)
                            },
                        )
                        PermissionWizardStep.CAMERA -> StepMeta(
                            icon = Icons.Rounded.CameraAlt,
                            title = stringResource(R.string.wizard_cam_title),
                            desc = stringResource(R.string.wizard_cam_desc),
                            ready = cameraReady,
                            statusText = stringResource(cameraStatus.label),
                        )
                        PermissionWizardStep.STORAGE -> StepMeta(
                            icon = Icons.Rounded.FolderOpen,
                            title = stringResource(R.string.wizard_storage_title),
                            desc = stringResource(R.string.wizard_storage_desc),
                            ready = false, // Chooser capability is not an Android permission grant.
                            statusText = stringResource(if (storageReady) R.string.device_permission_storage_ready
                                else R.string.device_permission_chooser_unavailable),
                        )
                        PermissionWizardStep.BATTERY -> StepMeta(
                            icon = Icons.Rounded.BatteryChargingFull,
                            title = stringResource(R.string.device_permission_battery),
                            desc = stringResource(R.string.device_permission_battery_use),
                            ready = batteryUnrestricted,
                            statusText = stringResource(if (batteryUnrestricted) R.string.wizard_bg_ready
                                else R.string.device_permission_battery_optimized),
                        )
                        PermissionWizardStep.ONLINE_MAP -> StepMeta(
                            icon = Icons.Rounded.Map,
                            title = stringResource(R.string.device_permission_public_map),
                            desc = stringResource(R.string.device_permission_public_map_use),
                            ready = publicMapEnabled,
                            statusText = stringResource(if (publicMapEnabled) R.string.device_permission_map_enabled
                                else R.string.device_permission_map_disabled),
                        )
                    }

                    // Leave enough room for both review buttons and the map switch on short screens.
                    if (!compact) WizardHeroBadge(icon = icon, ready = ready)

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

                    // Legacy notification reading is kept in Settings, not normal first-launch setup.

                    // Extra interactive controls per step
                    AnimatedVisibility(visible = step == PermissionWizardStep.LOCATION && locationReady && locationServiceEnabled && !weatherFound) {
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

                    if (step == PermissionWizardStep.STORAGE) {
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
                    if (step == PermissionWizardStep.LOCATION) {
                        TextButton(onClick = { cancelWeather(); showManualWeatherTown = true }) {
                            Text(stringResource(R.string.wizard_manual_town))
                        }
                        if (weatherFound && (!locationReady || !locationServiceEnabled)) {
                            Text(stringResource(R.string.wizard_saved_area_available), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (step == PermissionWizardStep.LOCATION && weatherFinding) {
                        Text(
                            stringResource(R.string.wizard_loc_continue_hint),
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center,
                        )
                        TextButton(onClick = { cancelWeather(R.string.wizard_loc_cancelled) }) {
                            Text(stringResource(R.string.wizard_cancel_location))
                        }
                    }

                    if (step == PermissionWizardStep.BATTERY) {
                        OutlinedButton(onClick = { showBatteryReview = true }, shape = AppShapes.ButtonRounded,
                            modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.BatteryChargingFull, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.wizard_bg_allow_btn))
                        }
                        TextButton(onClick = ::openBatteryAppInfo, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.device_permission_battery_app_info))
                        }
                    }
                    if (step == PermissionWizardStep.ONLINE_MAP) {
                        Surface(modifier = Modifier.fillMaxWidth(), shape = AppShapes.CardLarge,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(stringResource(R.string.device_permission_public_map), modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleSmall)
                                Switch(checked = publicMapEnabled, enabled = !mapSaving,
                                    onCheckedChange = { enabled ->
                                        haptics.perform(HapticPattern.Tick)
                                        if (enabled && !publicMapEnabled) showMapConsent = true
                                        else if (!enabled) persistMapChoice(false)
                                    },
                                    modifier = Modifier.semantics { contentDescription = context.getString(R.string.device_permission_public_map) })
                            }
                        }
                    }
                }
            }
        }

        // A compact, dismissible progress row stays visible on following permission
        // steps until the request ends. No background location permission is used.
        if (currentStep != PermissionWizardStep.LOCATION && weatherAttemptedThisWizard &&
            (weatherFinding || weatherStatusHint != null)) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                shape = AppShapes.CardLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (weatherFinding) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            text = if (weatherFinding) stringResource(R.string.wizard_loc_continue_status)
                            else weatherStatusHint.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (weatherFinding) {
                        TextButton(onClick = { cancelWeather(R.string.wizard_loc_cancelled) }) {
                            Text(stringResource(R.string.wizard_cancel_location))
                        }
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
                PermissionWizardStep.NOTIFICATIONS -> notificationRuntimeSupported && !notificationRuntimeGranted &&
                    shouldRequestDevicePermission(true, false, DevicePermissionPrefs.hasAttempted(context, DevicePermissionPrefs.KEY_NOTIFICATIONS),
                        DevicePermissionPrefs.rationale(context, Manifest.permission.POST_NOTIFICATIONS))
                PermissionWizardStep.LOCATION -> !locationReady && shouldRequestDevicePermission(true, false,
                    DevicePermissionPrefs.hasAttempted(context, DevicePermissionPrefs.KEY_LOCATION),
                    DevicePermissionPrefs.rationale(context, Manifest.permission.ACCESS_COARSE_LOCATION))
                PermissionWizardStep.CAMERA -> !cameraReady && shouldRequestDevicePermission(true, false,
                    DevicePermissionPrefs.hasAttempted(context, DevicePermissionPrefs.KEY_CAMERA),
                    DevicePermissionPrefs.rationale(context, Manifest.permission.CAMERA))
                PermissionWizardStep.STORAGE -> false
                PermissionWizardStep.BATTERY, PermissionWizardStep.ONLINE_MAP -> false
            }
            val locationMasterOff = currentStep == PermissionWizardStep.LOCATION && locationReady && !locationServiceEnabled
            val needsSettings = when (currentStep) {
                PermissionWizardStep.NOTIFICATIONS -> !notificationsReady && !primaryNeedsPopup
                PermissionWizardStep.LOCATION -> !locationReady && !primaryNeedsPopup
                PermissionWizardStep.CAMERA -> !cameraReady && !primaryNeedsPopup
                else -> false
            }
            val primaryLabel = when {
                locationMasterOff -> stringResource(R.string.device_permission_location_settings)
                needsSettings -> stringResource(R.string.device_permission_settings)
                primaryNeedsPopup && currentStep == PermissionWizardStep.LOCATION -> stringResource(R.string.device_permission_request)
                primaryNeedsPopup -> stringResource(R.string.wizard_allow_and_next)
                else -> stringResource(R.string.wizard_next)
            }
            Button(
                enabled = !requesting && !mapSaving && !completing,
                onClick = {
                    if (requesting || mapSaving || completing || savedStep != stepIndex || !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@Button
                    haptics.perform(HapticPattern.Pop)
                    when (currentStep) {
                        PermissionWizardStep.NOTIFICATIONS -> {
                            if (primaryNeedsPopup) {
                                requesting = true
                                runCatching { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                                    .onFailure { requesting = false; openAppSettings(true) }
                            } else if (needsSettings) openAppSettings(true) else goNext()
                        }
                        PermissionWizardStep.LOCATION -> {
                            if (primaryNeedsPopup) {
                                requesting = true
                                runCatching { locationLauncher.launch(DevicePermissionPrefs.locationRequestPermissions()) }
                                    .onFailure { requesting = false; openAppSettings() }
                            } else if (locationMasterOff) openLocationSettings()
                            else if (needsSettings) openAppSettings() else goNext()
                        }
                        PermissionWizardStep.CAMERA -> {
                            if (primaryNeedsPopup) {
                                requesting = true
                                runCatching { cameraLauncher.launch(Manifest.permission.CAMERA) }
                                    .onFailure { requesting = false; openAppSettings() }
                            } else if (needsSettings) openAppSettings() else goNext()
                        }
                        PermissionWizardStep.STORAGE -> goNext()
                        PermissionWizardStep.BATTERY, PermissionWizardStep.ONLINE_MAP -> goNext()
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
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
                TextButton(enabled = !requesting && !mapSaving && !completing, onClick = { haptics.perform(HapticPattern.Tick); goBack() }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.wizard_back))
                }
                TextButton(enabled = !requesting && !mapSaving && !completing, onClick = { if (!requesting && !mapSaving && !completing && savedStep == stepIndex) { haptics.perform(HapticPattern.Tick); markSkippedStep(currentStep); goNext() } }) {
                    Text(stringResource(R.string.wizard_skip))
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
