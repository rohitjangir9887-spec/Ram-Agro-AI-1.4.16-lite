package com.ramagro.ai.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ramagro.ai.FarmForegroundLocation
import com.ramagro.ai.FarmPublicArea
import com.ramagro.ai.FarmForecastCatalog
import com.ramagro.ai.FarmPublicMapConsent
import com.ramagro.ai.FarmHostSetup
import com.ramagro.ai.FarmPermissionAction
import com.ramagro.ai.preciseFieldPermissionAction
import com.ramagro.ai.PRECISE_FIELD_LOCATION_LEDGER_KEY
import com.ramagro.ai.farmPermissionAttempted
import com.ramagro.ai.farmPermissionRationale
import com.ramagro.ai.markFarmPermissionAttempted
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ramagro.ai.data.model.*
import com.ramagro.ai.data.seed.AgriData
import com.ramagro.ai.ui.MainViewModel
import com.ramagro.ai.ui.components.*
import com.ramagro.ai.ui.theme.AgroTheme
import com.ramagro.ai.util.GeoMath
import com.ramagro.ai.util.IntentHelper
import com.ramagro.ai.util.QrCodeUtil
import kotlin.math.*

private enum class MapStyleMode(val labelHi: String, val labelEn: String) {
    NORMAL("थीम", "Theme"), LIGHT("हल्का", "Light"), DARK("गहरा", "Dark")
}

// Session-only draft, never used for public tile requests.
internal data class PausedFieldDraft(val center: GeoPoint, val zoom: Int, val pan: Offset,
    val corners: List<GeoPoint>, val locallyAnchored: Boolean)

/** Local session state owned by the combined Farms page, surviving lazy item disposal. */
internal class FieldMapSession(initialCenter: GeoPoint) {
    val center = mutableStateOf(initialCenter)
    val zoom = mutableIntStateOf(11)
    val pan = mutableStateOf(Offset.Zero)
    val publicPan = mutableStateOf(Offset.Zero)
    val measureMode = mutableStateOf(false)
    val polygonPoints = mutableStateOf<List<GeoPoint>>(emptyList())
    val pausedDraft = mutableStateOf<PausedFieldDraft?>(null)
    val localAnchor = mutableStateOf(false)
    var measureRequested by mutableStateOf(false)
}
private fun latLngToWorld(lat: Double, lng: Double, zoom: Int): Pair<Double, Double> {
    val n = (1 shl zoom).toDouble()
    val x = (lng + 180.0) / 360.0 * n * 256.0
    val latRad = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
    val y = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n * 256.0
    return x to y
}

private fun worldToLatLng(wx: Double, wy: Double, zoom: Int): GeoPoint {
    val n = (1 shl zoom).toDouble()
    val lng = wx / (n * 256.0) * 360.0 - 180.0
    val latRad = atan(sinh(PI * (1.0 - 2.0 * wy / (n * 256.0))))
    return GeoPoint(Math.toDegrees(latRad), lng)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FieldMapSection(
    vm: MainViewModel,
    lang: String,
    session: FieldMapSession,
    savedWeatherTownId: String? = null,
    parentVisible: Boolean = true,
    sharedAreaReady: Boolean = true,
    onOpenSharedWeather: (() -> Unit)? = null,
    onRequestGps: () -> Unit,
    onUseAreaInCalc: (Double) -> Unit
) {
    val c = AgroTheme.colors
    val en = lang == "en"
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    val persistedArea by vm.publicArea.collectAsState()
    val publicArea = persistedArea.takeIf { sharedAreaReady }?.forLanguage(lang) ?: FarmPublicArea.empty()
    val coords = publicArea.center
    val selectedTown = publicArea.townIndex
    val locationName = publicArea.label
    // Accuracy is meaningful only for an actual precise field fix in this local map session.
    var accuracyM by remember { mutableStateOf<Float?>(null) }
    val prefs by vm.prefs.collectAsState()
    val networkValidated by vm.isOnline.collectAsState()

    var center by session.center
    var zoom by session.zoom
    var panOffset by session.pan
    var publicPanOffset by session.publicPan
    var mapSize by remember { mutableStateOf(IntSize(1, 1)) }
    var panelVisible by remember { mutableStateOf(false) }

    var mapStyle by remember { mutableStateOf(MapStyleMode.NORMAL) }
    var showLayersSheet by remember { mutableStateOf(false) }
    var showRegionSheet by remember { mutableStateOf(false) }
    var showGeoJsonDialog by remember { mutableStateOf(false) }
    var geoJsonInput by remember { mutableStateOf("") }

    var measureMode by session.measureMode
    var walkRecordMode by remember { mutableStateOf(false) }

    var polygonPoints by session.polygonPoints
    var pausedFieldDraft by session.pausedDraft
    var localAnchor by session.localAnchor
    var searchQuery by remember { mutableStateOf("") }
    var onlineOptIn by remember(context) { mutableStateOf(FarmPublicMapConsent.enabled(context)) }
    var tileRetry by remember { mutableIntStateOf(0) }
    val tileImages = remember { mutableStateMapOf<PublicMapTile, ImageBitmap>() }
    val tileLoadedAt = remember { mutableMapOf<PublicMapTile, Long>() }
    var handledRetry by remember { mutableIntStateOf(0) }
    var tileLoading by remember { mutableStateOf(false) }
    // Online maps never reuse a private GPS/imported-map center or a measured boundary.
    val publicTown = selectedTown?.let(FarmForecastCatalog::at)
    val onlineAvailable = PublicMapViewport.allowed(true, publicTown != null, measureMode, localAnchor, polygonPoints.isNotEmpty())
    // Restore the embedded host area's current provenance before using cached native
    // selection. Never briefly request a previously inherited but forgotten town.
    val onlineActive = sharedAreaReady && onlineOptIn && onlineAvailable && zoom <= PublicMapViewport.MAX_ZOOM
    val visibleCenter = if (onlineActive && publicTown != null) GeoPoint(publicTown.lat, publicTown.lng) else center
    val visiblePan = if (onlineActive) publicPanOffset else panOffset
    val tileScale = if (onlineActive && LocalDensity.current.density >= 2f) 2f else 1f
    val publicWorld = latLngToWorld(visibleCenter.lat, visibleCenter.lng, zoom)
    val tileLeft = publicWorld.first - mapSize.width / (2.0 * tileScale) - visiblePan.x / tileScale
    val tileTop = publicWorld.second - mapSize.height / (2.0 * tileScale) - visiblePan.y / tileScale
    val tileWidth = ceil(mapSize.width / tileScale.toDouble()).toInt()
    val tileHeight = ceil(mapSize.height / tileScale.toDouble()).toInt()
    val tileRequests = remember(onlineActive, zoom, tileLeft, tileTop, tileWidth, tileHeight) {
        if (onlineActive) PublicMapViewport.visible(zoom, tileLeft, tileTop, tileWidth, tileHeight) else emptyList()
    }
    val loadedTileCount = tileRequests.count { tileImages.containsKey(it) }
    val mayRequestTiles = PublicMapRefreshPolicy.mayRequest(
        onlineOptIn, onlineActive, parentVisible && panelVisible, networkValidated
    )
    fun changeMapZoom(publicMode: Boolean, delta: Int, pivot: Offset = Offset(mapSize.width / 2f, mapSize.height / 2f)) {
        val next = (zoom + delta).coerceIn(PublicMapViewport.MIN_ZOOM, if (publicMode) PublicMapViewport.MAX_ZOOM else 18)
        if (next == zoom) return
        val ratio = 2f.pow((next - zoom).toFloat())
        val mapCentre = Offset(mapSize.width / 2f, mapSize.height / 2f)
        val relative = if (pivot.x.isFinite() && pivot.y.isFinite()) pivot - mapCentre else Offset.Zero
        if (publicMode) publicPanOffset = publicPanOffset * ratio + relative * (1f - ratio)
        else panOffset = panOffset * ratio + relative * (1f - ratio)
        zoom = next
    }
    var customBighaText by remember(prefs.customBighaSqm) { mutableStateOf(prefs.customBighaSqm.toInt().toString()) }

    var savePlotName by rememberSaveable { mutableStateOf("") }
    var savePlotCrop by rememberSaveable { mutableStateOf("") }
    var savePlotSowing by rememberSaveable { mutableStateOf("") }
    var savePlotNotes by rememberSaveable { mutableStateOf("") }
    var showSaveDialog by remember { mutableStateOf(false) }
    val saveScope = rememberCoroutineScope()
    var savingPlot by remember { mutableStateOf(false) }
    var plotSaveFailed by remember { mutableStateOf(false) }
    var qrPlotCode by remember { mutableStateOf<String?>(null) }
    var qrAreaSnapshot by remember { mutableStateOf<FieldAreaResult?>(null) }

    val validation = remember(polygonPoints, lang) { GeoMath.validatePolygon(polygonPoints, lang) }
    val areaResult = remember(polygonPoints, prefs.bighaType, prefs.customBighaSqm) {
        GeoMath.computeFieldArea(polygonPoints, prefs.bighaType, prefs.customBighaSqm)
    }

    // GPS corners are local measurements and never the reference town or a rounded forecast coordinate.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var pendingFix by remember { mutableStateOf<String?>(null) }
    var singleFix by remember { mutableStateOf(false) }
    fun startLocalMeasurement(action: String) {
        if (action == "walk") walkRecordMode = true else if (action == "corner") singleFix = true
    }
    val precisionPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grant ->
        val action = pendingFix
        pendingFix = null
        // A permission result authorizes nothing after leaving the private measurement screen.
        if (action != null && measureMode && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            if (grant[Manifest.permission.ACCESS_FINE_LOCATION] == true &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                startLocalMeasurement(action) // Actual fixes remain RESUMED-only below.
            } else vm.showToast(if (en) "Precise GPS not granted. Import your own GeoJSON or use a manual area calculator." else "सटीक GPS अनुमति नहीं मिली। अपना GeoJSON आयात करें या मैनुअल गणना लें।")
        }
    }
    fun requestLocalMeasurement(action: String) {
        if (action !in setOf("walk", "corner") || !measureMode || pendingFix != null ||
            !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        val preciseGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        when (preciseFieldPermissionAction(preciseGranted,
            farmPermissionAttempted(context, PRECISE_FIELD_LOCATION_LEDGER_KEY),
            farmPermissionRationale(context, Manifest.permission.ACCESS_FINE_LOCATION))) {
            FarmPermissionAction.USE_GRANTED -> startLocalMeasurement(action)
            FarmPermissionAction.REQUEST_RUNTIME -> {
                pendingFix = action
                markFarmPermissionAttempted(context, PRECISE_FIELD_LOCATION_LEDGER_KEY)
                runCatching {
                    precisionPermission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                }.onFailure {
                    pendingFix = null
                    vm.showToast(if (en) "Review precise location permission in Android Settings." else "Android सेटिंग में सटीक स्थान की अनुमति देखें।")
                }
            }
            FarmPermissionAction.OPEN_SETTINGS -> {
                // Do not start recording from Settings return; farmer taps the GPS control again.
                if (FarmHostSetup.openAppPermissionSettings(context)) {
                    vm.showToast(if (en) "Enable precise location, then tap GPS again." else "सटीक स्थान की अनुमति दें, फिर GPS पर टैप करें।")
                } else vm.showToast(if (en) "Open Ram Agro AI permissions in Android Settings." else "Android सेटिंग में Ram Agro AI की अनुमतियाँ खोलें।")
            }
        }
    }
    fun setMeasurementMode(enabled: Boolean) {
        walkRecordMode = false; singleFix = false; accuracyM = null; measureMode = enabled
        if (enabled) {
            val draft = pausedFieldDraft
            if (draft != null) {
                center = draft.center; zoom = draft.zoom; panOffset = draft.pan
                polygonPoints = draft.corners; localAnchor = draft.locallyAnchored
                pausedFieldDraft = null
            } else if (polygonPoints.isEmpty() && !localAnchor) {
                center = coords; panOffset = Offset.Zero; zoom = max(zoom, 16)
            }
        } else {
            pausedFieldDraft = if (polygonPoints.isNotEmpty())
                PausedFieldDraft(center, zoom, panOffset, polygonPoints, localAnchor) else null
            polygonPoints = emptyList(); localAnchor = false
            center = coords; panOffset = Offset.Zero
            publicPanOffset = Offset.Zero; zoom = zoom.coerceAtMost(PublicMapViewport.MAX_ZOOM)
        }
    }
    LaunchedEffect(session.measureRequested) {
        if (session.measureRequested) {
            if (!measureMode) setMeasurementMode(true)
            session.measureRequested = false
        }
    }
    LaunchedEffect(coords) {
        if (!measureMode || !localAnchor) center = coords
        if (onlineOptIn) publicPanOffset = Offset.Zero
    }
    // The persisted opt-in is separate from a temporary private measurement mode.
    // Do not erase it during hydration, a measurement, or while a town has not been chosen.
    LaunchedEffect(publicTown?.publicId, onlineAvailable, onlineOptIn) {
        if (onlineOptIn && onlineAvailable) {
            publicPanOffset = Offset.Zero
            zoom = zoom.coerceAtMost(PublicMapViewport.MAX_ZOOM)
        }
    }
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) onlineOptIn = FarmPublicMapConsent.enabled(context)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(tileRequests.toSet(), tileRetry, lifecycle, mayRequestTiles) {
        // Cancel previous viewport requests on pan/zoom, scrolling away, screen exit,
        // consent withdrawal, loss of the network or backgrounding. No prefetch.
        tileImages.keys.toList().filterNot(tileRequests::contains).forEach {
            tileImages.remove(it)
            tileLoadedAt.remove(it)
        }
        if (!mayRequestTiles || tileRequests.isEmpty()) { tileLoading = false; return@LaunchedEffect }
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var retryRequested = tileRetry != handledRetry
            handledRetry = tileRetry
            // Revisit a currently displayed viewport on entry/reconnect and bounded age
            // checks; the loader honors HTTP Cache-Control, never forces a refresh.
            while (isActive && FarmPublicMapConsent.enabled(context)) {
                val now = android.os.SystemClock.elapsedRealtime()
                val pending = tileRequests.filter {
                    PublicMapRefreshPolicy.needsLookup(tileLoadedAt[it], now, retryRequested)
                }
                retryRequested = false
                if (pending.isNotEmpty()) {
                    tileLoading = true
                    try {
                        delay(200) // avoid fetching intermediate viewports
                        withTimeoutOrNull(15_000L) { coroutineScope {
                            repeat(2) { worker ->
                                launch {
                                    for (i in worker until pending.size step 2) {
                                        if (!FarmPublicMapConsent.enabled(context)) break
                                        val tile = pending[i]
                                        PublicMapLoader.load(context, tile)?.let {
                                            tileImages[tile] = it
                                            tileLoadedAt[tile] = android.os.SystemClock.elapsedRealtime()
                                        }
                                    }
                                }
                            }
                        } }
                    } finally { tileLoading = false }
                }
                // While this map stays onscreen, check again at a conservative interval.
                // Resume or reconnect restarts this block, not a background job.
                delay(PublicMapRefreshPolicy.CHECK_INTERVAL_MS)
            }
        }
    }
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) { walkRecordMode = false; singleFix = false } }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(measureMode, walkRecordMode, singleFix, lifecycle) {
        if (!measureMode || (!walkRecordMode && !singleFix)) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            do {
                val fix = FarmForegroundLocation.current(context, precise = true)
                if (fix != null && fix.hasAccuracy() && fix.accuracy <= 25f && GeoMath.isValidCoordinate(fix.latitude, fix.longitude)) {
                    accuracyM = fix.accuracy
                    val next = GeoPoint(fix.latitude, fix.longitude)
                    val last = polygonPoints.lastOrNull()
                    if (last == null) { center = next; panOffset = Offset.Zero; zoom = max(zoom, 16); localAnchor = true }
                    if (last == null || GeoMath.distanceMeters(last, next) >= 3.0) polygonPoints = polygonPoints + next
                } else if (singleFix) vm.showToast(if (en) "No accurate recent fix. Retry outdoors or import your boundary." else "सही GPS नहीं मिला। खुले में प्रयास या सीमा आयात करें।")
                singleFix = false
                if (walkRecordMode) delay(5_000L)
            } while (walkRecordMode && isActive)
        }
    }
    val mapPanelHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp * .60f).coerceIn(260.dp, 460.dp)
    Column(modifier = Modifier.fillMaxWidth().background(c.bg)) {
        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            AppHeader(
                title = if (en) "Field map & measurement" else "खेत का नक्शा और माप",
                right = {
                    IconButton(enabled = !measureMode && !localAnchor && polygonPoints.isEmpty(), onClick = { searchQuery = ""; showRegionSheet = true }) {
                        Icon(Icons.Default.LocationCity, contentDescription = if (en) "Change public map area" else "सार्वजनिक नक्शे का इलाका बदलें", tint = c.primary)
                    }
                }
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                if (en) "Online map: public area only (OpenStreetMap). Private field measurements stay offline."
                else "ऑनलाइन नक्शा: केवल सार्वजनिक इलाका (OpenStreetMap)। निजी खेत की माप ऑफ़लाइन।",
                color = c.textMuted, fontSize = 11.sp
            )
            if (!measureMode && publicArea.publicId != null) Text(
                publicArea.mode.label(en), color = c.textMuted, fontSize = 11.sp,
                modifier = Modifier.testTag("map_public_area_source")
            )
            Text(if (measureMode) {
                if (en) "Private measurement is offline. Drag/pinch; exit to return to public map." else "निजी माप ऑफ़लाइन है। खींचें/पिंच करें; बाहर निकलकर ऑनलाइन नक्शा देखें।"
            } else if (pausedFieldDraft != null) {
                if (en) "Draft retained locally · Measure to resume · Drag/pinch to explore" else "माप ड्राफ्ट स्थानीय है · माप फिर शुरू करें · खींचें/पिंच करें"
            } else if (en) "Drag to move · Pinch to zoom" else "खींचकर चलाएँ · पिंच से ज़ूम", color = c.textMuted, fontSize = 11.sp)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    FilterChipPill(
                        text = when {
                            onlineActive && loadedTileCount > 0 -> if (en) "Online map on" else "ऑनलाइन चालू"
                            onlineActive -> if (en) "Public map selected" else "सार्वजनिक नक्शा चुना"
                            onlineOptIn && publicTown == null -> if (en) "Choose town for map" else "नक्शे के लिए नगर"
                            else -> if (en) "Show online map" else "ऑनलाइन नक्शा"
                        },
                        selected = onlineActive,
                        icon = Icons.Default.Map,
                        onClick = {
                            when {
                                onlineActive -> {
                                    val saved = FarmPublicMapConsent.setEnabled(context, false)
                                    onlineOptIn = false
                                    if (!saved) vm.showToast(if (en) "Map stopped for this session; choice could not be saved. Try again." else "इस सत्र में नक्शा बंद है; विकल्प सुरक्षित नहीं हुआ। फिर कोशिश करें।")
                                }
                                measureMode || localAnchor || polygonPoints.isNotEmpty() -> vm.showToast(if (en) "Private field measurement stays offline." else "निजी खेत माप ऑफ़लाइन रहती है।")
                                publicTown == null || onlineAvailable -> {
                                    // The disclosure immediately above this button describes the public viewport.
                                    if (FarmPublicMapConsent.setEnabled(context, true)) {
                                        onlineOptIn = FarmPublicMapConsent.enabled(context)
                                        publicPanOffset = Offset.Zero
                                        zoom = zoom.coerceAtMost(PublicMapViewport.MAX_ZOOM)
                                        if (publicTown == null) showRegionSheet = true
                                        else center = GeoPoint(publicTown.lat, publicTown.lng)
                                    } else {
                                        onlineOptIn = false
                                        vm.showToast(if (en) "Could not save map choice. Try again." else "नक्शे का विकल्प सुरक्षित नहीं हुआ। फिर कोशिश करें।")
                                    }
                                }
                                else -> vm.showToast(if (en) "Finish the private measurement first; reopen the map for online viewing." else "निजी माप पहले पूरी करें; ऑनलाइन नक्शे के लिए पेज फिर खोलें।")
                            }
                        },
                        modifier = Modifier.testTag("map_online_toggle")
                    )
                }
                item {
                    FilterChipPill(
                        text = if (en) "Layers (${if (en) mapStyle.labelEn else mapStyle.labelHi})" else "लेयर्स (${mapStyle.labelHi})",
                        selected = true,
                        icon = Icons.Default.Layers,
                        onClick = { showLayersSheet = true },
                        modifier = Modifier.testTag("map_layers_button")
                    )
                }
                item {
                    FilterChipPill(
                        text = if (measureMode) { if (en) "Exit measure" else "माप बंद करें" } else { if (en) "Measure Plot" else "खेत नापें" },
                        selected = measureMode,
                        icon = Icons.Default.Straighten,
                        onClick = { setMeasurementMode(!measureMode) }
                    )
                }
                item {
                    FilterChipPill(
                        text = "GeoJSON",
                        selected = false,
                        icon = Icons.Default.Code,
                        onClick = {
                            if (polygonPoints.size >= 3) {
                                geoJsonInput = GeoMath.exportGeoJson(savePlotName.ifBlank { "MyFarm" }, savePlotCrop, polygonPoints)
                            }
                            showGeoJsonDialog = true
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        // Map Canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(mapPanelHeight)
                .padding(horizontal = 16.dp)
                .testTag("farm_map_panel")
                .clip(RoundedCornerShape(16.dp))
                .border(1.dp, c.border, RoundedCornerShape(16.dp))
                .background(if (mapStyle == MapStyleMode.DARK || (mapStyle == MapStyleMode.NORMAL && c.isDark)) Color(0xFF0E1B16) else Color(0xFFE5EFE9))
                .onSizeChanged { mapSize = it }
                .onGloballyPositioned { panelVisible = it.isAttached && !it.boundsInWindow().isEmpty }
                .pointerInput(measureMode, onlineActive) {
                    var pinch = 1f
                    detectTransformGestures { centroid, pan, gestureZoom, _ ->
                        if (onlineActive) publicPanOffset += pan else panOffset += pan
                        if (gestureZoom.isFinite() && gestureZoom > 0f) pinch *= gestureZoom
                        if (pinch >= 1.35f) { changeMapZoom(onlineActive, 1, centroid); pinch = 1f }
                        else if (pinch <= 1f / 1.35f) { changeMapZoom(onlineActive, -1, centroid); pinch = 1f }
                    }
                }
                .pointerInput(measureMode, localAnchor) {
                    detectTapGestures { tap ->
                        if (measureMode && localAnchor) {
                            val cw = latLngToWorld(center.lat, center.lng, zoom)
                            val wx = cw.first - mapSize.width / 2.0 - panOffset.x + tap.x
                            val wy = cw.second - mapSize.height / 2.0 - panOffset.y + tap.y
                            polygonPoints = polygonPoints + worldToLatLng(wx, wy, zoom)
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val gridStep = 48.dp.toPx()
                val gridColor = if (mapStyle == MapStyleMode.DARK || (mapStyle == MapStyleMode.NORMAL && c.isDark)) Color(0xFF1D3A30) else Color(0xFFD2E1D8)
                var gx = (visiblePan.x % gridStep)
                while (gx < size.width) { drawLine(gridColor, Offset(gx, 0f), Offset(gx, size.height), strokeWidth = 1f); gx += gridStep }
                var gy = (visiblePan.y % gridStep)
                while (gy < size.height) { drawLine(gridColor, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f); gy += gridStep }

                val cw = latLngToWorld(visibleCenter.lat, visibleCenter.lng, zoom)
                val ox = cw.first - size.width / (2.0 * tileScale) - visiblePan.x / tileScale
                val oy = cw.second - size.height / (2.0 * tileScale) - visiblePan.y / tileScale

                // Paint only tiles matching the current public viewport. Old/failed tiles remain an honest grid.
                if (onlineActive) tileRequests.forEach { tile ->
                    tileImages[tile]?.let { bitmap ->
                        drawImage(
                            image = bitmap,
                            dstOffset = IntOffset(((tile.x * 256.0 - ox) * tileScale).roundToInt(), ((tile.y * 256.0 - oy) * tileScale).roundToInt()),
                            dstSize = IntSize((256 * tileScale).roundToInt(), (256 * tileScale).roundToInt())
                        )
                    }
                }
                fun toScreen(pt: GeoPoint): Offset {
                    val w = latLngToWorld(pt.lat, pt.lng, zoom)
                    return Offset(((w.first - ox) * tileScale).toFloat(), ((w.second - oy) * tileScale).toFloat())
                }

                // A selected public town is a regional centre, never the user's exact GPS position.
                publicTown?.let { town ->
                    val publicCentre = toScreen(GeoPoint(town.lat, town.lng))
                    drawCircle(Color(0xFF5F8FDA), radius = 12f, center = publicCentre, style = Stroke(width = 2f))
                }

                // Measurement polygon
                if (polygonPoints.isNotEmpty()) {
                    val screenPts = polygonPoints.map(::toScreen)
                    val polyColor = if (validation.isSelfIntersecting) Color(0xFFDC2626) else Color(0xFF00875A)
                    val path = Path().apply {
                        moveTo(screenPts.first().x, screenPts.first().y)
                        for (i in 1 until screenPts.size) lineTo(screenPts[i].x, screenPts[i].y)
                        if (screenPts.size >= 3) close()
                    }
                    if (screenPts.size >= 3) drawPath(path, color = polyColor.copy(alpha = 0.25f))
                    drawPath(path, color = polyColor, style = Stroke(width = 4f))
                    screenPts.forEach { pt ->
                        drawCircle(Color.White, radius = 10f, center = pt)
                        drawCircle(polyColor, radius = 6.5f, center = pt)
                    }
                }
            }

            // Top status badge
            Column(modifier = Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 10.dp, end = 72.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(c.surface.copy(alpha = 0.93f))
                        .border(1.dp, c.border, RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = buildString {
                            append(if (measureMode) "${polygonPoints.size} pts" else locationName.ifBlank { if (en) "No town selected" else "नगर नहीं चुना" })
                            append(" · z$zoom")
                            if (measureMode) accuracyM?.let { append(" · ±${it.roundToInt()}m") }
                        },
                        modifier = Modifier.testTag("farm_map_zoom_status"),
                        fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = c.text
                    )
                }
            }

            // Zoom, compass, GPS-corner controls
            Column(modifier = Modifier.align(Alignment.TopEnd).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MapCtrlBtn(Icons.Default.Explore, "North / Reset") { if (onlineActive) publicPanOffset = Offset.Zero else panOffset = Offset.Zero }
                MapCtrlBtn(Icons.Default.Add, "Zoom in") { changeMapZoom(onlineActive, 1) }
                MapCtrlBtn(Icons.Default.Remove, "Zoom out") { changeMapZoom(onlineActive, -1) }
                if (onlineActive && networkValidated) {
                    MapCtrlBtn(Icons.Default.Refresh, if (en) "Refresh public map" else "सार्वजनिक नक्शा रीफ़्रेश करें") {
                        if (!tileLoading) tileRetry++
                    }
                }
                if (measureMode) {
                    MapCtrlBtn(Icons.Default.AddLocationAlt, if (en) "Add local GPS corner" else "GPS से कोना जोड़ें") { requestLocalMeasurement("corner") }
                }
            }

            if (onlineActive) {
                val loaded = loadedTileCount
                Column(modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).background(c.surface, RoundedCornerShape(6.dp)).padding(5.dp)) {
                    Text(if (en) "© OpenStreetMap contributors" else "© OpenStreetMap contributors",
                        modifier = Modifier.clickable { IntentHelper.openUrl(context, "https://www.openstreetmap.org/copyright") },
                        color = c.text, fontSize = 11.sp)
                    if (loaded != tileRequests.size || loaded == 0) {
                        Text(
                            if (tileLoading) { if (en) "Loading map…" else "नक्शा लोड हो रहा है…" }
                            else if (!networkValidated) { if (en) "Offline · reconnect to load map" else "ऑफ़लाइन · नक्शे के लिए इंटरनेट जोड़ें" }
                            else if (loaded == 0) { if (en) "Online map unavailable · Tap to retry" else "ऑनलाइन नक्शा उपलब्ध नहीं · फिर कोशिश करें" }
                            else { if (en) "Map partly loaded · Tap to retry" else "नक्शा अधूरा · फिर कोशिश करें" },
                            modifier = Modifier.clickable(enabled = !tileLoading && networkValidated) { tileRetry++ },
                            color = c.textMuted, fontSize = 10.sp
                        )
                    }
                }
            } else Text(text = when {
                measureMode || localAnchor || polygonPoints.isNotEmpty() -> if (en) "Private field sketch · offline · not a survey" else "निजी खेत रेखाचित्र · ऑफ़लाइन · सर्वेक्षण नहीं"
                onlineOptIn && publicTown == null -> if (en) "Choose a public town for online map" else "ऑनलाइन नक्शे के लिए नगर चुनें"
                !onlineOptIn -> if (en) "Offline sketch · Enable online map above" else "ऑफ़लाइन रेखाचित्र · ऊपर ऑनलाइन नक्शा चुनें"
                else -> if (en) "Offline field sketch · not a survey" else "ऑफ़लाइन खेत रेखाचित्र · सर्वेक्षण नहीं"
            },
                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).background(c.surface, RoundedCornerShape(6.dp)).padding(5.dp),
                color = c.text, fontSize = 10.sp)
        }

        // Bottom control card
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (measureMode) {
                RaCard(padding = 12.dp) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${areaResult.bigha} ${if (en) "Bigha" else "बीघा"} · ${areaResult.acre} ${if (en) "Acre" else "एकड़"}", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = c.primary)
                            Text("${areaResult.hectare} ha · ${areaResult.sqm} m² · ${if (en) "Perimeter" else "परिमाप"}: ${areaResult.perimeterM} m", fontSize = 11.sp, color = c.textMuted)
                            Text(if (walkRecordMode) (if (en) "GPS recording · visible screen only" else "GPS चालू · सिर्फ़ खुले पेज पर") else (if (en) "Record local GPS corners or import your boundary. Approximate, not a survey." else "स्थानीय GPS कोने रिकॉर्ड करें या सीमा आयात करें। माप अनुमानित है।"), color = c.textMuted, fontSize = 11.sp)
                            if (polygonPoints.isNotEmpty() && (!validation.isValid || validation.hasDuplicates)) {
                                Text(validation.message, fontSize = 11.sp, color = if (validation.isSelfIntersecting) c.error else c.warning, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Row {
                            IconButton(onClick = { if (walkRecordMode) walkRecordMode = false else requestLocalMeasurement("walk") }) {
                                Icon(
                                    Icons.Default.DirectionsWalk,
                                    contentDescription = if (walkRecordMode) "Stop foreground GPS" else "Record local corners while this screen is open",
                                    tint = if (walkRecordMode) c.primary else c.textMuted
                                )
                            }
                            IconButton(onClick = { if (polygonPoints.isNotEmpty()) polygonPoints = polygonPoints.dropLast(1) }, enabled = polygonPoints.isNotEmpty()) {
                                Icon(Icons.Default.Undo, contentDescription = "Undo", tint = c.text2)
                            }
                            IconButton(onClick = { polygonPoints = emptyList(); walkRecordMode = false }, enabled = polygonPoints.isNotEmpty()) {
                                Icon(Icons.Default.Clear, contentDescription = "Clear", tint = c.error)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(AgriData.BIGHA_PRESETS) { preset ->
                            FilterChipPill(preset.label, prefs.bighaType == preset.id, { vm.setBighaConfig(preset.id, prefs.customBighaSqm) })
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton(
                            text = if (en) "Save & Plot QR" else "सेव व Plot QR",
                            icon = Icons.Default.QrCode,
                            compact = true,
                            enabled = validation.isValid,
                            onClick = { showSaveDialog = true },
                            modifier = Modifier.weight(1f).testTag("save_plot_qr_button")
                        )
                        PrimaryButton(
                            text = if (en) "NPK Calc" else "खाद गणना",
                            icon = Icons.Default.Calculate,
                            variant = ButtonVariant.SOFT,
                            compact = true,
                            enabled = canUseMeasuredAreaForCalculator(validation, areaResult),
                            onClick = {
                                if (canUseMeasuredAreaForCalculator(validation, areaResult))
                                    onUseAreaInCalc(areaResult.sqm / 4046.8564)
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            } else {
                RaCard(padding = 10.dp) {
                    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            MapLegendDot(Color(0xFF00875A), if (en) "Field" else "खेत")
                        }
                        PrimaryButton(
                            text = if (pausedFieldDraft != null) { if (en) "Resume measure" else "माप जारी रखें" }
                                else { if (en) "Measure" else "नापें" },
                            icon = Icons.Default.Straighten,
                            compact = true,
                            onClick = { setMeasurementMode(true) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }

    // Visual Layers Sheet
    if (showLayersSheet) {
        ModalBottomSheet(onDismissRequest = { showLayersSheet = false }, containerColor = c.surface) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 540.dp),
                contentPadding = PaddingValues(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item { Text(if (en) "Map Layers & Data Sources" else "मैप लेयर्स व स्रोत", style = MaterialTheme.typography.titleMedium, color = c.text) }
                item {
                    val rows = MapStyleMode.entries.chunked(3)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        rows.forEach { rowModes ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                rowModes.forEach { m ->
                                    val selected = mapStyle == m
                                    Surface(
                                        onClick = { mapStyle = m },
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (selected) c.greenTint else c.surface2,
                                        border = androidx.compose.foundation.BorderStroke(if (selected) 2.dp else 1.dp, if (selected) c.primary else c.border),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(
                                                when (m) {
                                                    MapStyleMode.DARK -> Icons.Default.DarkMode
                                                    else -> Icons.Default.Map
                                                },
                                                contentDescription = null, tint = if (selected) c.primary else c.text2
                                            )
                                            Text(if (en) m.labelEn else m.labelHi, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = c.text)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                    Text(if (en) "Custom Regional Bigha (m²)" else "कस्टम बीघा मान (m²)", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = c.text)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = customBighaText,
                            onValueChange = { customBighaText = it },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = {
                            val sqm = customBighaText.toDoubleOrNull() ?: 2529.285
                            vm.setBighaConfig("custom", sqm)
                            vm.showToast(if (en) "Custom bigha saved" else "कस्टम बीघा सेव हुआ")
                        }) { Text(if (en) "Apply" else "लागू करें") }
                    }
                }
                item { Text(if (en) "Official Government & Satellite Portals" else "आधिकारिक सरकारी व उपग्रह पोर्टल", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = c.text) }
                items(AgriData.MAP_GOV_LINKS) { (title, sub, url) ->
                    RaCard(onClick = { IntentHelper.openUrl(context, url) }, padding = 10.dp) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = c.text)
                                Text(sub, fontSize = 11.sp, color = c.text2)
                            }
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open", tint = c.primary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    if (showRegionSheet) {
        ModalBottomSheet(onDismissRequest = { showRegionSheet = false }, containerColor = c.surface) {
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item { Text(if (en) "Manual District / Village" else "मैनुअल ज़िला / गाँव चुनें", style = MaterialTheme.typography.titleMedium, color = c.text) }
                item { Text(if (en) "District search works offline. Online basemap is optional, and a town forecast requires separate Open-Meteo consent. Field corners and search text stay on your phone." else "ज़िला खोज ऑफ़लाइन है। ऑनलाइन नक्शा वैकल्पिक है और मौसम के लिए अलग अनुमति है। खेत की सीमा और खोज का पाठ फ़ोन पर रहता है।", color = c.textMuted) }

                item {
                    SearchBar(value = searchQuery, onValueChange = { searchQuery = it },
                        placeholder = if (en) "Search offline districts…" else "ऑफ़लाइन ज़िला खोजें…",
                        onSubmit = { if (!measureMode && !localAnchor && polygonPoints.isEmpty() && vm.searchLocation(searchQuery)) {
                            panOffset = Offset.Zero; publicPanOffset = Offset.Zero; showRegionSheet = false
                        } })
                }
                savedWeatherTownId?.let(FarmForecastCatalog::indexOfPublicId)?.let(FarmForecastCatalog::at)?.let { savedTown ->
                    item {
                        TextButton(
                            enabled = !measureMode && !localAnchor && polygonPoints.isEmpty(),
                            modifier = Modifier.testTag("map_use_saved_weather_area"),
                            onClick = {
                                if (vm.selectSavedHostTown(savedTown.publicId)) {
                                    center = GeoPoint(savedTown.lat, savedTown.lng)
                                    panOffset = Offset.Zero; publicPanOffset = Offset.Zero; showRegionSheet = false
                                }
                            }) {
                            Icon(Icons.Default.Place, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(if (en) "Use saved weather area" else "सहेजा मौसम क्षेत्र इस्तेमाल करें")
                                Text(FarmForecastCatalog.label(savedTown, lang), fontSize = 11.sp, color = c.textMuted)
                            }
                        }
                    }
                }
                onOpenSharedWeather?.let { open ->
                    item {
                        TextButton(enabled = !measureMode && !localAnchor && polygonPoints.isEmpty(),
                            modifier = Modifier.testTag("map_set_shared_weather_area"),
                            onClick = { showRegionSheet = false; open() }) {
                            Text(if (en) "Set shared weather area in Weather" else "मौसम में साझा क्षेत्र सेट करें")
                        }
                    }
                }
                item {
                    TextButton(enabled = !measureMode && !localAnchor && polygonPoints.isEmpty(), onClick = {
                        showRegionSheet = false; publicPanOffset = Offset.Zero; onRequestGps()
                    }) {
                        Icon(Icons.Default.MyLocation, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (en) "Find another nearby public town" else "दूसरा निकटतम सार्वजनिक नगर खोजें")
                    }
                }
                items(if (searchQuery.trim().length >= 2) FarmForecastCatalog.matches(searchQuery, 80) else FarmForecastCatalog.places.sortedByDescending { it.population }.take(80), key = { it.publicId }) { preset ->
                    RaCard(onClick = {
                        if (measureMode || localAnchor || polygonPoints.isNotEmpty()) {
                            vm.showToast(if (en) "Finish private measurement before changing the public area." else "सार्वजनिक क्षेत्र बदलने से पहले निजी माप पूरा करें।")
                        } else {
                            vm.selectRegionPreset(preset)
                            panOffset = Offset.Zero; publicPanOffset = Offset.Zero
                            showRegionSheet = false
                        }
                    }, padding = 12.dp) {
                        Text(FarmForecastCatalog.label(preset, lang), fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, color = c.text)
                    }
                }
            }
        }
    }

    if (showGeoJsonDialog) {
        AlertDialog(
            onDismissRequest = { showGeoJsonDialog = false },
            containerColor = c.surface,
            title = { Text("GeoJSON Export / Import") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (en) "Paste valid Polygon GeoJSON to import, or copy your current boundary."
                        else "सीमा आयात करने के लिए मान्य Polygon GeoJSON पेस्ट करें या कॉपी करें।",
                        fontSize = 12.sp, color = c.text2
                    )
                    OutlinedTextField(
                        value = geoJsonInput,
                        onValueChange = { geoJsonInput = it },
                        minLines = 5, maxLines = 8,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val parsed = GeoMath.importGeoJsonPolygon(geoJsonInput)
                    if (parsed != null) {
                        savePlotName = parsed.first
                        if (parsed.second.isNotBlank()) savePlotCrop = parsed.second
                        polygonPoints = parsed.third
                        center = parsed.third.first()
                        localAnchor = true
                        measureMode = true
                        panOffset = Offset.Zero
                        vm.showToast(if (en) "GeoJSON boundary imported" else "GeoJSON सीमा आयात हुई")
                        showGeoJsonDialog = false
                    } else {
                        vm.showToast(if (en) "Invalid Polygon GeoJSON" else "अमान्य Polygon GeoJSON")
                    }
                }) { Text(if (en) "Import" else "आयात करें") }
            },
            dismissButton = {
                TextButton(onClick = {
                    if (geoJsonInput.isNotBlank()) {
                        clipboard.setText(AnnotatedString(geoJsonInput))
                        vm.showToast(if (en) "GeoJSON copied" else "GeoJSON कॉपी हुआ")
                    }
                    showGeoJsonDialog = false
                }) { Text(if (en) "Copy & Close" else "कॉपी करें") }
            }
        )
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { if (!savingPlot) showSaveDialog = false },
            containerColor = c.surface,
            title = { Text(if (en) "Save Farm Plot" else "खेत का नाम व विवरण") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = savePlotName, enabled = !savingPlot, onValueChange = { savePlotName = it }, label = { Text(if (en) "Plot Name" else "खेत का नाम") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = savePlotCrop, enabled = !savingPlot, onValueChange = { savePlotCrop = it }, label = { Text(if (en) "Crop (optional)" else "फ़सल (वैकल्पिक)") },
                        isError = normalizedMapCropForSave(savePlotCrop) == null, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = savePlotSowing, enabled = !savingPlot, onValueChange = { savePlotSowing = it }, label = { Text(if (en) "Sowing Date (YYYY-MM-DD)" else "बुवाई तिथि (वैकल्पिक)") },
                        isError = normalizedSowingDateForSave(savePlotSowing) == null,
                        supportingText = if (normalizedSowingDateForSave(savePlotSowing) == null) ({
                            Text(if (en) "Enter a valid date or leave blank" else "सही तिथि दें या खाली छोड़ें")
                        }) else null, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = savePlotNotes, enabled = !savingPlot, onValueChange = { savePlotNotes = it }, label = { Text(if (en) "Notes" else "नोट्स (वैकल्पिक)") }, modifier = Modifier.fillMaxWidth())
                    if (plotSaveFailed) Text(if (en) "Not saved. Retry." else "सेव नहीं हुआ। फिर कोशिश करें।", color = c.error)
                    Text("${areaResult.bigha} बीघा · ${areaResult.acre} एकड़ · ${areaResult.perimeterM} m", fontSize = 12.sp, color = c.primary, fontWeight = FontWeight.SemiBold)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (!savingPlot) {
                            val points = polygonPoints.toList(); val measured = areaResult
                            val name = savePlotName.trim(); val crop = savePlotCrop.trim()
                            val sowing = savePlotSowing; val notes = savePlotNotes
                            savingPlot = true; plotSaveFailed = false
                            saveScope.launch {
                                try {
                                    val code = vm.savePlotAndFarm(name, crop, sowing, notes, points, measured)
                                    if (code != null) {
                                        qrPlotCode = code; qrAreaSnapshot = measured; showSaveDialog = false
                                    } else plotSaveFailed = true
                                } finally { savingPlot = false }
                            }
                        }
                    },
                    enabled = !savingPlot && validation.isValid &&
                        normalizedMapCropForSave(savePlotCrop) != null && normalizedSowingDateForSave(savePlotSowing) != null,
                    colors = ButtonDefaults.buttonColors(containerColor = c.primary)
                ) { Text(if (savingPlot) { if (en) "Saving…" else "सेव हो रहा है…" } else if (en) "Save & Show QR" else "सेव करें") }
            },
            dismissButton = { TextButton(enabled = !savingPlot, onClick = { showSaveDialog = false }) { Text(if (en) "Cancel" else "रद्द करें") } }
        )
    }

    qrPlotCode?.let { code ->
        val snap = qrAreaSnapshot ?: areaResult
        val qrBitmap = remember(code) { QrCodeUtil.generateQrBitmap("RAMAGRO|$code|$savePlotCrop|${snap.bigha}bigha|${snap.acre}acre", 420) }
        AlertDialog(
            onDismissRequest = { qrPlotCode = null },
            containerColor = c.surface,
            title = { Text(if (en) "Plot QR Saved" else "Plot QR तैयार है") },
            text = {
                Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (qrBitmap != null) {
                        Image(qrBitmap.asImageBitmap(), contentDescription = "Plot QR Code", modifier = Modifier.size(180.dp).clip(RoundedCornerShape(10.dp)))
                    }
                    Text(code, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = c.primary)
                    Text("${snap.bigha} बीघा · ${snap.acre} एकड़ · परिमाप ${snap.perimeterM} m", fontSize = 12.5.sp, color = c.text2)
                }
            },
            confirmButton = { Button(onClick = { qrPlotCode = null }) { Text(if (en) "Done" else "ठीक है") } }
        )
    }
}

@Composable
private fun MapCtrlBtn(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    val c = AgroTheme.colors
    Surface(onClick = onClick, shape = CircleShape, color = c.surface.copy(alpha = 0.94f), shadowElevation = 2.dp, modifier = Modifier.size(48.dp)) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = desc, tint = c.text, modifier = Modifier.size(20.dp)) }
    }
}

@Composable
private fun MapLegendDot(color: Color, label: String) {
    val c = AgroTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(color))
        Text(label, fontSize = 11.sp, color = c.text2, fontWeight = FontWeight.Medium)
    }
}
