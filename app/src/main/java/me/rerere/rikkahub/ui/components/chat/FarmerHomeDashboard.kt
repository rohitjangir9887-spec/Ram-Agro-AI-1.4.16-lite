package me.rerere.rikkahub.ui.components.chat

import android.animation.ValueAnimator
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import me.rerere.rikkahub.ui.pages.weather.WeatherUseLocationDialog
import me.rerere.rikkahub.ui.pages.weather.displayWeatherPlace
import me.rerere.rikkahub.weather.WeatherOrigin
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.core.os.ConfigurationCompat
import com.ramagro.ai.FarmEntry
import java.util.Locale
import java.text.SimpleDateFormat
import me.rerere.rikkahub.ui.pages.weather.DaylightArc
import me.rerere.rikkahub.ui.pages.weather.timeLabel
import me.rerere.rikkahub.ui.pages.weather.number
import android.text.format.DateFormat
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.NewChatHeaderStyle
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.ui.components.ui.Greeting
import me.rerere.rikkahub.ui.context.LocalChatAnimationsEnabled
import me.rerere.rikkahub.ui.pages.weather.WeatherGlyph
import me.rerere.rikkahub.ui.pages.weather.label
import me.rerere.rikkahub.weather.WeatherAndroid
import me.rerere.rikkahub.weather.AndroidWeatherLocation
import me.rerere.rikkahub.weather.DeviceLocationResult
import me.rerere.rikkahub.weather.DeviceLocationIssue
import me.rerere.rikkahub.weather.locateForWeather
import me.rerere.rikkahub.weather.WeatherKind
import me.rerere.rikkahub.weather.WeatherSnapshot
import me.rerere.rikkahub.weather.WeatherPlace
import me.rerere.rikkahub.weather.WeatherSelection
import android.os.SystemClock
import me.rerere.rikkahub.weather.ageAt
import me.rerere.rikkahub.weather.homeDaylight
import me.rerere.rikkahub.weather.homeRainChance
import java.util.Date
import kotlin.math.roundToInt

@Composable
internal fun FarmerHomeDashboard(
    assistant: Assistant, headerStyle: NewChatHeaderStyle,
    onWeather: () -> Unit, onFarmEntry: (FarmEntry) -> Unit, onCropAdvice: () -> Unit,
    modifier: Modifier = Modifier,
    homeScrollBottomInset: Dp = 0.dp,
    onHomeDraft: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var weather by remember { mutableStateOf<WeatherSnapshot?>(null) }
    var hasPlace by remember(context) { mutableStateOf(runCatching { WeatherAndroid.repository(context).selectedPlace() != null }.getOrDefault(false)) }
    var showLocationConsent by rememberSaveable { mutableStateOf(false) }
    var resumed by remember { mutableStateOf(false) }
    var initialLocating by remember { mutableStateOf(false) }
    var initialLocationIssue by remember { mutableStateOf<DeviceLocationIssue?>(null) }
    val areaLabel = stringResource(R.string.wx_current_area)
    // The place picker disclosed foreground forecasts for the chosen area. No new GPS reads,
    // location tracking or background transport. Retry failed refreshes at most once per 5 minutes.
    var previousSelection by remember { mutableStateOf<WeatherSelection?>(null) }
    var lastAttemptAt by remember { mutableLongStateOf(-1L) }
    var refreshing by remember { mutableStateOf(false) }
    var refreshMessage by remember { mutableStateOf<Int?>(null) }
    val refreshRequests = remember { Channel<Unit>(Channel.CONFLATED) }
    LaunchedEffect(lifecycle, context, showLocationConsent) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            resumed = true
            try {
                var manual = false
                while (true) {
                    try {
                        val source = AndroidWeatherLocation(context.applicationContext)
                        val claimed = if (!showLocationConsent) withContext(Dispatchers.IO) {
                            WeatherAndroid.claimInitialLocation(context, source.hasPermission())
                        } else null
                        if (claimed != null) {
                            initialLocating = true
                            try {
                                val result = locateForWeather(source, areaLabel)
                                when (result) {
                                    is DeviceLocationResult.Area -> if (
                                        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && source.hasPermission()
                                    ) withContext(Dispatchers.IO) { WeatherAndroid.chooseInitialLocation(context, result.place, claimed) }
                                    is DeviceLocationResult.Failed -> initialLocationIssue = result.issue
                                }
                            } finally {
                                WeatherAndroid.releaseInitialLocation(context, claimed)
                                initialLocating = false
                            }
                        }
                        now = System.currentTimeMillis()
                        val repository = WeatherAndroid.repository(context)
                        val selected = withContext(Dispatchers.IO) { repository.selection() }
                        val place = selected.place
                        if (selected != previousSelection) {
                            previousSelection = selected; lastAttemptAt = -1L; weather = null; refreshMessage = null
                        }
                        hasPlace = place != null
                        if (hasPlace) initialLocationIssue = null
                        val cached = withContext(Dispatchers.IO) {
                            repository.cachedHomeSnapshot()?.takeIf { repository.selection() == selected }
                        }
                        val tick = SystemClock.elapsedRealtime()
                        weather = cached
                        val automatic = (cached == null || cached.origin == WeatherOrigin.OfflineCache) &&
                            (lastAttemptAt < 0L || tick - lastAttemptAt >= 300_000L)
                        if (place != null && (manual || automatic)) {
                            if (manual && lastAttemptAt >= 0L && tick - lastAttemptAt < 30_000L) {
                                refreshMessage = R.string.fh_refresh_wait
                            } else {
                                lastAttemptAt = tick
                                refreshing = true
                                refreshMessage = null
                                try {
                                    val result = withContext(Dispatchers.IO) { repository.refreshSelectedHome(forceRefresh = manual, selected = selected) }
                                    val stillSelected = withContext(Dispatchers.IO) { repository.selection() == selected }
                                    if (stillSelected) {
                                        weather = result ?: cached
                                        if (manual) refreshMessage = when {
                                            result == null -> R.string.fh_refresh_failed
                                            result.origin == WeatherOrigin.OfflineCache -> result.refreshIssue?.label() ?: R.string.fh_refresh_failed
                                            result.origin == WeatherOrigin.Network -> R.string.fh_refresh_done
                                            else -> R.string.fh_refresh_recent
                                        }
                                    } else { weather = null; refreshMessage = null }
                                } finally { refreshing = false }
                            }
                        }
                    } catch (cancel: kotlinx.coroutines.CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        // A broken provider or local forecast does not stop subsequent refresh/retry.
                        weather = null
                        refreshMessage = R.string.fh_refresh_failed
                        refreshing = false
                    }
                    manual = withTimeoutOrNull((60_000L - System.currentTimeMillis() % 60_000L).coerceAtLeast(100L)) {
                        refreshRequests.receive()
                        true
                    } ?: false
                }
            } finally {
                resumed = false
                refreshing = false
                refreshRequests.tryReceive()
            }
        }
    }
    // React to the authoritative saved forecast on the visible Home, including
    // writes from the consent-bound worker. This is cache-only, not another fetch.
    LaunchedEffect(lifecycle, context) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            WeatherAndroid.observeForecastChanges(context).collectLatest {
                val repository = WeatherAndroid.repository(context)
                val (selected, cached) = withContext(Dispatchers.IO) {
                    repository.selection().let { it to repository.cachedHomeSnapshot()?.takeIf { report -> report.place == it.place } }
                }
                if (withContext(Dispatchers.IO) { repository.selection() == selected }) {
                    hasPlace = selected.place != null
                    weather = cached
                }
            }
        }
    }
    val animationEnabled = LocalChatAnimationsEnabled.current && resumed && ValueAnimator.areAnimatorsEnabled() &&
        !me.rerere.rikkahub.ui.motion.LocalMotionPolicy.current.reduceMotion

    val scroll = rememberScrollState()
    Column(
        modifier = modifier.fillMaxWidth().verticalScroll(scroll)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            // Inside the scroll content: final tile still scrolls above the dock.
            .padding(bottom = homeScrollBottomInset),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.app_name), Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            TextButton(onClick = onWeather) {
                Icon(Icons.Rounded.CloudQueue, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(5.dp))
                Text(stringResource(R.string.fh_weather))
            }
            IconButton(onClick = {
                if (resumed && hasPlace && !refreshing) refreshRequests.trySend(Unit)
            }, enabled = resumed && hasPlace && !refreshing,
                modifier = Modifier.testTag("home_weather_refresh")) {
                if (refreshing) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                else Icon(Icons.Rounded.Refresh, stringResource(R.string.wx_refresh))
            }
        }
        if (refreshing) Text(stringResource(R.string.wx_refreshing), style = MaterialTheme.typography.bodySmall)
        else refreshMessage?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (initialLocating) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(stringResource(R.string.wx_locating), style = MaterialTheme.typography.bodySmall)
        }
        if (!hasPlace) initialLocationIssue?.let { issue ->
            Text(stringResource(when (issue) {
                DeviceLocationIssue.Permission -> R.string.wx_permission_missing
                DeviceLocationIssue.Disabled -> R.string.wx_location_off
                DeviceLocationIssue.Timeout -> R.string.wx_location_timeout
                DeviceLocationIssue.Unavailable -> R.string.wx_location_unavailable
            }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = {
                val target = if (issue == DeviceLocationIssue.Permission)
                    android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.fromParts("package", context.packageName, null))
                else android.content.Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                runCatching { context.startActivity(target) }
            }) { Text(stringResource(if (issue == DeviceLocationIssue.Permission) R.string.wx_app_settings else R.string.wx_location_settings)) }
        }
        if (headerStyle != NewChatHeaderStyle.NONE) {
            // Cancel playback as the swipe begins, before the greeting leaves the viewport.
            HomeGreetingCard(assistant, now, animationEnabled && !scroll.isScrollInProgress, weather)
        }
        val hi = LocalConfiguration.current.locales[0].language == "hi"
        FarmTalkRow(hi, animationEnabled && !scroll.isScrollInProgress, onHomeDraft)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            val scanColor = if (MaterialTheme.colorScheme.surface.luminance() < .5f) Color(0xFF99E77F) else Color(0xFF357638)
            val scanInteraction = remember { MutableInteractionSource() }
            val scanPressed by scanInteraction.collectIsPressedAsState()
            val scanScale by animateFloatAsState(if (animationEnabled && scanPressed) .975f else 1f,
                animationSpec = tween(if (animationEnabled) 130 else 0), label = "scan-touch")
            Surface(onClick = { onFarmEntry(FarmEntry.CropObservation) },
                interactionSource = scanInteraction,
                modifier = Modifier.weight(1f).graphicsLayer { scaleX = scanScale; scaleY = scanScale },
                shape = RoundedCornerShape(18.dp), color = scanColor.copy(alpha = .08f),
                border = BorderStroke(1.dp, scanColor.copy(alpha = .7f))) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(Icons.Rounded.CenterFocusStrong, null, tint = scanColor, modifier = Modifier.size(42.dp))
                    Column {
                        Text(stringResource(R.string.fh_crop), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(stringResource(R.string.fh_crop_sub), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }

                }
            }
            Surface(onClick = onWeather, modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(Icons.Rounded.CloudQueue, null, tint = Color(0xFF88C8FA), modifier = Modifier.size(42.dp))
                    val rain = homeRainChance(weather?.report, now)
                    Text((if (hi) "बारिश" else "Rain") + (rain?.let { " $it%" } ?: ""),
                        fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Text(if (hi) "मौसम देखें" else "View forecast", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Surface(onClick = { onFarmEntry(FarmEntry.SavedRecords) },
            shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth().testTag("home_previous_checks")) {
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.PhotoLibrary, null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text(if (hi) "पिछली जाँच" else "Previous checks", fontWeight = FontWeight.Bold)
                    Text(if (hi) "सहेजी हुई फ़ोटो और रिपोर्ट देखें" else "View saved photos and reports",
                        style = MaterialTheme.typography.bodySmall)
                }
                Icon(Icons.Rounded.ChevronRight, null)
            }
        }
        FarmShortcuts(hi, onHomeDraft, onFarmEntry)
        HomeMapShortcut(onClick = { onFarmEntry(FarmEntry.FieldMap) })
        HomeWeatherCard(weather, hasPlace, now, animationEnabled, onWeather,
            onUseLocation = { showLocationConsent = true })
        Text(stringResource(R.string.fh_farm_heading), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        HomeTileGrid(listOf(
            HomeTile(Icons.Rounded.DateRange, R.string.fh_calendar, R.string.fh_calendar_sub, Color(0xFF91D7A0)) { onFarmEntry(FarmEntry.CropCalendar) },
            HomeTile(Icons.Rounded.WaterDrop, R.string.fh_irrigation, R.string.fh_irrigation_sub, Color(0xFF80C6E7)) { onFarmEntry(FarmEntry.RainIrrigation) },
            HomeTile(Icons.Rounded.Calculate, R.string.fh_fertilizer, R.string.fh_fertilizer_sub, Color(0xFFECD777)) { onFarmEntry(FarmEntry.Fertilizer) },
            HomeTile(Icons.Rounded.Grass, R.string.fh_seed, R.string.fh_seed_sub, Color(0xFFD9B770)) { onFarmEntry(FarmEntry.SeedWater) },
            HomeTile(Icons.Rounded.AccountBalance, R.string.fh_schemes, R.string.fh_schemes_sub, Color(0xFF8FBCFB)) { onFarmEntry(FarmEntry.GovtSchemes) },
            HomeTile(Icons.Rounded.Eco, R.string.fh_advice, R.string.fh_advice_sub, Color(0xFF92D78D), onCropAdvice),
            HomeTile(Icons.Rounded.Folder, R.string.fh_records, R.string.fh_records_sub, Color(0xFFD1AEFF)) { onFarmEntry(FarmEntry.SavedRecords) },
            HomeTile(Icons.Rounded.Agriculture, R.string.fh_my_farms, R.string.fh_my_farms_sub, Color(0xFF91D7A0)) { onFarmEntry(FarmEntry.MyFarms) },
        ), animationEnabled)
    }
    if (showLocationConsent && !hasPlace) {
        WeatherUseLocationDialog(
            startOnEntry = true,
            onBack = { showLocationConsent = false; onWeather() },
            onDismiss = { showLocationConsent = false },
            onChoose = { place ->
                // The consent dialog rounds the one-shot device fix before saving or networking.
                WeatherAndroid.repository(context).choose(place)
                showLocationConsent = false
                hasPlace = true
                onWeather()
            }
        )
    }
}

/** One native local asset player shared with FarmTools, with app-level motion policy. */
@Composable private fun GreetingMascot(enabled: Boolean, modifier: Modifier = Modifier) {
    com.ramagro.ai.ui.components.FarmMascotAnimation(
        modifier = modifier,
        enabled = enabled,
        tapLabel = stringResource(R.string.fh_mascot),
        tapTag = "home_farmer_replay",
        bottomEnd = true,
    )
}

/** Original mascot, separate compact greeting and one direct field-map shortcut. */
@Composable private fun HomeGreetingCard(assistant: Assistant, now: Long, animationEnabled: Boolean, snapshot: WeatherSnapshot?) {
    val context = LocalContext.current
    val locale = ConfigurationCompat.getLocales(LocalConfiguration.current)[0] ?: Locale.getDefault()
    Surface(Modifier.fillMaxWidth().testTag("home_greeting_card"), shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        BoxWithConstraints(Modifier.fillMaxWidth().background(Brush.horizontalGradient(
            listOf(MaterialTheme.colorScheme.surfaceContainer, Color(0xFF759344).copy(alpha = .36f))
        )).padding(start = 14.dp, top = 8.dp, end = 6.dp)) {
            FarmSunrise(Modifier.matchParentSize())
            val mascotWidth = (maxWidth * if (LocalDensity.current.fontScale > 1.3f) .25f else .32f).coerceIn(66.dp, 125.dp)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.weight(1f).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    key(now / 60_000L) {
                        Greeting(style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), assistant = assistant)
                    }
                    Text(SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEE MMM d"), locale).format(Date(now)) +
                        " • " + DateFormat.getTimeFormat(context).format(Date(now)),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    snapshot?.let {
                        Text("${it.report.now.temperatureC.roundToInt()}°C · ${displayWeatherPlace(it.place, locale.language)}",
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                }
                GreetingMascot(animationEnabled, Modifier.width(mascotWidth).aspectRatio(344f / 280f))
            }
        }
    }
}

@Composable private fun HomeMapShortcut(onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth().testTag("farm_home_tile_${R.string.fh_map}"),
        shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val artWidth = if (maxWidth < 275.dp || LocalDensity.current.fontScale > 1.25f) 62.dp else 98.dp
            Row(Modifier.fillMaxWidth().heightIn(min = 66.dp).padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // Schematic art, not a loaded tile or the farmer's own map or saved boundary.
                HomeFieldMapArtwork(Modifier.width(artWidth).height(44.dp).clip(RoundedCornerShape(11.dp))
                    .clearAndSetSemantics { })
                VerticalDivider(Modifier.height(38.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.fh_map), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.fh_map_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Charcoal Minimal: actual selected forecast metrics, beautiful local condition art, no synthetic observations. */
@Composable private fun HomeWeatherCard(
    snapshot: WeatherSnapshot?, hasPlace: Boolean, now: Long, animationEnabled: Boolean, onWeather: () -> Unit, onUseLocation: () -> Unit
) {
    val context = LocalContext.current
    val locale = ConfigurationCompat.getLocales(LocalConfiguration.current)[0] ?: Locale.getDefault()
    val use24 = DateFormat.is24HourFormat(context)
    // Apply the same cache age guard as the forecast, rather than depicting old rain or sunlight as live.
    val weatherNow = if (snapshot != null && snapshot.fetchedAtMs > now) System.currentTimeMillis() else now
    val current = snapshot?.ageAt(weatherNow)
    val fresh = current != null && current.origin != WeatherOrigin.OfflineCache
    val daylight = homeDaylight(current?.report, weatherNow)
    val art = homeWeatherArt(current?.report?.now?.condition, daylight.isDay, fresh)
    val tone = homeWeatherTone(art, daylight.isDay)
    val base = MaterialTheme.colorScheme.surfaceContainer
    val darkSurface = base.luminance() < .4f
    val cardColor = if (tone == HomeWeatherTone.Neutral) base else
        lerp(base, homeWeatherAccent(tone), if (darkSurface) .13f else .07f)
    val detailAccent = if (darkSurface) Color(0xffb8ef62) else Color(0xff3f6212)
    val metricTint = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(modifier = Modifier.fillMaxWidth().testTag("home_weather_hero"),
        shape = RoundedCornerShape(22.dp), color = cardColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.fillMaxWidth()) {
            // Whole forecast remains an accessible direct entry to canonical Weather.
            Column(Modifier.fillMaxWidth().testTag("home_weather_open")
                .clickable(role = Role.Button, onClick = onWeather).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val artSize = if (maxWidth < 245.dp || LocalDensity.current.fontScale > 1.25f) 55.dp else 86.dp
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (current != null) {
                                val condition = current.report.now.condition
                                Text("${number(current.report.now.temperatureC, locale, 0)}°C · ${stringResource(condition.label())}",
                                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Icon(Icons.Rounded.LocationOn, null, tint = metricTint, modifier = Modifier.size(15.dp))
                                    Text(displayWeatherPlace(current.place, locale.language), modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodySmall, color = metricTint)
                                }
                                val savedTime = Date(current.fetchedAtMs)
                                val zone = java.util.TimeZone.getTimeZone(current.report.zone.id)
                                val localTime = DateFormat.getTimeFormat(context).apply { timeZone = zone }.format(savedTime)
                                val stamp = if (fresh) localTime else
                                    DateFormat.getDateFormat(context).apply { timeZone = zone }.format(savedTime) + " · " + localTime
                                val label = when (current.origin) {
                                    WeatherOrigin.Network -> R.string.fh_weather_updated
                                    WeatherOrigin.RecentCache -> R.string.wx_saved_weather_time
                                    WeatherOrigin.OfflineCache -> R.string.fh_weather_stale_time
                                }
                                Text(stringResource(label, stamp), color = metricTint, style = MaterialTheme.typography.labelSmall)
                            } else {
                                Text(stringResource(R.string.fh_weather), style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold)
                                Text(stringResource(if (hasPlace) R.string.fh_weather_refresh else R.string.fh_weather_set_location),
                                    style = MaterialTheme.typography.bodyMedium, color = metricTint)
                            }
                        }
                        HomeWeatherArtwork(art, animationEnabled && fresh, Modifier.size(artSize).clearAndSetSemantics { })
                    }
                }
                val metrics = current?.report?.now
                val rainChance = homeRainChance(current?.report, weatherNow)
                val phase = daylight.isDay?.let { stringResource(if (it) R.string.fh_day_phase_day else R.string.fh_day_phase_night) }
                HomeWeatherMetricTable(listOf(
                    CompactHomeMetric(R.string.fh_humidity, Icons.Rounded.WaterDrop, metricTint, metrics?.humidityPercent?.let { "${number(it.toDouble(), locale, 0)}%" }),
                    CompactHomeMetric(R.string.fh_wind, Icons.Rounded.Air, metricTint, metrics?.windKmh?.let { "${number(it, locale)} km/h" }),
                    CompactHomeMetric(R.string.fh_metric_rain_chance, Icons.Rounded.CloudQueue, metricTint, rainChance?.let { "${number(it.toDouble(), locale, 0)}%" }),
                    CompactHomeMetric(R.string.fh_metric_soil, Icons.Rounded.Layers, metricTint, metrics?.surfaceSoilMoisture?.let { "${number(it * 100.0, locale)}%" }),
                    CompactHomeMetric(R.string.fh_metric_recent_rain, Icons.Rounded.WaterDrop, metricTint, metrics?.precipitationMm?.let { "${number(it, locale)} mm" }),
                    CompactHomeMetric(R.string.fh_metric_daylight, if (daylight.isDay == true) Icons.Rounded.WbSunny else Icons.Rounded.Schedule, metricTint, phase),
                ))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.WbSunny, null, tint = metricTint, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.wx_rise), style = MaterialTheme.typography.labelSmall)
                        Text(timeLabel(daylight.sunrise, locale, use24), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    HomeVisibleDaylightArc(daylight.position, animationEnabled, Modifier.weight(1f).height(42.dp))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.WbSunny, null, tint = metricTint, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.wx_set), style = MaterialTheme.typography.labelSmall)
                        Text(timeLabel(daylight.sunset, locale, use24), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                }
                // Keep the complete source, rain chance and soil sensor disclosure.
                Text(stringResource(R.string.fh_weather_estimate_note), style = MaterialTheme.typography.labelSmall,
                    color = metricTint)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth().testTag("home_forecast_entry")
                    .clickable(role = Role.Button, onClick = onWeather).heightIn(min = 44.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.fh_four_day_forecast), modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    VerticalDivider(Modifier.height(23.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    Text(stringResource(R.string.fh_forecast_details), style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold, color = detailAccent)
                    Icon(Icons.Rounded.ChevronRight, null, modifier = Modifier.size(19.dp), tint = detailAccent)
                }
            }
            if (!hasPlace) {
                Text(stringResource(R.string.wx_short_consent), Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onUseLocation, modifier = Modifier.weight(1f).testTag("home_weather_use_location")) {
                        Icon(Icons.Rounded.MyLocation, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(stringResource(R.string.wx_use_location))
                    }
                    TextButton(onClick = onWeather, modifier = Modifier.weight(1f).testTag("home_weather_manual_location")) {
                        Text(stringResource(R.string.wx_enter_city))
                    }
                }
            }
        }
    }
}

private data class HomeTile(val icon: ImageVector, val title: Int, val subtitle: Int, val color: Color, val action: () -> Unit)

@Composable private fun HomeTileGrid(tiles: List<HomeTile>, animationEnabled: Boolean) {
    val density = LocalDensity.current
    val titleStyle = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Keep two columns on ordinary phones; preserve legibility at large text sizes.
        val columns = if (maxWidth < 275.dp || density.fontScale > 1.25f ||
            titleStyle.fontSize.value > 17f) 1 else 2
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            tiles.chunked(columns).forEach { pair ->
                HomeTilePair(pair, columns, animationEnabled)
            }
        }
    }
}

@Composable private fun HomeTilePair(pair: List<HomeTile>, columns: Int, animationEnabled: Boolean) {
    // Measure the exact same composed body used inside each visible card, at its final pixel
    // width and without a vertical cap. Predicting text sizes separately missed wrapped lines
    // for some platform fonts. Measure-only slots are never placed or exposed as clickable tiles.
    SubcomposeLayout(Modifier.fillMaxWidth()) { constraints ->
        val gap = 10.dp.roundToPx()
        val width = ((constraints.maxWidth - gap * (columns - 1)) / columns).coerceAtLeast(1)
        val stackedIcon = width.toDp() < 144.dp
        val natural = Constraints(minWidth = width, maxWidth = width)
        val naturalHeight = pair.indices.maxOf { index ->
            subcompose("probe-$index") {
                HomeTileBody(pair[index], stackedIcon, probe = true)
            }.single().measure(natural).height
        }
        // Both cards have identical dimensions. A small gutter above/below allows for
        // pixel rounding without shrinking text, while keeping the existing minimum height.
        val rowHeight = maxOf(72.dp.roundToPx(), naturalHeight + 4.dp.roundToPx())
        val finalConstraints = Constraints.fixed(width, rowHeight)
        val visible = pair.indices.map { index ->
            subcompose("visible-$index") {
                HomeTileCard(pair[index], stackedIcon, animationEnabled)
            }.single().measure(finalConstraints)
        }
        val totalWidth = width * columns + gap * (columns - 1)
        val offset = ((constraints.maxWidth - totalWidth) / 2).coerceAtLeast(0)
        layout(constraints.maxWidth, rowHeight) {
            visible.forEachIndexed { index, placeable ->
                placeable.placeRelative(offset + index * (width + gap), 0)
            }
        }
    }
}

@Composable private fun HomeTileCard(tile: HomeTile, stackedIcon: Boolean, animationEnabled: Boolean) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (animationEnabled && pressed) .97f else 1f,
        animationSpec = tween(if (animationEnabled) 130 else 0), label = "farm-tool-touch")
    Surface(
        onClick = tile.action, interactionSource = interaction, shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxSize()
            .testTag("farm_home_tile_" + tile.title)
            .graphicsLayer { scaleX = scale; scaleY = scale }
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            // The body is the same natural-height composition measured above.
            HomeTileBody(tile, stackedIcon)
        }
    }
}

@Composable private fun HomeTileBody(tile: HomeTile, stackedIcon: Boolean, probe: Boolean = false) {
    val titleStyle = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
    val subtitleStyle = MaterialTheme.typography.labelMedium
    val title = stringResource(tile.title)
    val subtitle = stringResource(tile.subtitle)
    val icon: @Composable () -> Unit = {
        Box(Modifier.size(30.dp).clip(RoundedCornerShape(10.dp)).background(tile.color.copy(alpha = .17f)),
            contentAlignment = Alignment.Center) {
            Icon(tile.icon, null, tint = tile.color, modifier = Modifier.size(21.dp))
        }
    }
    val labels: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // Strip semantics on the actual measurement-only text nodes, not just their parent:
            // Compose test/accessibility traversal may enumerate unplaced subcomposition slots.
            val textSemantics = if (probe) Modifier.clearAndSetSemantics { } else Modifier
            // Use the actual MultiParagraph text path for both natural measurement and
            // rendering. The optimized String path reconstructs a different paragraph
            // for GetTextLayoutResult, which can disagree about wrapped line height.
            Text(AnnotatedString(title), modifier = textSemantics, style = titleStyle, softWrap = true)
            Text(AnnotatedString(subtitle), modifier = textSemantics, style = subtitleStyle,
                softWrap = true, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (stackedIcon) {
        Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            icon()
            labels(Modifier.fillMaxWidth())
        }
    } else {
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            icon()
            labels(Modifier.weight(1f))
        }
    }
}


private data class CompactHomeMetric(val label: Int, val icon: ImageVector, val tint: Color, val value: String?)

/** Reflow at narrow widths/font scales; never cap metric labels or values to a single line. */
internal fun homeWeatherMetricColumns(widthDp: Float, fontScale: Float): Int {
    val effective = widthDp / fontScale.coerceAtLeast(1f)
    return when { effective >= 300f -> 3; effective >= 180f -> 2; else -> 1 }
}

@Composable private fun HomeWeatherMetricTable(metrics: List<CompactHomeMetric>) {
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("home_compact_weather_metrics")) {
        val columns = homeWeatherMetricColumns(maxWidth.value, LocalDensity.current.fontScale)
        Column(Modifier.fillMaxWidth()) {
            val rows = metrics.chunked(columns)
            rows.forEachIndexed { index, entries ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.Top) {
                    entries.forEachIndexed { col, metric ->
                        if (col > 0) VerticalDivider(Modifier.fillMaxHeight(), color = MaterialTheme.colorScheme.outlineVariant)
                        Column(Modifier.weight(1f).padding(horizontal = 6.dp, vertical = 5.dp)
                            .testTag("home_weather_metric_${metric.label}"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(metric.icon, null, tint = metric.tint, modifier = Modifier.size(14.dp))
                                Text(stringResource(metric.label), modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(metric.value ?: stringResource(R.string.fh_metric_unavailable), style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    repeat(columns - entries.size) { Spacer(Modifier.weight(1f)) }
                }
                if (index < rows.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}
