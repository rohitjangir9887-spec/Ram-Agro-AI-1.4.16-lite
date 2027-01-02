package com.ramagro.ai

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flowOf
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.ramagro.ai.ui.MainViewModel
import com.ramagro.ai.ui.components.BottomNavigationBar
import com.ramagro.ai.ui.components.OfflineBanner
import com.ramagro.ai.ui.screens.*
import com.ramagro.ai.ui.theme.AgroTheme
import com.ramagro.ai.ui.theme.RamAgroTheme
import com.ramagro.ai.util.GeoMath
import com.ramagro.ai.util.IntentHelper

class FarmToolsActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()
    private val inlineReply: FarmInlineReplyController by viewModels()
    private var reportReviewFile: java.io.File? = null

    private fun incomingReportReview(): java.io.File? = runCatching {
        val raw = intent.getStringExtra(FarmEntry.EXTRA_REPORT_REVIEW_URI) ?: return@runCatching null
        val uri = android.net.Uri.parse(raw)
        require(uri.scheme == "file" && uri.authority.isNullOrEmpty())
        val file = java.io.File(requireNotNull(uri.path)).canonicalFile
        file.takeIf { it.parentFile == java.io.File(cacheDir, "farm-scan-staging").canonicalFile &&
            it.name.matches(Regex("scan-report-review-[A-Za-z0-9_-]+\\.jpg")) &&
            it.isFile && it.length() in 1..FarmVisionContract.MAX_PHOTO_BYTES }
    }.getOrNull()

    override fun onDestroy() {
        // Only this explicit temporary review copy, never the source chat attachment.
        if (isFinishing && !isChangingConfigurations) reportReviewFile?.delete()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val embedded = FarmHostSetup.embeddedLaunch(
            intent.getBooleanExtra(FarmHostSetup.EMBEDDED_EXTRA, false),
            FarmHostSetup.hasInstalledHost(this),
        )
        viewModel.hostManagesLanguage = embedded
        if (embedded && FarmEntry.parse(intent.getStringExtra(FarmEntry.EXTRA)) == FarmEntry.CropObservation &&
            intent.hasExtra(FarmEntry.EXTRA_REPORT_REVIEW_URI)) {
            reportReviewFile = incomingReportReview()
            viewModel.scanInitialOfflineReview = true
            viewModel.scanInitialImage = reportReviewFile?.let { android.net.Uri.fromFile(it).toString() }.orEmpty()
            if (reportReviewFile == null) {
                android.widget.Toast.makeText(this, "Saved photo unavailable / सहेजी फ़ोटो उपलब्ध नहीं", android.widget.Toast.LENGTH_LONG).show()
                finish()
                return
            }
        }
        fun returnToHost() {
            if (FarmDestinations.needsHostRecovery(embedded, isTaskRoot)) {
                // A restored/retake Farm activity may have no host beneath it.
                // Start only our private main activity; do not clear or replay any chat.
                val host = android.content.Intent().setClassName(packageName, "me.rerere.rikkahub.RouteActivity")
                runCatching { startActivity(host) }.onSuccess { finish() }.onFailure {
                    android.widget.Toast.makeText(this, "Ram Agro AI Home could not open / होम नहीं खुला", android.widget.Toast.LENGTH_LONG).show()
                }
            } else finish()
        }
        setContent {
            val prefs by viewModel.prefs.collectAsStateWithLifecycle()
            RamAgroTheme(themeMode = prefs.themeMode) {
                RamAgroAppRoot(vm = viewModel, onExit = ::finish, onReturnHost = ::returnToHost,
                    initialRoute = FarmChatDestination.fromRoute(intent.getStringExtra(FarmChatDestination.EXTRA_ROUTE))?.route ?: FarmEntry.parse(intent.getStringExtra(FarmEntry.EXTRA)).route,
                    embeddedLaunch = embedded, inlineReply = inlineReply)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RamAgroAppRoot(vm: MainViewModel, onExit: () -> Unit, onReturnHost: () -> Unit, initialRoute: String, embeddedLaunch: Boolean, inlineReply: FarmInlineReplyController) {
    val context = LocalContext.current
    val c = AgroTheme.colors
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val initialHostLanguage = remember(context, embeddedLaunch) {
        if (embeddedLaunch) FarmHostSetup.language(context) else null
    }
    val hostLanguage by remember(context, embeddedLaunch) {
        if (embeddedLaunch) FarmHostSetup.observeLanguage(context) else flowOf<String?>(null)
    }.collectAsStateWithLifecycle(initialValue = initialHostLanguage)
    LaunchedEffect(embeddedLaunch, prefs.onboarded, prefs.lang, hostLanguage) {
        if (embeddedLaunch && (!prefs.onboarded || hostLanguage != null && hostLanguage != prefs.lang)) {
            vm.completeEmbeddedSetup(hostLanguage)
        }
    }
    val onboarded = !FarmHostSetup.shouldShowFarmOnboarding(embeddedLaunch, prefs.onboarded)
    val lang = FarmHostSetup.initialFarmLanguage(embeddedLaunch, prefs.onboarded, hostLanguage, prefs.lang)
    val en = lang == "en"

    val farms by vm.farms.collectAsStateWithLifecycle()
    val diary by vm.diary.collectAsStateWithLifecycle()
    val reports by vm.reports.collectAsStateWithLifecycle()
    val plots by vm.plots.collectAsStateWithLifecycle()
    val tokens by vm.tokens.collectAsStateWithLifecycle()
    val calcs by vm.calculations.collectAsStateWithLifecycle()
    val grainLogs by vm.grainLogs.collectAsStateWithLifecycle()
    // The same immutable public-area snapshot feeds every location-relevant native page.
    // Until embedded host preference hydration completes, stale inherited data is hidden.
    var hostWeatherHydrated by remember { mutableStateOf(!embeddedLaunch) }
    val persistedArea by vm.publicArea.collectAsStateWithLifecycle()
    val sharedAreaReady = !embeddedLaunch || hostWeatherHydrated
    val selectedArea = persistedArea.visible(sharedAreaReady, lang)
    val locationName = selectedArea.label
    val selectedCalendarTown = selectedArea.townIndex
    val publicCalendarTown = locationName.takeIf(String::isNotBlank)
    val rawWeather by vm.weather.collectAsStateWithLifecycle()
    // Separate cache and location emissions can never present a different town's forecast.
    val weather = selectedArea.visibleForecast(rawWeather)
    val legacyPestReports by vm.userPestReports.collectAsStateWithLifecycle()
    val unreadCount by vm.unreadCount.collectAsStateWithLifecycle()
    val speakingId by vm.speakingId.collectAsStateWithLifecycle()
    val reportCandidate by vm.activeReport.collectAsStateWithLifecycle()
    val selectedReportId by vm.selectedReportId.collectAsStateWithLifecycle()
    // Room and SavedStateHandle emit independently. Never briefly expose the previous scan.
    val activeReport = reportCandidate?.takeIf { it.id == selectedReportId }
    val isOnline by vm.isOnline.collectAsStateWithLifecycle()
    val toast by vm.toast.collectAsStateWithLifecycle()
    val hostAskAvailable = remember(context) { hasFarmAskHost(context) }
    var showFarmAsk by remember { mutableStateOf(false) }
    var showCalendarTownPicker by remember { mutableStateOf(false) }
    var farmAskQuestion by remember { mutableStateOf("") }
    var farmAskCalendarSummary by remember { mutableStateOf<String?>(null) }
    var farmAskGrainSummary by remember { mutableStateOf<String?>(null) }
    var farmAskNaturalSummary by remember { mutableStateOf<String?>(null) }
    var farmAskFertilizerSummary by remember { mutableStateOf<String?>(null) }
    var addFarmRequested by remember { mutableStateOf(false) }
    var mapFocusRequested by rememberSaveable { mutableStateOf(initialRoute == "map") }
    var farmStartOnDiary by rememberSaveable { mutableStateOf(initialRoute == "diary") }

    val backStack = rememberSaveable(saver = listSaver<SnapshotStateList<String>, String>(
        save = { it.toList().takeLast(64) },
        restore = { mutableStateListOf<String>().apply { addAll(FarmDestinations.restore(it)) } }
    )) { mutableStateListOf<String>().apply { addAll(FarmDestinations.restore(listOf(initialRoute))) } }
    val currentRoute = backStack.lastOrNull() ?: "home"
    val askWithQuestion: ((String) -> Unit)? = if (hostAskAvailable) ({ question ->
        // A hidden reply is an existing conversation, not an invitation to dispatch again.
        if (currentRoute == "home" || !inlineReply.reveal()) {
            farmAskQuestion = question.ifBlank { FarmPageAsk.question(currentRoute, en).orEmpty() }
            farmAskCalendarSummary = null
            farmAskGrainSummary = null
            farmAskNaturalSummary = null
            farmAskFertilizerSummary = null
            showFarmAsk = true
        }
    }) else null
    val askCallback: (() -> Unit)? = askWithQuestion?.let { ask -> { ask("") } }
    var homePhotoRequest by rememberSaveable { mutableStateOf(FarmHomePhotoRequest.IDLE) }
    var directHostEntry by rememberSaveable { mutableStateOf(FarmDestinations.directHostEntry(embeddedLaunch, initialRoute)) }

    fun navigateFarmRoute(route: String) {
        val target = FarmDestinations.canonical(route)
        if (target !in FarmDestinations.pages) return
        homePhotoRequest = homePhotoRequest.afterRouteChange(target)
        if (route == "map") mapFocusRequested = true
        if (target == "farms" && currentRoute != "farms") farmStartOnDiary = route == "diary"
        if (target == "home") {
            // A deliberate tap of the native Farm Home starts its own navigation path.
            directHostEntry = false
            backStack.clear()
            backStack.add("home")
        } else if (currentRoute != target) {
            backStack.add(target)
        }
    }

    fun setScannerEntry(route: String, requested: FarmScannerEntry = FarmScannerEntry()) {
        farmScannerEntryForNavigation(backStack.lastOrNull(), route, requested)?.let {
            vm.scanMode = it.mode
            vm.scanInitialImage = it.image
            vm.scanInitialOfflineReview = false
        }
    }

    fun navigate(route: String, scannerEntry: FarmScannerEntry = FarmScannerEntry()) {
        setScannerEntry(route, scannerEntry)
        navigateFarmRoute(route)
    }

    fun navigateBottomTab(route: String) {
        if (route == "home") {
            if (embeddedLaunch) onReturnHost() else navigateFarmRoute("home")
            return
        }
        if (route == currentRoute) return
        val stack = FarmDestinations.embeddedTabStack(route) ?: return
        homePhotoRequest = homePhotoRequest.afterRouteChange(route)
        setScannerEntry(route)
        // Bottom tabs are peers, not a nested history. Standalone Back pops to native Home.
        directHostEntry = embeddedLaunch
        backStack.clear()
        backStack.addAll(stack)
    }

    fun goBack() {
        when (FarmDestinations.backAction(backStack, directHostEntry)) {
            FarmBackAction.ExitHost -> onReturnHost()
            FarmBackAction.Pop -> backStack.removeAt(backStack.lastIndex)
            FarmBackAction.Home -> if (embeddedLaunch) onReturnHost() else { backStack.clear(); backStack.add("home") }
        }
    }

    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Keep the legacy screen hidden while an embedded/restored Weather route is being
    // forwarded. A failed or missing host falls back once for this visit; never loop.
    var weatherHostForwarding by remember(currentRoute, embeddedLaunch) {
        mutableStateOf(FarmDestinations.usesCanonicalWeatherHost(embeddedLaunch, currentRoute))
    }
    LaunchedEffect(lifecycle, currentRoute, weatherHostForwarding) {
        if (weatherHostForwarding) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (backStack.lastOrNull() != "weather") return@repeatOnLifecycle
            // Use only an explicit private host handoff, including direct and restored
            // entries. Never forward GPS, forecast selection, or permission state.
            val entry = android.content.Intent().setClassName(context.packageName,
                "me.rerere.rikkahub.ui.activity.FarmWeatherHostActivity")
                .addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val opened = runCatching {
                if (entry.resolveActivity(context.packageManager) == null) false
                else { context.startActivity(entry); true }
            }.getOrDefault(false)
            if (opened) {
                // The one shared host is now above this activity. Remove the native
                // Weather route immediately so system Back returns to the original caller.
                if (FarmDestinations.exitAfterWeatherForward(backStack, directHostEntry)) onExit()
                else {
                    val callerStack = FarmDestinations.stackAfterWeatherForward(backStack)
                    backStack.clear()
                    backStack.addAll(callerStack)
                }
            } else {
                weatherHostForwarding = false
            }
        }
    }
    // A forecast can expire while a farmer keeps this screen open. Re-label it
    // without requesting network/location or running an observer in the background.
    LaunchedEffect(lifecycle, weather.status, weather.cacheExpiresAtMillis, weather.isStale) {
        if (weather.status == com.ramagro.ai.data.model.WeatherLoadStatus.READY &&
            weather.cacheExpiresAtMillis > 0L && !weather.isStale) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                kotlinx.coroutines.delay((weather.cacheExpiresAtMillis - System.currentTimeMillis()).coerceAtLeast(0L))
                vm.markForecastAge()
            }
        }
    }
    // Do not start the compatibility page's own forecast or GPS work during handoff.
    val locationPage = when {
        !onboarded -> "onboarding"
        weatherHostForwarding -> "weather_host_forwarding"
        else -> currentRoute
    }
    val latestLocationPage by rememberUpdatedState(locationPage)
    // Shared host selection is a local source; do not acquire another location or reopen a dialog.
    var hostWeatherSelection by remember { mutableStateOf<FarmHostSetup.SavedWeatherSelection?>(null) }
    LaunchedEffect(lifecycle, embeddedLaunch, onboarded) {
        if (embeddedLaunch && onboarded) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            hostWeatherHydrated = false
            FarmHostSetup.observeSavedWeatherSelection(context).collectLatest { selection ->
                hostWeatherHydrated = false
                val town = selection?.publicId
                hostWeatherSelection = selection
                vm.updateSharedHostWeatherTown(town)
                // Only pre-existing locally mapped public data. No GPS, consent or network
                // action here. A changed/forgotten area cannot stay visible as the new region.
                vm.hydrateSavedHostTown(town)
                hostWeatherHydrated = true
            }
        }
    }
    val hostAreaLabel = hostWeatherSelection?.takeIf { selection -> sharedAreaReady &&
        selectedCalendarTown?.let(FarmForecastCatalog::at)?.publicId == selection.publicId
    }?.namedArea
    // Refresh only while weather is visible, and only for a previously consented exact public town.
    // Use the API cache/rate limit and keep retries bounded to one check per 5 minutes.
    LaunchedEffect(lifecycle, locationPage, selectedCalendarTown, lang, isOnline, hostWeatherHydrated) {
        if (locationPage in setOf("home", "weather") && (!embeddedLaunch || hostWeatherHydrated)) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    vm.refreshPreviouslyAuthorizedForecast()
                    kotlinx.coroutines.delay(300_000L)
                }
            }
        }
    }
    var locationJob by remember { mutableStateOf<Job?>(null) }
    var permissionPage by remember { mutableStateOf<String?>(null) }
    var gpsBusy by remember { mutableStateOf(false) }
    var gpsFailure by remember(locationPage) { mutableStateOf<FarmLocationPolicy.Failure?>(null) }
    DisposableEffect(lifecycle, locationPage) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) vm.markForecastAge()
            if (event == Lifecycle.Event.ON_STOP) {
                hostWeatherHydrated = false
                vm.updateSharedHostWeatherTown(null)
                locationJob?.cancel(); gpsBusy = false; vm.stopForecastScreen()
            }
        }
        lifecycle.addObserver(observer)
        vm.markForecastAge()
        onDispose {
            locationJob?.cancel()
            gpsBusy = false
            vm.stopForecastScreen()
            permissionPage = null
            lifecycle.removeObserver(observer)
        }
    }
    fun fetchGpsLocation(page: String) {
        if (page != latestLocationPage || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) || gpsBusy) return
        locationJob?.cancel()
        gpsBusy = true
        gpsFailure = null
        locationJob = scope.launch {
            try {
                val result = FarmForegroundLocation.fix(context)
                if (page != latestLocationPage || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@launch
                when (result) {
                    is FarmForegroundLocation.Result.Fix -> {
                        val fix = result.location
                        if (vm.updateCoords(fix.latitude, fix.longitude, fix.accuracy) && page == "weather")
                            vm.refreshWeather(showFeedback = false, force = false)
                    }
                    is FarmForegroundLocation.Result.Unavailable -> {
                        gpsFailure = result.reason
                        vm.showToast(when (result.reason) {
                        FarmLocationPolicy.Failure.PERMISSION -> if (en) "Location permission denied. Choose a town manually." else "लोकेशन अनुमति नहीं मिली। नगर चुनें।"
                        FarmLocationPolicy.Failure.DISABLED -> if (en) "Android location is off. Enable it in Settings or choose a town." else "Android लोकेशन बंद है। सेटिंग में चालू करें या नगर चुनें।"
                        FarmLocationPolicy.Failure.NO_PROVIDER -> if (en) "No location provider. Choose a town manually." else "लोकेशन प्रदाता नहीं मिला। नगर चुनें।"
                        FarmLocationPolicy.Failure.NO_FIX -> if (en) "No recent location fix. Check Android location accuracy or choose a town." else "हाल का GPS नहीं मिला। लोकेशन सटीकता जाँचें या नगर चुनें।"
                        })
                    }
                }
            } finally { gpsBusy = false }
        }
    }
    val gpsPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        val page = permissionPage
        permissionPage = null
        if (page != null && page == latestLocationPage && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            if (allowed) fetchGpsLocation(page) else {
                gpsFailure = FarmLocationPolicy.Failure.PERMISSION
                vm.showToast(if (en) "Location not shared. Choose a district instead." else "स्थान साझा नहीं किया गया। ज़िला चुनें।")
            }
        }
    }
    fun requestGps() {
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) || gpsBusy || permissionPage != null) return
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        when (farmPermissionAction(granted, embeddedLaunch,
            attemptedThisVisit = farmPermissionAttempted(context, "location"),
            canRequestAgain = farmPermissionRationale(context, Manifest.permission.ACCESS_COARSE_LOCATION))) {
            FarmPermissionAction.USE_GRANTED -> fetchGpsLocation(locationPage)
            FarmPermissionAction.OPEN_SETTINGS -> {
                // A previously denied/blocked request needs Android Settings unless rationale permits retry.
                gpsFailure = FarmLocationPolicy.Failure.PERMISSION
                if (!FarmHostSetup.openAppPermissionSettings(context))
                    vm.showToast(if (en) "Open Ram Agro AI permissions in Android Settings." else "Android सेटिंग में Ram Agro AI की अनुमतियाँ खोलें।")
            }
            FarmPermissionAction.REQUEST_RUNTIME -> {
                permissionPage = locationPage
                markFarmPermissionAttempted(context, "location")
                runCatching { gpsPermLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }.onFailure {
                    permissionPage = null
                    gpsFailure = FarmLocationPolicy.Failure.PERMISSION
                }
            }
        }
    }

    LaunchedEffect(currentRoute) {
        homePhotoRequest = homePhotoRequest.afterRouteChange(currentRoute)
    }
    val homePhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val acceptPhoto = homePhotoRequest.accepts(backStack.lastOrNull().orEmpty())
        homePhotoRequest = FarmHomePhotoRequest.IDLE
        if (acceptPhoto && uri != null) {
            FarmPhotoGrants.retain(context, uri.toString())
            navigate("scanner", FarmScannerEntry(image = uri.toString()))
        }
    }

    if (!onboarded) {
        Surface(modifier = Modifier.fillMaxSize(), color = c.bg) {
            Box(modifier = Modifier.windowInsetsPadding(WindowInsets.systemBars)) {
                OnboardingScreen(
                    lang = lang,
                    initialName = prefs.farmerName,
                    onSetLang = { vm.setLang(it) },
                    onSaveName = { vm.saveFarmerName(it) },
                    onComplete = { vm.completeOnboarding() }
                )
            }
        }
        return
    }

    // Handle Android back button for sub-screens
    BackHandler(enabled = (currentRoute != "home" || embeddedLaunch) && !WindowInsets.isImeVisible) {
        goBack()
    }

    val consent by vm.forecastConsent.collectAsStateWithLifecycle()
    consent?.let { index ->
        FarmForecastCatalog.at(index)?.let { place ->
            AlertDialog(onDismissRequest = vm::dismissForecast,
                title = { Text(if (en) "Get a forecast for ${FarmForecastCatalog.label(place, lang)}?" else "${FarmForecastCatalog.label(place, lang)} का पूर्वानुमान लें?") },
                text = { Text(if (en) "Open-Meteo receives only the listed public town centre and forecast variables. Approval lets this town refresh automatically while Home or Weather is open. You can keep forecasts offline from Weather. Your device location, field boundaries, photos, keys and records stay on your phone. The keyless service is for personal non-commercial use; results are regional model estimates." else "Open-Meteo को सिर्फ़ इस सार्वजनिक नगर के निर्देशांक और मौसम के प्रकार मिलेंगे। अनुमति देने पर होम या मौसम खुला होने पर इसी नगर का पूर्वानुमान स्वतः अपडेट होगा। मौसम में इसे ऑफ़लाइन रख सकते हैं। फ़ोन की लोकेशन, खेत की सीमा, फ़ोटो, key और रिकॉर्ड फ़ोन पर रहेंगे। मुफ़्त निजी उपयोग; क्षेत्रीय मॉडल अनुमान।") },
                confirmButton = { TextButton(onClick = {
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) vm.confirmCityForecast(index) else vm.dismissForecast()
                }, modifier = Modifier.testTag("farm_forecast_confirm")) { Text(if (en) "Get town forecast" else "कस्बे का मौसम लें") } },
                dismissButton = { TextButton(onClick = { vm.keepTownOffline(index) }, modifier = Modifier.testTag("farm_forecast_dismiss")) { Text(if (en) "Keep offline" else "ऑफ़लाइन रखें") } })
        }
    }

    var questionDispatched by remember { mutableStateOf(false) }
    val inlineQuestion = currentRoute != "home" && inlineReply.available
    // Traditional Home/full-chat handoff remains unchanged. The inline reply below is
    // screen-owned presentation; no extra Activity or modal Window intercepts the page.
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) questionDispatched = false
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    fun sendFarmQuestion(question: String) {
        val exact = question.trim()
        if (!hostAskAvailable || questionDispatched || !FarmAskDraftContract.validQuestion(exact) ||
            !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        if (inlineQuestion) {
            if (inlineReply.reveal() || inlineReply.submit(exact)) {
                showFarmAsk = false
            } else vm.showToast(if (en) "Ram Agro AI could not open. Retry." else "Ram Agro AI नहीं खुला। दोबारा प्रयास करें।")
            return
        }
        questionDispatched = true
        runCatching { context.startActivity(farmAskHostIntent(context).setAction(FarmAskDraftContract.ACTION_ASK_QUESTION)
            .putExtra(FarmAskDraftContract.EXTRA_TEXT, exact)
            .putExtra(FarmAskDraftContract.EXTRA_INLINE_REPLY, false)) }
            .onSuccess { showFarmAsk = false; onExit() }
            .onFailure {
                questionDispatched = false
                vm.showToast(if (en) "Ram Agro AI could not open. Retry." else "Ram Agro AI नहीं खुला। दोबारा प्रयास करें।")
            }
    }

    fun openSharedWeatherChooser() {
        if (!embeddedLaunch || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        // The same canonical host page, without forwarding GPS, private geometry or
        // silently changing its weather consent. The owner selects the region there.
        val intent = android.content.Intent().setClassName(context.packageName,
            "me.rerere.rikkahub.ui.activity.FarmWeatherHostActivity")
        runCatching { context.startActivity(intent) }.onFailure {
            vm.showToast(if (en) "Open Weather from Home to set its shared area." else "साझा क्षेत्र सेट करने के लिए होम से मौसम खोलें।")
        }
    }

    // Calendar needs a public-town selection, not a second weather dashboard.
    if (showCalendarTownPicker && currentRoute == "calendar") {
        CalendarPublicTownPicker(lang,onDismiss={showCalendarTownPicker=false},onSelect={ preset ->
            vm.selectRegionPreset(preset)
            showCalendarTownPicker=false
        }, savedWeatherTownId = hostWeatherSelection?.takeIf { sharedAreaReady }?.publicId,
            onUseSavedArea = { id -> if (vm.selectSavedHostTown(id)) showCalendarTownPicker = false },
            onOpenSharedWeather = if (embeddedLaunch) ({ showCalendarTownPicker = false; openSharedWeatherChooser() }) else null)
    }

    // Keep fields and save actions above the IME. No footer while typing.
    val showBottomBar = currentRoute != "scanner" && !WindowInsets.isImeVisible
    val floatingAskQuestion = FarmPageAsk.question(currentRoute, en)
    val showFloatingAsk = shouldShowFarmAskDock(currentRoute, showBottomBar,
        floatingAskQuestion != null && askWithQuestion != null)
    // Only animate the new content; the previous route (including its camera) leaves immediately.
    val allowMotion = android.animation.ValueAnimator.areAnimatorsEnabled()
    val enter = remember(currentRoute, allowMotion) { Animatable(if (allowMotion) 0f else 1f) }
    LaunchedEffect(enter) {
        if (allowMotion) enter.animateTo(1f, tween(170))
    }
    LaunchedEffect(currentRoute) {
        if (currentRoute != "calendar") showCalendarTownPicker = false
        showFarmAsk = false
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().imePadding(),
        containerColor = c.bg,
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        bottomBar = {
            if (showBottomBar) {
                // Scaffold measures this entire footer once; content never underlaps the dock.
                Column(Modifier.fillMaxWidth().background(c.bg)) {
                    if (showFloatingAsk) FarmAskFloatingButton(lang = lang, route = currentRoute) {
                        floatingAskQuestion?.let { askWithQuestion?.invoke(it) }
                    }
                    BottomNavigationBar(
                        currentRoute = currentRoute,
                        lang = lang,
                        onNavigate = { navigateBottomTab(it) },
                        onScan = { navigateBottomTab("scanner") }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                if (!isOnline && currentRoute != "scanner") {
                    OfflineBanner(lang = lang)
                }

                androidx.compose.runtime.key(currentRoute, if (currentRoute == "report") selectedReportId else null) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth().testTag("farm_route_$currentRoute").graphicsLayer {
                    alpha = enter.value
                    translationY = (1f - enter.value) * 5.dp.toPx()
                }) {
                    when (currentRoute) {
                        "home" -> HomeScreen(
                            lang = lang,
                            farmerName = prefs.farmerName,
                            locationName = locationName,
                            weather = weather,
                            farmerAreaLabel = hostAreaLabel,
                            savedFarms = farms,
                            unreadCount = unreadCount,
                            nimKeySet = false,
                            speakingId = speakingId,
                            onToggleLang = { vm.toggleLang() },
                            onExit = onReturnHost,
                            onRefreshWeather = { vm.refreshWeather(true, force = true) },
                            onToggleSpeak = { id, text -> vm.toggleSpeak(id, text) },
                            onNavigate = { navigate(it) },
                            onOpenScanner = { mode -> navigate("scanner", FarmScannerEntry(mode = mode)) },
                            onUploadPhoto = {
                                if (homePhotoRequest == FarmHomePhotoRequest.IDLE && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                                    homePhotoRequest = FarmHomePhotoRequest.AWAITING_RESULT
                                    runCatching {
                                        homePhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    }.onFailure {
                                        homePhotoRequest = FarmHomePhotoRequest.IDLE
                                        vm.showToast(if (en) "Photos unavailable. Try the scanner." else "फ़ोटो नहीं खुली। स्कैनर आज़माएँ।")
                                    }
                                }
                            },
                            onOpenMapMeasure = {
                                vm.mapStartMeasure = true
                                navigate("map")
                            },
                            onOpenMandi = { IntentHelper.openUrl(context, "https://enam.gov.in/dashboard/agmarknet") },
                            onOpenGpt = { q ->
                                if (hostAskAvailable && q.isNotBlank()) sendFarmQuestion(q.take(FarmAskDraftContract.MAX_QUESTION_LENGTH))
                                else if (askWithQuestion != null) askWithQuestion("")
                                else navigate("agrigpt")
                            }
                        )

                        "weather" -> if (weatherHostForwarding) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        } else WeatherScreen(
                            vm = vm,
                            lang = lang,
                            locationName = locationName,
                            weather = weather,
                            dailyAlert = prefs.weatherAlert,
                            speakingId = speakingId,
                            onBack = { goBack() },
                            onSearchLocation = { vm.searchLocation(it) },
                            onRequestGps = { requestGps() },
                            gpsBusy = gpsBusy,
                            gpsFailure = gpsFailure,
                            sharedAreaReady = sharedAreaReady,
                            onCancelGps = { locationJob?.cancel() },
                            onReuseHomeArea = if (embeddedLaunch) ({
                                scope.launch {
                                    val town = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        FarmHostSetup.savedWeatherTownIdOnRequest(context)
                                    }
                                    if (latestLocationPage == "weather" && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                                        if (town != null && vm.selectSavedHostTown(town)) vm.refreshSharedHostForecast(town)
                                        else vm.showToast(if (en) "No saved Home area matches a listed town. Choose one manually." else "सहेजे होम क्षेत्र का नगर नहीं मिला। सूची से नगर चुनें।")
                                    }
                                }
                            }) else null,
                            onToggleAlert = { vm.toggleWeatherAlert() },
                            onToggleSpeak = { id, text -> vm.toggleSpeak(id, text) }
                        )

                        "scanner" -> ScannerScreen(
                            lang = lang,
                            initialMode = vm.scanMode,
                            initialImagePath = vm.scanInitialImage,
                            requireOriginalReportPhoto = vm.scanInitialOfflineReview,
                            nimKeySet = false,
                            onClose = { goBack() },
                            onOpenReports = { navigate("reports") },
                            onAnalyze = { mode, crop, part, imgPath ->
                                vm.analyzeAndSaveScan(mode, crop, part, imgPath, locationName.takeUnless { vm.scanInitialOfflineReview }.orEmpty())
                                backStack.removeLastOrNull()
                                navigate("report")
                            },
                            onShowToast = { vm.showToast(it) },
                            permissionsInHostSettings = embeddedLaunch,
                            publicAreaLabel = locationName.takeUnless { vm.scanInitialOfflineReview }.orEmpty(),
                            onQuestion = askCallback,
                            onVisionDraft = if (hostAskAvailable && !vm.scanInitialOfflineReview) ({ staged, prompt, selection ->
                                if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) false else runCatching {
                                    context.startActivity(farmAskHostIntent(context).apply {
                                        action = FarmVisionContract.ACTION_LOCAL_SCAN
                                        putExtra(FarmVisionContract.EXTRA_SCAN_ID, java.util.UUID.randomUUID().toString())
                                        putExtra(FarmAskDraftContract.EXTRA_TEXT, prompt)
                                        putExtra(FarmVisionContract.EXTRA_PHOTO, android.net.Uri.fromFile(staged).toString())
                                        // Local-only scanner action; no provider authorization extra.
                                        putExtra(FarmVisionContract.EXTRA_SELECTED_CROP, selection.crop)
                                        putExtra(FarmVisionContract.EXTRA_SELECTED_PART, selection.part)
                                        putExtra(FarmVisionContract.EXTRA_SELECTED_MODE, selection.mode)
                                    })
                                    onExit()
                                    true
                                }.getOrDefault(false)
                            }) else null,
                            onResumeVisionDraft = if (hostAskAvailable && !vm.scanInitialOfflineReview) ({ pending ->
                                if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) false else runCatching {
                                    context.startActivity(farmAskHostIntent(context).apply {
                                        action = FarmVisionContract.ACTION
                                        putExtra(FarmAskDraftContract.EXTRA_TEXT, pending.request)
                                        putExtra(FarmVisionContract.EXTRA_PHOTO, android.net.Uri.fromFile(pending.file).toString())
                                        putExtra(FarmVisionContract.EXTRA_RESUME_PENDING, true)
                                    })
                                    onExit()
                                    true
                                }.getOrDefault(false)
                            }) else null
                        )

                        "report" -> ReportScreen(
                            lang = lang,
                            report = activeReport,
                            speakingId = speakingId,
                            onBack = { goBack() },
                            onSave = { vm.saveReport(it) },
                            onAskGpt = { q ->
                                if (askWithQuestion != null) askWithQuestion(requireNotNull(FarmPageAsk.question("report", en)))
                                else navigate("agrigpt")
                            },
                            onScanAgain = { mode -> navigate("scanner", FarmScannerEntry(mode = mode)) },
                            onAnalyzePhoto = if (hostAskAvailable) ({ report ->
                                // Bind to the currently displayed report; never substitute another record.
                                if (activeReport?.id == report.id && report.imagePath.isNotBlank()) {
                                    navigate("scanner", FarmScannerEntry(mode = report.category, image = report.imagePath))
                                }
                            }) else null,
                            onToggleSpeak = { id, text -> vm.toggleSpeak(id, text) }
                        )

                        "reports" -> ReportsScreen(
                            lang = lang,
                            reports = reports,
                            plots = plots,
                            calcs = calcs,
                            grainLogs = grainLogs,
                            tokens = tokens,
                            legacyPestReports = legacyPestReports,
                            diaryCount = diary.size,
                            onOpenPrivateNotes = { navigate("community") },
                            onOpenReport = { rep ->
                                vm.openReport(rep)
                                navigate("report")
                            },
                            onDeleteReport = { vm.deleteReport(it) }
                        )

                        "calendar" -> FarmCalendarScreen(
                            farms = farms, lang = lang, onBack = { goBack() }, onManage = { navigate("farms") },
                            onAdd = { addFarmRequested = true; navigate("farms") },
                            onAskAi = askWithQuestion?.let { ask -> { summary ->
                                ask(if (en) "Help plan crop work for my sowing date and region." else "मेरी बुवाई तिथि और क्षेत्र के अनुसार खेती का काम समझाइए।")
                                farmAskCalendarSummary = summary
                            } },
                            publicTown = publicCalendarTown,
                            publicAreaSource = selectedArea.mode.label(en).takeIf { publicCalendarTown != null },
                            onChooseTown = { showCalendarTownPicker = true }
                        )

                        "farms" -> MyFarmsScreen(
                            vm = vm,
                            lang = lang,
                            onBack = { goBack() },
                            startOnDiary = farmStartOnDiary,
                            startOnMap = mapFocusRequested,
                            startMapMeasurement = vm.mapStartMeasure,
                            onMapFocusConsumed = { mapFocusRequested = false; vm.mapStartMeasure = false },
                            onRequestMapGps = { requestGps() },
                            savedWeatherTownId = hostWeatherSelection?.takeIf { hostWeatherHydrated }?.publicId,
                            sharedAreaReady = sharedAreaReady,
                            onOpenSharedWeather = if (embeddedLaunch) ::openSharedWeatherChooser else null,
                            startWithAddFarm = addFarmRequested,
                            onInitialAddFormConsumed = { addFarmRequested = false },
                            onOpenCalculatorWithArea = { area ->
                                vm.calcInitialArea = area
                                navigate("calculator")
                            }
                        )

                        "calculator" -> CalculatorScreen(
                            vm = vm,
                            lang = lang,
                            initialArea = vm.calcInitialArea,
                            onBack = { goBack() },
                            onAskAi = askWithQuestion?.let { ask -> { summary ->
                                ask(requireNotNull(FarmPageAsk.question("calculator", en)))
                                farmAskFertilizerSummary = summary
                            } },
                            onGenerateToken = { prefill ->
                                vm.tokenPrefill = prefill
                                navigate("token")
                            }
                        )

                        "graincalc" -> GrainCalcScreen(
                            vm = vm,
                            lang = lang,
                            onBack = { goBack() },
                            onAskAi = askWithQuestion?.let { ask -> { summary ->
                                ask(requireNotNull(FarmPageAsk.question("graincalc", en)))
                                farmAskGrainSummary = summary
                            } }
                        )

                        "token" -> TokenScreen(
                            vm = vm,
                            lang = lang,
                            prefill = vm.tokenPrefill,
                            onBack = { goBack() }
                        )

                        "natural" -> NaturalFarmingScreen(
                            vm = vm,
                            lang = lang,
                            onBack = { goBack() },
                            onAskAi = askWithQuestion?.let { ask -> { question, summary ->
                                ask(question)
                                farmAskNaturalSummary = summary
                            } }
                        )

                        "community" -> CommunityScreen(
                            vm = vm,
                            lang = lang,
                            publicAreaLabel = locationName,
                            onBack = { goBack() }
                        )

                        "agrigpt" -> FarmReferencesScreen(
                            lang = lang,
                            onBack = { goBack() },
                            onAskAi = if (hostAskAvailable) ::sendFarmQuestion else null,
                            onOpenArticles = { vm.initialArticleId = null; navigate("articles") }
                        )

                        "schemes" -> SchemesScreen(vm = vm, lang = lang, onBack = { goBack() }, onAskAi = askWithQuestion)
                        "articles" -> ArticlesScreen(
                            vm = vm,
                            lang = lang,
                            initialArticleId = vm.initialArticleId,
                            onBack = { goBack() }
                        )
                        "profile" -> ProfileScreen(vm = vm, lang = lang, onNavigate = { navigate(it) }, onBack = { goBack() }, onAskAi = askCallback)
                        "notifications" -> NotificationsScreen(vm = vm, lang = lang, onBack = { goBack() })
                        "search" -> GlobalSearchScreen(
                            vm = vm,
                            lang = lang,
                            onBack = { goBack() },
                            onNavigate = { navigate(it) }
                        )
                        "services" -> AllServicesScreen(
                            lang = lang,
                            onBack = { goBack() },
                            onNavigate = { navigate(it) },
                            onAskAi = askCallback
                        )
                    }
                }
            }

            }

            // Toast overlay
            AnimatedVisibility(
                visible = toast.isNotBlank(),
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 18.dp, start = 20.dp, end = 20.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xE6111827))
                        .padding(horizontal = 16.dp, vertical = 9.dp)
                ) {
                    Text(toast, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
            if (showFarmAsk && hostAskAvailable) {
                FarmAskAiReview(lang,
                    weather = publicCalendarTown?.takeIf { FarmPageAsk.supportsRegionalContext(currentRoute) }?.let { FarmAskDraft.weatherSummary(weather, it) },
                    observation = FarmPageAsk.selectedObservation(currentRoute, activeReport),
                    farms = FarmAskDraft.farmsSummary(farms),
                    diary = FarmAskDraft.diarySummary(diary),
                    initialQuestion = farmAskQuestion,
                    pageSummary = when (currentRoute) {
                        "calendar" -> farmAskCalendarSummary
                        "calculator" -> farmAskFertilizerSummary
                        "graincalc" -> farmAskGrainSummary
                        "natural" -> farmAskNaturalSummary
                        "reports" -> {
                            val counts = summarizeSavedRecordCounts(reports, legacyPestReports, plots.size,
                                calcs.size, grainLogs.size, tokens.size, diary.size)
                            FarmAskDraft.recordsSummary(counts.observations, counts.plotRecords, calcs.size,
                                grainLogs.size, counts.slips, counts.diaryEntries)
                        }
                        else -> null
                    },
                    regionSummary = FarmAskDraft.regionSummary(selectedArea, currentRoute, en),
                    onDismiss = { showFarmAsk = false },
                    onAskQuestion = ::sendFarmQuestion,
                    inlineReply = inlineQuestion,
                    onOpenDraft = { exact ->
                        if (FarmAskDraftContract.validDraft(exact) && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                            runCatching { context.startActivity(farmAskHostIntent(context).putExtra(FarmAskDraftContract.EXTRA_TEXT, exact)) }
                                .onSuccess { showFarmAsk = false; onExit() }
                                .onFailure { vm.showToast(if (en) "Ram Agro AI draft could not open. Retry." else "Ram Agro AI ड्राफ्ट नहीं खुला। दोबारा प्रयास करें।") }
                        }
                    })
            }
            if (currentRoute != "home" && currentRoute != "scanner") {
                FarmInlineReplyOverlay(inlineReply, lang)
            }
        }
    }
}
