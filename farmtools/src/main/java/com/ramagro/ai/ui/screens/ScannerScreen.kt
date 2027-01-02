package com.ramagro.ai.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.ramagro.ai.data.seed.AgriData
import com.ramagro.ai.FarmHostSetup
import com.ramagro.ai.FarmPendingVisionDraft
import com.ramagro.ai.FarmPendingVisionStore
import com.ramagro.ai.FarmVisionSelection
import com.ramagro.ai.FarmPermissionAction
import com.ramagro.ai.farmPermissionAction
import com.ramagro.ai.markFarmPermissionAttempted
import com.ramagro.ai.farmPermissionRationale
import com.ramagro.ai.farmPermissionAttempted
import com.ramagro.ai.ui.components.*
import com.ramagro.ai.ui.theme.AgroTheme
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("UNUSED_PARAMETER") // Compatibility only: a saved chat key does not enable image diagnosis.
@Composable
fun ScannerScreen(
    lang: String,
    initialMode: String = "disease",
    initialImagePath: String = "",
    nimKeySet: Boolean,
    onClose: () -> Unit,
    onAnalyze: suspend (mode: String, crop: String, part: String, imagePath: String) -> Unit,
    onShowToast: (String) -> Unit,
    onOpenReports: (() -> Unit)? = null,
    onVisionDraft: ((File, String, FarmVisionSelection) -> Boolean)? = null,
    onResumeVisionDraft: ((FarmPendingVisionDraft) -> Boolean)? = null,
    permissionsInHostSettings: Boolean = false,
    publicAreaLabel: String = "",
    onQuestion: (() -> Unit)? = null,
    requireOriginalReportPhoto: Boolean = false,
) {
    val c = AgroTheme.colors
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val en = lang == "en"
    fun t(hi: String, english: String) = if (en) english else hi
    val guideModes = listOf(
        Triple("disease", t("रोग", "Disease"), Icons.Rounded.Eco),
        Triple("pest", t("कीट", "Pests"), Icons.Rounded.BugReport),
        Triple("nutrient", t("पोषण", "Nutrients"), Icons.Rounded.WaterDrop),
        Triple("weed", t("खरपतवार", "Weeds"), Icons.Rounded.Spa),
        Triple("plant", t("पौधा", "Plant"), Icons.Rounded.Search)
    )
    var mode by rememberSaveable(initialMode) { mutableStateOf(guideMode(initialMode)) }
    var crop by rememberSaveable { mutableStateOf(AgriData.SCAN_CROPS.first()) }
    var part by rememberSaveable { mutableStateOf("leaf") }
    var cropSelected by rememberSaveable { mutableStateOf(false) }
    var partSelected by rememberSaveable { mutableStateOf(false) }
    var modeSelected by rememberSaveable { mutableStateOf(false) }
    val pendingStore = remember(ctx) { FarmPendingVisionStore(ctx) }
    var pendingDraft by remember(ctx) { mutableStateOf(pendingStore.load()) }
    // Older routes could pass "sample"; never show it as this farmer's own photograph.
    var photo by rememberSaveable(initialImagePath) { mutableStateOf(initialImagePath.takeUnless { it == "sample" }.orEmpty()) }
    var review by rememberSaveable(initialImagePath) { mutableStateOf(initialImagePath.isNotBlank()) }
    var checked by rememberSaveable(mode, crop, part, photo, review) { mutableStateOf(false) }
    var showTips by rememberSaveable { mutableStateOf(false) }
    var useFront by rememberSaveable { mutableStateOf(false) }
    var hasCamera by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var asked by rememberSaveable { mutableStateOf(false) }
    var loadFailed by remember { mutableStateOf(false) }
    var bindAttempt by remember { mutableIntStateOf(0) }
    var capturing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var offlineExpanded by rememberSaveable { mutableStateOf(onVisionDraft == null) }
    var visionBusy by remember { mutableStateOf(false) }
    var visionDispatched by remember { mutableStateOf(false) }
    var visionError by remember { mutableStateOf(false) }
    // Picker mode is local UI intent, not authorization to send.
    var pendingAiGallery by rememberSaveable { mutableStateOf(false) }
    var ocrOnly by remember { mutableStateOf(false) }
    var transferFailed by rememberSaveable(photo) { mutableStateOf(false) }
    var bound by remember { mutableStateOf<Camera?>(null) }
    var capture by remember { mutableStateOf<ImageCapture?>(null) }
    var maySwitch by remember { mutableStateOf(false) }
    var torchOn by remember { mutableStateOf(false) }

    // Recheck grants on resume and never use a stale cached image after access is revoked.
    var previewRevision by remember { mutableIntStateOf(0) }
    val selectedPhotoModel = remember(photo, previewRevision, ctx) {
        com.ramagro.ai.resolveLocalFarmPhoto(ctx, photo)
    }
    var previewDecoded by remember(photo, previewRevision) { mutableStateOf(false) }
    var previewFailed by remember(photo, previewRevision) { mutableStateOf(false) }
    var previewReadable by remember(photo, previewRevision) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(photo, previewRevision, ctx) {
        if (photo.isNotBlank()) {
            val selected = photo
            previewReadable = withContext(Dispatchers.IO) { com.ramagro.ai.isReadableFarmPhoto(ctx, selected) }
        }
    }
    val unavailablePhoto = review && photo.isNotBlank() && (selectedPhotoModel == null || previewFailed || previewReadable == false)
    val availablePhoto = review && photo.isNotBlank() && selectedPhotoModel != null && previewReadable == true && previewDecoded && !previewFailed
    val showOfflineGuide = offlineExpanded || onVisionDraft == null || (review && photo.isBlank()) || unavailablePhoto

    fun sendSelectedPhoto(selected: String, ocr: Boolean) {
        val dispatch = onVisionDraft ?: return
        if (visionBusy || visionDispatched || !scope.isActive) return
        // Legacy pending online drafts do not block a new local scan.
        val selection = FarmVisionSelection(crop.takeIf { cropSelected }, part.takeIf { partSelected }, mode.takeIf { modeSelected }).validated()
        if (com.ramagro.ai.resolveLocalFarmPhoto(ctx, selected) == null) {
            visionError = true
            if (photo == selected) previewFailed = true
            return
        }
        // Only the explicit reviewed AI action reaches here.
        visionBusy = true; visionError = false
        scope.launch {
            var staged: File? = null
            try {
                val prepared = withContext(Dispatchers.IO) { com.ramagro.ai.prepareFarmVisionPhoto(ctx, selected) }
                staged = prepared
                val request = com.ramagro.ai.FarmVisionContract.visibleRequest(ocr, en, publicReference = false, selection = selection)
                if (dispatch(prepared, request, selection)) { staged = null; visionDispatched = true }
                else visionError = true
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                visionError = true
                if (staged == null && photo == selected) previewFailed = true
            }
            finally { staged?.delete(); visionBusy = false }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasCamera = it }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) {
        val aiReview = pendingAiGallery
        pendingAiGallery = false
        if (it != null) {
            photo = it.toString(); review = true
            // AI-labelled picker starts local analysis; ordinary gallery remains preview-only.
            if (aiReview && onVisionDraft != null) { offlineExpanded = false; sendSelectedPhoto(photo, ocrOnly) }
        }
    }
    fun choosePhoto(send: Boolean) {
        pendingAiGallery = send
        runCatching { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            .onFailure {
                pendingAiGallery = false
                onShowToast(t("गैलरी उपलब्ध नहीं", "Gallery unavailable"))
            }
    }
    DisposableEffect(owner, ctx) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                previewRevision++
                if (onResumeVisionDraft != null) pendingDraft = pendingStore.load()
                hasCamera = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val pending = pendingDraft
    if (pending != null && onResumeVisionDraft != null && onVisionDraft == null) {
        Column(Modifier.fillMaxSize().background(c.bg).verticalScroll(rememberScrollState())
            .navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FarmChromeButton(Icons.AutoMirrored.Rounded.ArrowBack, t("वापस", "Back"), onClose)
                Text(t("फ़सल स्कैनर", "Crop Scanner"), color = c.text, style = MaterialTheme.typography.titleLarge)
            }
            RaCard {
                Text(t("स्थानीय फ़ोटो ड्राफ्ट", "Saved local photo draft"), style = MaterialTheme.typography.titleMedium, color = c.text)
                Text(t("NVIDIA सेटअप के लिए सहेजी गई फ़ोटो। 24 घंटे तक उपलब्ध; अपने आप नहीं भेजी जाएगी।",
                    "Photo saved for NVIDIA setup. Available for up to 24 hours; it will not be sent automatically."), color = c.text2)
                PrimaryButton(text = t("फ़ोटो देखें और जारी रखें", "Review photo and continue"), icon = Icons.Rounded.PhotoLibrary,
                    modifier = Modifier.testTag("scanner_resume_pending_photo"),
                    onClick = { if (!onResumeVisionDraft(pending)) onShowToast(t("ड्राफ्ट नहीं खुला", "Could not open draft")) })
                TextButton(onClick = {
                    pendingStore.discard(pending); pendingDraft = pendingStore.load()
                }, modifier = Modifier.testTag("scanner_discard_pending_photo")) { Text(t("ड्राफ्ट हटाएँ और नई फ़ोटो लें", "Discard draft and take another photo")) }
            }
        }
        return
    }
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    Column(
        modifier = Modifier.fillMaxSize().background(c.bg).verticalScroll(scroll)
            .navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FarmChromeButton(Icons.AutoMirrored.Rounded.ArrowBack, t("वापस", "Back"), onClose,
                modifier = Modifier.testTag("scanner_back_button"))
            Text(t("फ़सल स्कैनर", "Crop Scanner"), color = c.text, style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f).semantics { heading() })
            if (onQuestion != null) FarmChromeButton(Icons.Rounded.Chat, t("बोलें या सवाल लिखें", "Speak or type a question"), onQuestion)
            FarmChromeButton(Icons.Rounded.HelpOutline, t("फ़ोटो लेने के सुझाव", "Photo tips"), { showTips = true })
        }

        if (pending != null && onResumeVisionDraft != null && onVisionDraft != null) {
            RaCard {
                Text(t("पहले की सहेजी हुई फ़ोटो", "Earlier saved photo"))
                TextButton(modifier = Modifier.testTag("scanner_resume_pending_photo"), onClick = { if (!onResumeVisionDraft(pending)) onShowToast(t("ड्राफ्ट नहीं खुला", "Could not open draft")) }) {
                    Text(t("पुरानी फ़ोटो की समीक्षा", "Review previous photo"))
                }
                TextButton(onClick = { pendingStore.discard(pending); pendingDraft = pendingStore.load() }) {
                    Text(t("पुरानी फ़ोटो हटाएँ", "Discard previous photo"))
                }
            }
        }

        // Automatic vision is the main scanner path. Manual categories belong only to the optional offline guide.
        if (showOfflineGuide) Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(t("क्या देख रहे हैं?", "What are you inspecting?"), style = MaterialTheme.typography.titleMedium, color = c.text)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                guideModes.forEach { (id, label, icon) ->
                    FilterChipPill(text = label, selected = id == mode, onClick = { mode = id; modeSelected = true },
                        icon = icon, modifier = Modifier.testTag("scanner_mode_$id"))
                }
            }
        }

        // One large live viewfinder. Below it all controls can scroll at large font sizes.
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val viewfinderHeight = scannerViewfinderHeight(maxWidth.value, density.fontScale).dp
            Box(Modifier.fillMaxWidth().height(viewfinderHeight)
                .clip(RoundedCornerShape(24.dp)).background(c.surface)
                .border(1.dp, c.border, RoundedCornerShape(24.dp))) {
            when {
                unavailablePhoto -> PreviewNotice(
                    t("फ़ोटो उपलब्ध नहीं", "Photo unavailable"),
                    t("फ़ोटो हट गई, खराब है या उसकी अनुमति समाप्त हो गई। दूसरी फ़ोटो चुनें या बिना फ़ोटो गाइड खोलें।",
                        "The photo was removed, is unreadable, or access expired. Choose another photo or use the offline guide.")
                )
                review && photo.isNotBlank() && previewReadable == null ->
                    PreviewNotice(t("फ़ोटो खुल रही है", "Loading photo"), "")
                review && photo.isNotBlank() -> {
                    val request = remember(selectedPhotoModel, previewRevision, ctx) {
                        ImageRequest.Builder(ctx).data(selectedPhotoModel)
                            .memoryCachePolicy(CachePolicy.DISABLED)
                            .diskCachePolicy(CachePolicy.DISABLED)
                            .networkCachePolicy(CachePolicy.DISABLED)
                            .build()
                    }
                    key(photo, previewRevision) {
                        AsyncImage(model = request, contentDescription = t("आपकी चुनी हुई फ़ोटो", "Your selected field photo"),
                            contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize(),
                            onSuccess = { previewDecoded = true },
                            onError = { previewDecoded = false; previewFailed = true })
                    }
                    if (!previewDecoded) PreviewNotice(t("फ़ोटो खुल रही है", "Loading photo"), "")
                }
                !review && hasCamera -> {
                    val view = remember(ctx) {
                        PreviewView(ctx).apply {
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                        }
                    }
                    AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
                    DisposableEffect(view, owner, useFront, bindAttempt) {
                        // Bind once per lens / lifecycle. A chip tap, caption or shutter state change must never rebind.
                        var alive = true
                        var provider: ProcessCameraProvider? = null
                        val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                        val cap = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                        val executor = ContextCompat.getMainExecutor(ctx)
                        loadFailed = false
                        val cameraFuture = runCatching { ProcessCameraProvider.getInstance(ctx) }.getOrNull()
                        if (cameraFuture == null) loadFailed = true
                        cameraFuture?.let { future ->
                            future.addListener({
                            if (alive) {
                                try {
                                    val p = future.get()
                                    provider = p
                                    val front = CameraSelector.DEFAULT_FRONT_CAMERA
                                    val back = CameraSelector.DEFAULT_BACK_CAMERA
                                    val hasFront = p.hasCamera(front)
                                    val hasBack = p.hasCamera(back)
                                    val lens = when {
                                        useFront && hasFront -> front
                                        hasBack -> back
                                        hasFront -> front
                                        else -> null
                                    }
                                    if (lens == null) loadFailed = true
                                    else {
                                        bound = p.bindToLifecycle(owner, lens, preview, cap)
                                        capture = cap; maySwitch = hasFront && hasBack
                                    }
                                } catch (_: Exception) { loadFailed = true }
                            }
                            }, executor)
                        }
                        onDispose {
                            alive = false
                            // Release only these use cases, never the host application's other camera use cases.
                            runCatching { provider?.unbind(preview, cap) }
                            bound = null; capture = null; maySwitch = false; torchOn = false
                        }
                    }
                    if (loadFailed) PreviewNotice(t("कैमरा उपलब्ध नहीं", "Camera unavailable"),
                        t("गैलरी से फ़ोटो चुनें या बिना फ़ोटो जारी रखें।", "Choose a photo or continue without one."))
                    else if (bound != null) {
                        ViewfinderCorners(Modifier.align(Alignment.Center).fillMaxSize(.64f), capturing)
                    } else PreviewNotice(t("कैमरा शुरू हो रहा है", "Starting camera"), "")
                }
                else -> PreviewNotice(
                    if (review) t("बिना फ़ोटो के गाइड", "Photo-free guide") else t("अपनी फ़सल को फ़्रेम में लाएँ", "Frame your crop"),
                    if (review) t("AI से फ़ोटो जाँचें या ऑफ़लाइन गाइड खोलें।", "Analyze with AI or open the offline guide.")
                    else t("कैमरा खोलें या गैलरी से एक फ़ोटो चुनें।", "Open the camera or choose a gallery photo.")
                )
            }
            Surface(color = if (availablePhoto || !review && bound != null) Color(0xD91A1A1A)
                else MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = if (availablePhoto || !review && bound != null) Color.White else c.text2,
                shape = RoundedCornerShape(50), modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
                border = BorderStroke(1.dp, c.border)) {
                Text(if (availablePhoto) t("आपकी फ़ोटो", "Your photo")
                    else if (unavailablePhoto) t("फ़ोटो उपलब्ध नहीं", "Photo unavailable")
                    else if (!review && hasCamera && bound != null) t("लाइव कैमरा", "Live camera")
                    else t("फ़ील्ड नोट", "Field note"),
                    style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        .then(if (unavailablePhoto) Modifier.testTag("scanner_unavailable_photo") else Modifier))
            }
            if (!review && bound != null) {
                Row(Modifier.align(Alignment.BottomEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val camera = bound
                    if (camera?.cameraInfo?.hasFlashUnit() == true) {
                        IconButton(onClick = {
                            val desired = !torchOn
                            val result = camera.cameraControl.enableTorch(desired)
                            result.addListener({
                                runCatching { result.get() }
                                    .onSuccess { if (bound === camera) torchOn = desired }
                                    .onFailure { onShowToast(t("फ़्लैश उपलब्ध नहीं है", "Flash unavailable")) }
                            }, ContextCompat.getMainExecutor(ctx))
                        }, modifier = Modifier.size(48.dp).background(Color(0xD9202020), CircleShape)) {
                            Icon(if (torchOn) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                                t("फ़्लैश चालू या बंद करें", "Toggle flash"), tint = if (torchOn) Color(0xFFFFD67B) else Color.White)
                        }
                    }
                    if (maySwitch) IconButton(onClick = { useFront = !useFront }, enabled = !capturing,
                        modifier = Modifier.size(48.dp).background(Color(0xD9202020), CircleShape)) {
                        Icon(Icons.Rounded.Cameraswitch, t("कैमरा बदलें", "Switch camera"), tint = Color.White)
                    }
                }
            }
            }
        }

        if (!review) {
            val aiPhoto = onVisionDraft != null && !offlineExpanded
            if (aiPhoto) DirectFarmVisionNotice(en, ocrOnly, !capturing && !visionBusy && !visionDispatched) { ocrOnly = it }
            ScannerActionPair {
                actionModifier ->
                PrimaryButton(text = if (aiPhoto) t("गैलरी से फ़ोटो चुनें", "Choose photo for AI") else t("गैलरी से चुनें", "Choose gallery photo"), icon = Icons.Rounded.PhotoLibrary,
                    variant = ButtonVariant.OUTLINE, enabled = !capturing && !visionBusy && !visionDispatched, modifier = actionModifier.testTag("scanner_gallery_button"), compact = true,
                    onClick = { choosePhoto(aiPhoto) })
                val actionLabel = when {
                    capturing -> t("सेव हो रहा है", "Saving photo")
                    !hasCamera && farmPermissionAction(false, permissionsInHostSettings,
                        attemptedThisVisit = asked || farmPermissionAttempted(ctx, "camera"),
                        canRequestAgain = farmPermissionRationale(ctx, Manifest.permission.CAMERA)) == FarmPermissionAction.OPEN_SETTINGS -> t("कैमरा सेटिंग", "Camera settings")
                    !hasCamera -> t("कैमरा खोलें", "Open camera")
                    loadFailed -> t("फिर कोशिश करें", "Retry camera")
                    else -> if (aiPhoto) t("AI जाँच के लिए फ़ोटो लें", "Take photo for AI") else t("फ़ोटो लें", "Take photo")
                }
                PrimaryButton(text = actionLabel, icon = if (aiPhoto) Icons.Rounded.CenterFocusStrong else Icons.Rounded.PhotoCamera,
                    compact = true,
                    enabled = !capturing && !visionBusy && !visionDispatched && (!hasCamera || loadFailed || capture != null),
                    modifier = actionModifier.testTag("scanner_capture_button"), onClick = {
                        when {
                            !hasCamera -> {
                                when (farmPermissionAction(false, permissionsInHostSettings,
                        attemptedThisVisit = asked || farmPermissionAttempted(ctx, "camera"),
                        canRequestAgain = farmPermissionRationale(ctx, Manifest.permission.CAMERA))) {
                                    FarmPermissionAction.OPEN_SETTINGS -> {
                                        if (!FarmHostSetup.openAppPermissionSettings(ctx))
                                            onShowToast(t("Android सेटिंग में कैमरे की अनुमति दें।", "Open camera permissions in Android Settings."))
                                    }
                                    FarmPermissionAction.REQUEST_RUNTIME -> {
                                        asked = true
                                        markFarmPermissionAttempted(ctx, "camera")
                                        runCatching { permission.launch(Manifest.permission.CAMERA) }.onFailure {
                                            onShowToast(t("कैमरे की अनुमति Android सेटिंग में देखें।", "Review camera permission in Android Settings."))
                                        }
                                    }
                                    FarmPermissionAction.USE_GRANTED -> Unit
                                }
                            }
                            loadFailed -> bindAttempt++
                            else -> {
                                val cap = capture ?: return@PrimaryButton
                                val reviewAfterCapture = aiPhoto
                                val result = runCatching {
                                    val dir = File(ctx.cacheDir, "farm-scan-staging").apply { mkdirs() }
                                    val file = File.createTempFile("field-", ".jpg", dir)
                                    capturing = true
                                    cap.takePicture(ImageCapture.OutputFileOptions.Builder(file).build(),
                                        ContextCompat.getMainExecutor(ctx), object : ImageCapture.OnImageSavedCallback {
                                            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                                if (!scope.isActive) { file.delete(); return }
                                                capturing = false
                                                photo = Uri.fromFile(file).toString(); review = true
                                                // A successful camera capture is also local-only.
                                                if (reviewAfterCapture && onVisionDraft != null) { offlineExpanded = false; sendSelectedPhoto(photo, ocrOnly) }
                                            }
                                            override fun onError(exception: ImageCaptureException) {
                                                file.delete(); capturing = false
                                                onShowToast(t("फ़ोटो नहीं ली गई। फिर कोशिश करें।", "Photo not taken. Please retry."))
                                            }
                                        })
                                }
                                result.onFailure { capturing = false; onShowToast(t("फ़ोटो सेव नहीं हुई", "Could not save photo")) }
                            }
                        }
                    })
            }
            if (onVisionDraft != null) TextButton(onClick = { offlineExpanded = !offlineExpanded },
                enabled = !capturing && !visionBusy && !visionDispatched) {
                Text(if (offlineExpanded) t("AI स्कैन पर लौटें", "Back to AI scan")
                    else t("केवल स्थानीय फ़ोटो / ऑफ़लाइन गाइड", "Local photo / offline guide"))
            }
            Surface(onClick = { photo = ""; review = true; offlineExpanded = true }, enabled = !capturing && !visionBusy && !visionDispatched,
                color = c.surface2, shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("scanner_no_photo")) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.MenuBook, null, tint = c.text2, modifier = Modifier.size(24.dp))
                    Text(t("बिना फ़ोटो के लक्षण गाइड खोलें", "Use the symptom guide without a photo"),
                        style = MaterialTheme.typography.titleMedium, color = c.text, modifier = Modifier.weight(1f))
                    Icon(Icons.Rounded.ChevronRight, null, tint = c.text2, modifier = Modifier.size(24.dp))
                }
            }
        } else {
            TextButton(onClick = { photo = ""; review = false; offlineExpanded = onVisionDraft == null }, enabled = !saving && !visionBusy && !visionDispatched) {
                Icon(Icons.Rounded.Replay, null); Spacer(Modifier.width(6.dp))
                Text(t("दूसरी फ़ोटो लें या चुनें", "Take or choose another photo"), color = c.primary)
            }
        }

        if (review && onVisionDraft != null && photo.isNotBlank()) {
            RaCard {
                Text(t("Automatic · NVIDIA", "Automatic · NVIDIA"), color = c.primary, style = MaterialTheme.typography.titleMedium)
                DirectFarmVisionNotice(en, ocrOnly, !saving && !visionBusy && !visionDispatched) { ocrOnly = it }
                if (!ocrOnly && !unavailablePhoto) {
                    Text(t("फ़सल और हिस्सा (वैकल्पिक)", "Crop and part (optional)"), style = MaterialTheme.typography.labelLarge, color = c.text)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChipPill(text = t("अपने आप पहचानें", "Identify automatically"), selected = !cropSelected,
                            onClick = { cropSelected = false })
                        AgriData.SCAN_CROPS.forEach { name ->
                            FilterChipPill(text = if (en) cropEnglish(name) else name, selected = cropSelected && crop == name,
                                onClick = { crop = name; cropSelected = true })
                        }
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChipPill(text = t("अपने आप पहचानें", "Identify automatically"), selected = !partSelected,
                            onClick = { partSelected = false })
                        listOf("leaf" to t("पत्ती", "Leaf"), "stem" to t("तना", "Stem"),
                            "fruit" to t("फल / बाली", "Fruit / ear"), "root" to t("जड़", "Root")).forEach { (id, label) ->
                            FilterChipPill(text = label, selected = partSelected && part == id,
                                onClick = { part = id; partSelected = true })
                        }
                    }
                    Text(t("चुने गए विकल्प फ़ोटो के संदर्भ में स्थानीय चैट में रखे जाएँगे।",
                        "Selected values stay in the local chat as photo context."),
                        style = MaterialTheme.typography.bodySmall, color = c.text2)
                }
                PrimaryButton(text = if (visionBusy) t("तैयार हो रहा है…", "Preparing…") else t("AI से जाँच करें", "Analyze with AI"),
                    icon = Icons.Rounded.Search, enabled = availablePhoto && !saving && !visionBusy && !visionDispatched,
                    modifier = Modifier.testTag("scanner_direct_ai_send"),
                    onClick = { sendSelectedPhoto(photo, ocrOnly) })
                ScannerImageShareAction(photo, availablePhoto, en, onShowToast)
                if (visionError) Text(t("स्थानीय जाँच शुरू नहीं हुई। फिर कोशिश करें।", "Could not start local analysis. Try again."),
                    color = c.error)
                if (!unavailablePhoto) TextButton(onClick = { offlineExpanded = !offlineExpanded }, enabled = !saving && !visionBusy && !visionDispatched) {
                    Text(if (offlineExpanded) t("ऑफ़लाइन गाइड छिपाएँ", "Hide offline guide") else t("ऑफ़लाइन गाइड (वैकल्पिक)", "Offline guide (optional)"))
                }
            }
        }
        if (showOfflineGuide) RaCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.MenuBook, null, tint = c.text2, modifier = Modifier.size(24.dp))
                Text(t("ऑफ़लाइन लक्षण गाइड", "Offline symptom guide"), style = MaterialTheme.typography.titleMedium,
                    color = c.text, modifier = Modifier.semantics { heading() })
            }
            Spacer(Modifier.height(6.dp))
            Text(t("यह आपकी चुनी फ़सल और हिस्से के आधार पर संदर्भ दिखाता है। फ़ोटो खेत की डायरी के लिए है, रोग की पहचान के लिए नहीं।",
                "The guide uses the crop and part you choose. A photo records what you saw; it is not analyzed for disease."),
                color = c.text2, style = MaterialTheme.typography.bodyMedium)

            if (review) {
                Text(if (publicAreaLabel.isBlank()) t("स्थान नहीं जोड़ेंगे।", "No location will be saved.")
                    else t("स्थानीय अवलोकन का सार्वजनिक नगर: $publicAreaLabel · AI को GPS नहीं भेजा जाएगा।",
                        "Local observation public town: $publicAreaLabel · no GPS sent to AI."),
                    style = MaterialTheme.typography.bodySmall, color = c.text2)
                Spacer(Modifier.height(14.dp))
                Text(t("फ़सल", "Crop"), color = c.text, style = MaterialTheme.typography.labelLarge)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AgriData.SCAN_CROPS.forEach { name ->
                        FilterChipPill(text = if (en) cropEnglish(name) else name, selected = crop == name, onClick = { crop = name; cropSelected = true })
                    }
                }
                Text(t("कौन सा हिस्सा?", "Which plant part?"), color = c.text, style = MaterialTheme.typography.labelLarge)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("leaf" to t("पत्ती", "Leaf"), "stem" to t("तना", "Stem"),
                        "fruit" to t("फल / बाली", "Fruit / ear"), "root" to t("जड़", "Root")).forEach { (id,label) ->
                        FilterChipPill(text = label, selected = part == id, onClick = { part = id; partSelected = true })
                    }
                }
                HorizontalDivider(color = c.divider)
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = checked, enabled = !saving,
                    role = Role.Checkbox, onValueChange = { checked = it }).testTag("scanner_confirm_symptoms"),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Checkbox(checked = checked, onCheckedChange = null)
                    Text(t("मैंने पौधे का हिस्सा और दिख रहे लक्षण देख लिए हैं।", "I have checked the plant part and visible symptoms."),
                        color = c.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                }
                if (requireOriginalReportPhoto && !(cropSelected && partSelected && modeSelected)) {
                    Text(t("रिपोर्ट से पहले फ़सल, हिस्सा और श्रेणी स्वयं चुनें।", "Choose the crop, plant part and category before saving this report."),
                        color = c.text2, style = MaterialTheme.typography.bodySmall)
                }
                if (unavailablePhoto) {
                    Text(t("यह फ़ोटो रिपोर्ट में नहीं रखी जाएगी।", "This unavailable photo will not be included in the report."),
                        color = c.error, style = MaterialTheme.typography.bodySmall)
                }
                if (transferFailed) {
                    Text(t("अवलोकन सेव नहीं हुआ। फिर कोशिश करें या फ़ोटो हटाएँ।",
                        "Could not save this observation. Retry, or remove the photo."),
                        color = c.error, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { photo = "" }) { Text(t("फ़ोटो हटाएँ", "Continue without photo")) }
                }
                Spacer(Modifier.height(8.dp))
                PrimaryButton(text = if (saving) t("सेव हो रहा है…", "Saving…")
                    else if (requireOriginalReportPhoto) t("स्थानीय रिपोर्ट सेव करें", "Save local report")
                    else t("लक्षण गाइड खोलें", "Open symptom guide"),
                    icon = Icons.Rounded.MenuBook, enabled = canOpenCropGuide(mode, crop, part, checked, saving) &&
                        (if (requireOriginalReportPhoto) availablePhoto && photo == initialImagePath && cropSelected && partSelected && modeSelected
                        else photo.isBlank() || availablePhoto || unavailablePhoto),
                    modifier = Modifier.testTag("scanner_analyze_button"), onClick = {
                        if (saving || (requireOriginalReportPhoto && (!availablePhoto || photo != initialImagePath || !cropSelected || !partSelected || !modeSelected))) return@PrimaryButton
                        val selectedMode = mode; val selectedCrop = crop; val selectedPart = part; val chosen = if (unavailablePhoto) "" else photo
                        saving = true; transferFailed = false
                        scope.launch {
                            try {
                                onAnalyze(selectedMode, selectedCrop, selectedPart, chosen)
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { transferFailed = true }
                            finally { saving = false }
                        }
                    })
            }
        }
        if (onOpenReports != null) RaCard(onClick = onOpenReports, containerColor = c.surface2) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.History, null, tint = c.text2, modifier = Modifier.size(24.dp))
                Text(t("खेत की पिछली रिपोर्ट", "Recent field reports"), modifier = Modifier.weight(1f), color = c.text, style = MaterialTheme.typography.titleMedium)
                Icon(Icons.Rounded.ChevronRight, null, tint = c.textMuted)
            }
        }
        Spacer(Modifier.height(8.dp))
    }
    if (showTips) ModalBottomSheet(onDismissRequest = { showTips = false }, containerColor = c.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(t("फ़ोटो लेने के सुझाव", "Field photo tips"), style = MaterialTheme.typography.titleLarge, color = c.text)
            TipRow(Icons.Rounded.WbSunny, t("पौधे को कुदरती रोशनी में रखें।", "Use daylight; avoid shadows on the plant."))
            TipRow(Icons.Rounded.CenterFocusStrong, t("प्रभावित हिस्से को पास से फ़्रेम करें।", "Frame the part you want to document, and hold steady."))
            TipRow(Icons.Rounded.MenuBook, t("गाइड संकेत समझाता है। पुष्टि के लिए स्थानीय कृषि विशेषज्ञ से बात करें।", "The guide describes signs. A local agricultural expert can help confirm the cause."))
            Spacer(Modifier.height(14.dp))
        }
    }
}

/** Fixed, bounded preview height on phones/tablets and room for enlarged labels. */
internal fun scannerViewfinderHeight(widthDp: Float, fontScale: Float): Float =
    (widthDp * 0.86f + ((fontScale - 1f).coerceIn(0f, 2f) * 48f)).coerceIn(236f, 420f)

internal fun stackScannerActions(widthDp: Float, fontScale: Float): Boolean =
    widthDp / fontScale.coerceAtLeast(1f) < 320f

@Composable
internal fun ScannerActionPair(content: @Composable (Modifier) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        if (stackScannerActions(maxWidth.value, density.fontScale)) {
            Column(Modifier.fillMaxWidth().testTag("scanner_action_stack"),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                content(Modifier.fillMaxWidth().heightIn(min = 56.dp))
            }
        } else {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).testTag("scanner_action_row"),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                content(Modifier.weight(1f).fillMaxHeight().heightIn(min = 56.dp))
            }
        }
    }
}

@Composable
private fun PreviewNotice(title: String, detail: String) {
    val c = AgroTheme.colors
    Column(Modifier.fillMaxSize().padding(top = 52.dp, bottom = 12.dp, start = 16.dp, end = 16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(60.dp).clip(CircleShape).background(c.surface2)
            .border(1.dp, c.border, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.CenterFocusStrong, null, tint = c.primary, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text(title, color = c.text, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
        if (detail.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(detail, color = c.text2, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun ViewfinderCorners(modifier: Modifier, capturing: Boolean) {
    // Animation follows the actual shutter state; never restarts or binds the camera.
    val color by animateColorAsState(if (capturing) Color(0xFF9DE38A) else Color.White,
        animationSpec = tween(160), label = "scannerCaptureCorners")
    Canvas(modifier) {
        val edge = 20.dp.toPx().coerceAtMost(minOf(size.width, size.height)/4)
        val thick = 2.dp.toPx()
        for (x in listOf(0f, size.width)) for (y in listOf(0f, size.height)) {
            val sx = if (x == 0f) 1 else -1; val sy = if (y == 0f) 1 else -1
            drawLine(color, Offset(x, y), Offset(x + sx*edge, y), thick, StrokeCap.Round)
            drawLine(color, Offset(x, y), Offset(x, y + sy*edge), thick, StrokeCap.Round)
        }
    }
}

@Composable
private fun TipRow(icon: ImageVector, label: String) {
    val c = AgroTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, tint = c.text2, modifier = Modifier.size(24.dp))
        Text(label, color = c.text2, style = MaterialTheme.typography.bodyMedium)
    }
}
