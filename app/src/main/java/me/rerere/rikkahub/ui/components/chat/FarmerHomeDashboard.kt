package me.rerere.rikkahub.ui.components.chat

import android.animation.ValueAnimator
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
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
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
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
import android.os.SystemClock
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
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var weather by remember { mutableStateOf<WeatherSnapshot?>(null) }
    var hasPlace by remember(context) { mutableStateOf(WeatherAndroid.repository(context).selectedPlace() != null) }
    var showLocationConsent by rememberSaveable { mutableStateOf(false) }
    var resumed by remember { mutableStateOf(false) }
    var initialLocating by remember { mutableStateOf(false) }
    var initialLocationIssue by remember { mutableStateOf<DeviceLocationIssue?>(null) }
    val areaLabel = stringResource(R.string.wx_current_area)
    // The place picker disclosed foreground forecasts for the chosen area. No new GPS reads,
    // location tracking or background transport. Retry failed refreshes at most once per 5 minutes.
    var previousPlace by remember { mutableStateOf<WeatherPlace?>(null) }
    var lastAttemptAt by remember { mutableLongStateOf(-1L) }
    var refreshing by remember { mutableStateOf(false) }
    var refreshMessage by remember { mutableStateOf<Int?>(null) }
    val refreshRequests = remember { Channel<Unit>(Channel.CONFLATED) }
    LaunchedEffect(lifecycle, context, showLocationConsent) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            resumed = true
            try {
                val source = AndroidWeatherLocation(context.applicationContext)
                var manual = false
                while (true) {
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
                    val place = withContext(Dispatchers.IO) { repository.selectedPlace() }
                    if (place != previousPlace) { previousPlace = place; lastAttemptAt = -1L; weather = null; refreshMessage = null }
                    hasPlace = place != null
                    if (hasPlace) initialLocationIssue = null
                    val cached = withContext(Dispatchers.IO) { repository.cachedHomeSnapshot() }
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
                                val result = withContext(Dispatchers.IO) { repository.refreshSelectedHome(forceRefresh = manual) }
                                val stillSelected = withContext(Dispatchers.IO) { repository.selectedPlace() == place }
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
    val animationEnabled = LocalChatAnimationsEnabled.current && resumed && ValueAnimator.areAnimatorsEnabled() &&
        !me.rerere.rikkahub.ui.motion.LocalMotionPolicy.current.reduceMotion

    Column(
        modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
            // Inside the scroll content: final tile still scrolls above the dock.
            .padding(bottom = homeScrollBottomInset),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.app_name), Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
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
        HomeWeatherCard(
            assistant, headerStyle, weather, hasPlace, now, animationEnabled, onWeather,
            onUseLocation = { showLocationConsent = true }
        )
        val scanColor = if (MaterialTheme.colorScheme.surface.luminance() < .5f) Color(0xFF99E77F) else Color(0xFF357638)
        val scanInteraction = remember { MutableInteractionSource() }
        val scanPressed by scanInteraction.collectIsPressedAsState()
        val scanScale by animateFloatAsState(if (animationEnabled && scanPressed) .975f else 1f,
            animationSpec = tween(if (animationEnabled) 130 else 0), label = "scan-touch")
        Surface(onClick = { onFarmEntry(FarmEntry.CropObservation) },
            interactionSource = scanInteraction,
            modifier = Modifier.fillMaxWidth().graphicsLayer { scaleX = scanScale; scaleY = scanScale },
            shape = RoundedCornerShape(18.dp), color = scanColor.copy(alpha = .08f),
            border = BorderStroke(1.dp, scanColor.copy(alpha = .7f))) {
            Row(Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.CenterFocusStrong, null, tint = scanColor, modifier = Modifier.size(42.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.fh_crop), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.fh_crop_sub), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Rounded.ChevronRight, null, tint = scanColor)
            }
        }
        Text(stringResource(R.string.fh_farm_heading), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        HomeTileGrid(listOf(
            HomeTile(Icons.Rounded.Map, R.string.fh_map, R.string.fh_map_sub, Color(0xFF8FBCFB)) { onFarmEntry(FarmEntry.MyFarms) },
            HomeTile(Icons.Rounded.DateRange, R.string.fh_calendar, R.string.fh_calendar_sub, Color(0xFF91D7A0)) { onFarmEntry(FarmEntry.CropCalendar) },
            HomeTile(Icons.Rounded.WaterDrop, R.string.fh_irrigation, R.string.fh_irrigation_sub, Color(0xFF80C6E7)) { onFarmEntry(FarmEntry.RainIrrigation) },
            HomeTile(Icons.Rounded.Calculate, R.string.fh_fertilizer, R.string.fh_fertilizer_sub, Color(0xFFECD777)) { onFarmEntry(FarmEntry.Fertilizer) },
            HomeTile(Icons.Rounded.Grass, R.string.fh_seed, R.string.fh_seed_sub, Color(0xFFD9B770)) { onFarmEntry(FarmEntry.SeedWater) },
            HomeTile(Icons.Rounded.AccountBalance, R.string.fh_schemes, R.string.fh_schemes_sub, Color(0xFF8FBCFB)) { onFarmEntry(FarmEntry.GovtSchemes) },
            HomeTile(Icons.Rounded.Eco, R.string.fh_advice, R.string.fh_advice_sub, Color(0xFF92D78D), onCropAdvice),
            HomeTile(Icons.Rounded.Folder, R.string.fh_records, R.string.fh_records_sub, Color(0xFFD1AEFF)) { onFarmEntry(FarmEntry.SavedRecords) },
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

/** The clean, existing FarmTools mascot; motion is local and independent of the weather refresh. */
@Composable private fun GreetingMascot(enabled: Boolean, modifier: Modifier = Modifier) {
    var replay by remember { mutableIntStateOf(0) }
    val scale = remember { Animatable(1f) }
    LaunchedEffect(enabled, replay) {
        scale.snapTo(1f)
        if (enabled) {
            scale.animateTo(0.94f, tween(180))
            scale.animateTo(1f, tween(260))
        }
    }
    val label = stringResource(R.string.fh_mascot)
    Box(modifier) {
        Image(painterResource(com.ramagro.ai.R.drawable.farmer_mascot), null,
            Modifier.matchParentSize().graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }, alignment = Alignment.BottomEnd,
            contentScale = androidx.compose.ui.layout.ContentScale.Fit)
        if (enabled) Box(Modifier.matchParentSize().testTag("home_farmer_replay")
            .semantics { contentDescription = label }
            .clickable(role = Role.Button, onClickLabel = label) { replay++ })
    }
}

/** One framed hero: greeting/mascot and the weather panel share one surface, not nested cards. */
@Composable private fun HomeWeatherCard(
    assistant: Assistant, headerStyle: NewChatHeaderStyle, snapshot: WeatherSnapshot?, hasPlace: Boolean,
    now: Long, animationEnabled: Boolean, onWeather: () -> Unit, onUseLocation: () -> Unit
) {
    val context = LocalContext.current
    val locale = ConfigurationCompat.getLocales(LocalConfiguration.current)[0] ?: Locale.getDefault()
    val use24 = DateFormat.is24HourFormat(context)
    val daylight = homeDaylight(snapshot?.report, now)
    Surface(modifier = Modifier.fillMaxWidth().testTag("home_weather_hero"),
        shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.fillMaxWidth()) {
            if (headerStyle != NewChatHeaderStyle.NONE) {
                Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(
                    listOf(MaterialTheme.colorScheme.surfaceContainer, Color(0xFF6DAB57).copy(alpha = .12f))
                )).padding(start = 16.dp, top = 8.dp, end = 8.dp),
                    verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f).padding(bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        key(now / 60_000L) {
                            Greeting(style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                assistant = assistant)
                        }
                        Text(SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEE MMM d"), locale).format(Date(now)) +
                            " • " + DateFormat.getTimeFormat(context).format(Date(now)),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                    GreetingMascot(animationEnabled, Modifier.width(130.dp).aspectRatio(344f / 280f))
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            // Weather has a distinct accessible tap target; tapping the mascot only replays its greeting.
            Column(Modifier.fillMaxWidth().testTag("home_weather_open")
                .clickable(role = Role.Button, onClick = onWeather).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (snapshot != null) {
                        val condition = snapshot.report.now.condition
                        val offset = if (animationEnabled && condition != WeatherKind.Unknown) {
                            val transition = rememberInfiniteTransition(label = "weather-glyph")
                            val value by transition.animateFloat(-1.5f, 1.5f,
                                infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "weather-drift")
                            value
                        } else 0f
                        // The forecast observation's cached is_day may describe an earlier hour.
                        // Use today's verified local sunrise/sunset and avoid a fake sun if unavailable.
                        val glyphKind = if (daylight.isDay == null && condition in setOf(WeatherKind.Clear, WeatherKind.MainlyClear, WeatherKind.PartlyCloudy)) WeatherKind.Unknown else condition
                        WeatherGlyph(glyphKind, daylight.isDay, Modifier.size(48.dp).graphicsLayer {
                            translationY = offset.dp.toPx()
                        })
                        Column(Modifier.weight(1f)) {
                            Text("${snapshot.report.now.temperatureC.roundToInt()}°C · ${stringResource(condition.label())}",
                                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(displayWeatherPlace(snapshot.place, locale.language), maxLines = 2, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(stringResource(if (snapshot.origin != WeatherOrigin.Network) R.string.wx_saved_weather_time else R.string.fh_weather_updated, DateFormat.getTimeFormat(context).format(Date(snapshot.fetchedAtMs))),
                                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                        }
                    } else {
                        Icon(Icons.Rounded.CloudQueue, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(42.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.fh_weather), style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold)
                            Text(stringResource(if (hasPlace) R.string.fh_weather_refresh else R.string.fh_weather_set_location),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // Two equally wide columns, allowing localized labels to wrap on compact phones.
                val metrics = snapshot?.report?.now
                val rainChance = homeRainChance(snapshot?.report, now)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HomeWeatherMetric(stringResource(R.string.fh_humidity), metrics?.humidityPercent?.let { "$it%" }, Modifier.weight(1f))
                    HomeWeatherMetric(stringResource(R.string.fh_wind), metrics?.windKmh?.let { "${number(it, locale)} km/h" }, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HomeWeatherMetric(stringResource(R.string.fh_rain_chance_today), rainChance?.let { "$it%" }, Modifier.weight(1f))
                    HomeWeatherMetric(stringResource(R.string.fh_surface_soil), metrics?.surfaceSoilMoisture?.let { "${number(it * 100.0, locale)}%" }, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HomeWeatherMetric(stringResource(R.string.fh_recent_precipitation), metrics?.precipitationMm?.let { "${number(it, locale)} mm" }, Modifier.weight(1f))
                    val phase = daylight.isDay?.let { stringResource(if (it) R.string.fh_day_phase_day else R.string.fh_day_phase_night) }
                    HomeWeatherMetric(stringResource(R.string.fh_day_phase), phase, Modifier.weight(1f))
                }
                Text(stringResource(R.string.fh_weather_estimate_note), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column {
                        Text(stringResource(R.string.wx_rise), style = MaterialTheme.typography.labelSmall)
                        Text(timeLabel(daylight.sunrise, locale, use24), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    DaylightArc(daylight.position, Modifier.weight(1f).height(32.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(stringResource(R.string.wx_set), style = MaterialTheme.typography.labelSmall)
                        Text(timeLabel(daylight.sunset, locale, use24), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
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


@Composable private fun HomeWeatherMetric(label: String, value: String?, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value ?: stringResource(R.string.fh_metric_unavailable), style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
        }
    }
}
