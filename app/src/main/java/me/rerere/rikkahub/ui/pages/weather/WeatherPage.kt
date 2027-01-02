package me.rerere.rikkahub.ui.pages.weather

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ramagro.ai.FarmInlineReplyController
import com.ramagro.ai.ui.screens.FarmInlineReplyOverlay
import com.ramagro.ai.ui.screens.FarmInlineWeatherAskDock
import com.ramagro.ai.ui.screens.ScheduledWeatherAlertControls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.motion.LocalMotionPolicy
import me.rerere.rikkahub.utils.currentAppLocale
import me.rerere.rikkahub.weather.*
import org.koin.androidx.compose.koinViewModel
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun WeatherPage(onClose: () -> Unit) {
    val vm: WeatherVM = koinViewModel()
    val replyController: FarmInlineReplyController = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val results by vm.searchState.collectAsStateWithLifecycle()
    val locale = currentAppLocale()
    val farmReplyLanguage = if (locale.language == "hi") "hi" else "en"
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val areaLabel = stringResource(R.string.wx_current_area)
    val use24 = android.text.format.DateFormat.is24HourFormat(context)
    var detail by rememberSaveable { mutableStateOf<WeatherDetail?>(null) }
    var dayParent by rememberSaveable { mutableStateOf<WeatherDetail?>(null) }
    var dayIndex by rememberSaveable { mutableIntStateOf(0) }
    var hours by rememberSaveable { mutableIntStateOf(12) }
    var city by rememberSaveable { mutableStateOf(false) }
    var publicTownOnly by rememberSaveable { mutableStateOf(false) }
    // An unset place shows the real Choose location action. Never reopen a modal
    // automatically after a denial, timeout, cancellation, or entering Weather again.
    var forget by rememberSaveable { mutableStateOf(false) }
    var rename by rememberSaveable { mutableStateOf(false) }
    var villageLabel by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var moon by rememberSaveable { mutableStateOf(false) }
    var autoLocating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var backgroundReview by remember { mutableStateOf<WeatherSelection?>(null) }
    var backgroundSelection by remember(context) { mutableStateOf(WeatherAndroid.repository(context).selection()) }
    var backgroundState by remember(context) { mutableStateOf(runCatching {
        WeatherBackgroundSync.state(context)
    }.getOrDefault(WeatherBackgroundState.SchedulerUnavailable)) }
    var backgroundGrant by remember(context) { mutableStateOf<WeatherBackgroundGrant?>(
        runCatching { WeatherBackgroundSync.currentGrant(context) }.getOrNull()) }
    var backgroundBusy by remember { mutableStateOf(false) }

    fun reloadBackgroundStatus() {
        backgroundSelection = WeatherAndroid.repository(context).selection()
        backgroundState = runCatching { WeatherBackgroundSync.state(context) }
            .getOrDefault(WeatherBackgroundState.SchedulerUnavailable)
        backgroundGrant = runCatching { WeatherBackgroundSync.currentGrant(context) }.getOrNull()
    }
    val openBackgroundSettings: () -> Unit = {
        reloadBackgroundStatus()
        // Capture the exact reviewed selection revision, not just its label.
        backgroundReview = backgroundSelection
    }
    val openLocationPicker: () -> Unit = { publicTownOnly = false; vm.resetSearch(); city = true }
    fun setBackgroundEnabled(enabled: Boolean, expected: WeatherSelection) {
        if (backgroundBusy) return
        backgroundBusy = true
        scope.launch {
            try {
                backgroundState = WeatherBackgroundSync.setEnabled(context, enabled, expected)
                reloadBackgroundStatus()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                backgroundState = WeatherBackgroundState.SchedulerUnavailable
                backgroundGrant = null
            } finally { backgroundBusy = false }
        }
    }
    LaunchedEffect(lifecycle, context, state.place, backgroundReview != null) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // Registration status, not network/notification delivery. No transport calls.
            do {
                reloadBackgroundStatus()
                if (backgroundReview == null && backgroundState != WeatherBackgroundState.Pending) break
                delay(1_500L)
            } while (true)
        }
    }
    LaunchedEffect(lifecycle, context) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // Surface a fresh worker cache without starting another network refresh.
            WeatherAndroid.observeForecastChanges(context).collect { vm.observeSavedForecast() }
        }
    }
    // ViewModel generation is cancelled whenever this screen leaves the foreground.
    // Picker state must not accidentally start a duplicate forecast refresh.
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                vm.restoreSavedPlace()
                while (true) { vm.markForecastAge(); delay(60_000L) }
            }
            finally { vm.stopVisibleWork() }
        }
    }
    LaunchedEffect(lifecycle, context, city, forget, rename, backgroundReview != null) {
        if (!city && !forget && !rename && backgroundReview == null) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val source = AndroidWeatherLocation(context.applicationContext)
            // No automatic permission request: only a disclosed, already-granted initial
            // area selection can be claimed here, and only while this page is visible.
            val claimed = withContext(Dispatchers.IO) {
                WeatherAndroid.claimInitialLocation(context, source.hasPermission())
            }
            if (claimed != null) {
                autoLocating = true
                try {
                    val result = locateForWeather(source, areaLabel)
                    if (result is DeviceLocationResult.Area && source.hasPermission() &&
                        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                        val saved = withContext(Dispatchers.IO) { WeatherAndroid.chooseInitialLocation(context, result.place, claimed) }
                        if (saved) vm.restoreSavedPlace()
                    }
                } finally {
                    WeatherAndroid.releaseInitialLocation(context, claimed)
                    autoLocating = false
                }
            }
        }
    }
    val visibleForecastState = if (autoLocating && state.place == null) state.copy(loading = true) else state
    val holder = rememberSaveableStateHolder()
    val go: (WeatherDetail, Int) -> Unit = { next, index ->
        if (next == WeatherDetail.Day) { dayParent = detail; dayIndex = index }
        detail = next
    }
    val back: () -> Unit = {
        if (moon) moon = false else when(detail) {
            WeatherDetail.Day -> { detail = dayParent; dayParent = null }
            null -> onClose()
            else -> { detail = null }
        }
    }
    BackHandler(enabled = (moon || detail != null) && !city && !forget && backgroundReview == null, onBack = back)
    Scaffold(containerColor = paper, contentColor = ink, bottomBar = {
        if (replyController.available) {
            // The Dock owns its editable review sheet; keep it composed while that sheet's
            // keyboard is visible so the farmer's typed question is never discarded.
            val topic = stringResource(if (moon) R.string.wx_moon_title else detail?.label() ?: R.string.wx_title)
            val forecast = state.snapshot?.takeIf { it.place == state.place }?.let { saved ->
                val reading = saved.report.now
                buildString {
                    append(topic).append(" · ").append(reading.time).append(" · ").append(reading.temperatureC).append("°C")
                    reading.humidityPercent?.let { append(" · RH ").append(it).append("%") }
                    reading.windKmh?.let { append(" · ").append(it).append(" km/h") }
                    reading.precipitationMm?.let { append(" · ").append(it).append(" mm") }
                }
            }
            FarmInlineWeatherAskDock(replyController, farmReplyLanguage, forecastText = forecast,
                modifier = Modifier.navigationBarsPadding())
        }
    }, topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = paper),
            navigationIcon = { IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.wx_back), tint = ink) } },
            title = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (detail == null && !moon) WeatherGlyph(
                    state.snapshot?.report?.now?.condition ?: WeatherKind.Unknown,
                    state.snapshot?.report?.now?.isDay, Modifier.size(26.dp))
                Text(stringResource(if (moon) R.string.wx_moon_title else detail?.label() ?: R.string.wx_title), color=ink,
                    style=MaterialTheme.typography.titleMedium, fontWeight=FontWeight.Bold)
            } },
            actions = {
                Box {
                    IconButton(onClick={ menu=true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.wx_menu), tint=ink) }
                    DropdownMenu(expanded=menu, onDismissRequest={menu=false}) {
                        DropdownMenuItem(text={Text(stringResource(R.string.wx_change))},onClick={menu=false;openLocationPicker()})
                        DropdownMenuItem(text={Text(stringResource(R.string.wx_bg_title))},onClick={menu=false;openBackgroundSettings()})
                        DropdownMenuItem(text={Text(stringResource(R.string.wx_refresh))},enabled=state.place!=null && !state.isForecastPending,
                            onClick={menu=false;vm.refresh()})
                        DropdownMenuItem(text={Text(stringResource(R.string.wx_moon_title))},onClick={menu=false;moon=true})
                        DropdownMenuItem(text={Text(stringResource(R.string.wx_source))},onClick={menu=false;moon=false;go(WeatherDetail.Sources,0)})
                        DropdownMenuItem(text={Text(stringResource(R.string.wx_farm_weather_details))},onClick={
                            menu=false;moon=false;go(WeatherDetail.Irrigation,0)
                        })
                        state.place?.takeIf { it.isApproximateWeatherArea() }?.let { place ->
                            DropdownMenuItem(text={Text(stringResource(R.string.wx_rename_area))},onClick={
                                menu=false; villageLabel=if(place.isGenericWeatherArea()) "" else place.name; rename=true
                            })
                        }
                        if (state.place!=null) DropdownMenuItem(text={Text(stringResource(R.string.wx_forget))},onClick={menu=false;forget=true})
                    }
                }
            })
    }) { padding ->
        // The reply panel and drag bubble are bounded by the measured Weather viewport,
        // not the full window. They cannot overlap the top app bar, dock or system bars.
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            val duration = if (LocalMotionPolicy.current.reduceMotion) 0 else 170
            if (moon) MoonWeatherDetail(state, locale, use24,
                selectedDate = if (detail == WeatherDetail.Day) state.snapshot?.report?.days?.getOrNull(dayIndex)?.date else null,
                onChoose = openLocationPicker, modifier = Modifier.fillMaxSize())
            else Crossfade(targetState=detail, modifier=Modifier.fillMaxSize(),
                animationSpec=tween(duration), label="weather_detail") { shown ->
                if (shown == null) holder.SaveableStateProvider("dashboard") {
                    ForecastDashboard(visibleForecastState,hours,{hours=it},locale,use24,openLocationPicker,vm::refresh,go,
                        loadAirQuality = vm::loadAirQuality,
                        backgroundSettings = { WeatherBackgroundSettingsLink(backgroundState, openBackgroundSettings) })
                } else holder.SaveableStateProvider(shown.name + if (shown==WeatherDetail.Day) dayIndex else "") {
                    if (shown == WeatherDetail.Sun) Column(Modifier.fillMaxSize()) {
                        TextButton(onClick = { moon = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.wx_moon_title)) }
                        Box(Modifier.weight(1f)) { WeatherDetails(shown,dayIndex,state,hours,{hours=it},locale,use24,openLocationPicker,go) }
                    } else WeatherDetails(shown,dayIndex,state,hours,{hours=it},locale,use24,openLocationPicker,go)
                }
            }
            FarmInlineReplyOverlay(replyController, farmReplyLanguage)
        }
    }
    if (city) WeatherPlacePicker(
        results = results, language = locale.language, search = vm::search, reset = vm::resetSearch,
        onDismiss = { city = false; publicTownOnly = false; vm.resetSearch() },
        onChoose = { place -> WeatherAndroid.cancelInitialLocation(context); vm.choose(place); city = false; publicTownOnly = false },
        allowDeviceLocation = !publicTownOnly,
    )
    backgroundReview?.let { reviewed ->
        val grant = backgroundGrant?.takeIf {
            it.selectionRevision == reviewed.revision && it.publicPlaceId == reviewed.place?.id
        }
        WeatherBackgroundSettingsDialog(
            state = backgroundState,
            reviewedPlaceLabel = reviewed.place?.let { displayWeatherPlace(it, locale.language) },
            hasPublicTown = reviewed.hasPublicBackgroundTown(),
            reviewCurrent = reviewed == backgroundSelection,
            busy = backgroundBusy,
            onEnable = { setBackgroundEnabled(true, reviewed) },
            onDisable = { setBackgroundEnabled(false, reviewed) },
            onChoosePublicTown = {
                backgroundReview = null
                publicTownOnly = true
                vm.resetSearch(); city = true
            },
            onClose = { backgroundReview = null },
            alertControls = {
                ScheduledWeatherAlertControls(
                    publicTownId = grant?.publicPlaceId?.toString(),
                    generation = grant?.generation,
                    language = farmReplyLanguage,
                    syncEnabled = grant != null && backgroundState == WeatherBackgroundState.Enabled,
                )
            },
        )
    }
    if (rename) AlertDialog(onDismissRequest={rename=false}, title={Text(stringResource(R.string.wx_rename_area))},
        text={ Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.wx_rename_hint))
            OutlinedTextField(villageLabel,{villageLabel=it.take(80)},singleLine=true,label={Text(stringResource(R.string.wx_village_label))})
        }},
        confirmButton={TextButton(enabled=villageLabel.isNotBlank() && villageLabel.none { it.isISOControl() },onClick={
            state.place?.let { renamedWeatherArea(it,villageLabel) }?.let(vm::choose); rename=false
        }){Text(stringResource(R.string.wx_save_area))}},
        dismissButton={TextButton(onClick={rename=false}){Text(stringResource(R.string.wx_cancel))}})
    if (forget) AlertDialog(onDismissRequest={forget=false},title={Text(stringResource(R.string.wx_forget))},
        text={Text(stringResource(R.string.wx_forget_body))},
        confirmButton={TextButton(onClick={vm.forget();forget=false;detail=null;moon=false}){Text(stringResource(R.string.wx_remove))}},
        dismissButton={TextButton(onClick={forget=false}){Text(stringResource(R.string.wx_cancel))}})
}

@Composable internal fun WeatherStatus(state: ForecastUi, onChoose: ()->Unit, onRetry:(()->Unit)?=null) {
    val snap=state.snapshot
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        if (state.isForecastPending) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Hint(stringResource(R.string.wx_refreshing))
        }
        if (snap!=null) {
            val z=snap.report.zone
            val fmt=DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(currentAppLocale()).withZone(z)
            Hint(stringResource(when(snap.origin){
                WeatherOrigin.Network -> R.string.wx_updated; WeatherOrigin.RecentCache -> R.string.wx_cached
                WeatherOrigin.OfflineCache -> R.string.wx_offline
            },fmt.format(Instant.ofEpochMilli(snap.fetchedAtMs)),z.id))
            snap.refreshIssue?.let { Hint(stringResource(it.label())) }
        } else if (state.place==null) {
            Hint(stringResource(R.string.wx_choose_hint))
        } else if (!state.isForecastPending && state.issue!=null) {
            Hint(stringResource(state.issue.label()))
            if (onRetry!=null) OutlinedButton(onClick=onRetry){Text(stringResource(R.string.wx_retry))}
        }
    }
}
