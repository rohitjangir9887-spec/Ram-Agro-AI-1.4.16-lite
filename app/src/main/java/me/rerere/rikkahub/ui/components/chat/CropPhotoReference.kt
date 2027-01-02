package me.rerere.rikkahub.ui.components.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.compose.rememberAsyncImagePainter
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.jvziyaoyao.scale.image.pager.ImagePager
import com.jvziyaoyao.scale.zoomable.pager.rememberZoomablePagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.ai.FarmPublicReference
import java.net.URLEncoder
import java.text.DateFormat
import java.util.Date
import java.util.Locale

// No user prose, locations, attachments or arbitrary search terms leave the chat.
private val cropNames = mapOf(
    "Triticum aestivum" to "wheat|गेहूँ|गेहूं",
    "Oryza sativa" to "rice|paddy|धान",
    "Zea mays" to "maize|मक्का|मकई",
    "Brassica juncea" to "Indian mustard|सरसों",
    "Cicer arietinum" to "chickpea|चना",
    "Solanum lycopersicum" to "tomato|टमाटर",
    "Solanum tuberosum" to "potato|आलू",
    "Allium cepa" to "onion|प्याज|प्याज़",
    "Gossypium hirsutum" to "cotton|कपास",
    "Cynodon dactylon" to "Bermuda grass|दूब|दुर्वा"
).mapValues { (name, terms) ->
    Regex("(?<![\\p{L}\\p{M}])(?:$name|$terms)(?![\\p{L}\\p{M}])", RegexOption.IGNORE_CASE)
}

internal fun pictureTopics(answer: String): List<String> =
    (cropNames.filterValues { it.containsMatchIn(answer) }.keys +
        FarmPublicReference.publicNamesInAnswer(answer)).toSet().sorted()

internal fun pictureTopic(answer: String): String? = pictureTopics(answer).singleOrNull()

@Composable
internal fun CropPhotoReference(answer: String) {
    val topics = remember(answer) { pictureTopics(answer.take(6000)) }
    if (topics.isEmpty()) return
    val hi = LocalConfiguration.current.locales[0].language == "hi" || answer.any { it in '\u0900'..'\u097f' }
    if (topics.size == 1) ConfirmedTaxonReference(topics.single(), hi)
    else {
        var selected by remember(answer) { mutableStateOf<String?>(null) }
        Column {
            Text(if (hi) "उत्तर में कई सार्वजनिक नाम हैं। तुलना के लिए एक नाम चुनें।"
                else "The answer mentions several public names. Choose one to compare.",
                style = MaterialTheme.typography.bodySmall)
            Text(if (hi) "यह पहचान या फ़ोटो की समानता का दावा नहीं है।"
                else "Not a verified identification or a visual similarity ranking.",
                style = MaterialTheme.typography.labelSmall)
            topics.take(4).forEach { name ->
                TextButton(onClick = { selected = name }) { Text(referenceLabel(name, hi)) }
            }
            if (topics.size > 4) Text(if (hi) "पहले चार वर्णानुक्रम वाले नाम दिखाए गए हैं।"
                else "Showing the first four names alphabetically.", style = MaterialTheme.typography.labelSmall)
            selected?.let { ConfirmedTaxonReference(it, hi) }
        }
    }
}

/** Local ML labels and OCR are not species IDs. This picker has no default or inferred taxon. */
@Composable
internal fun PublicTaxonReferencePicker(hi: Boolean) {
    val names = remember(hi) { FarmPublicReference.supportedNames().sortedBy { referenceLabel(it, hi) } }
    var expanded by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<String?>(null) }
    Column {
        Text(if (hi) "तुलना के लिए फ़ोटो" else "Reference photos for comparison",
            style = MaterialTheme.typography.titleSmall)
        Text(if (hi) "नाम पता हो तो चुनें। ये उदाहरण हैं, आपकी फ़ोटो की पहचान नहीं।"
            else "No verified species from general device labels. Choose a known scientific name if you have one.",
            style = MaterialTheme.typography.bodySmall)
        Box {
            TextButton(onClick = { expanded = true }, modifier = Modifier.testTag("reference_taxon_picker")) {
                Text(selected?.let { referenceLabel(it, hi) } ?: if (hi) "फसल या जीव चुनें" else "Choose crop or organism")
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false },
                modifier = Modifier.heightIn(max = 340.dp)) {
                names.forEach { name ->
                    DropdownMenuItem(text = { Text(referenceLabel(name, hi)) }, onClick = { selected = name; expanded = false })
                }
            }
        }
        selected?.let { ConfirmedTaxonReference(it, hi) }
    }
}

/** Explicit query after user sees the exact public name and data destination. */
@Composable
internal fun ConfirmedTaxonReference(
    name: String,
    hi: Boolean,
    lookup: suspend (String, Int) -> FarmPublicReference.Overview? = FarmPublicReference::lookupOverview,
) {
    if (FarmPublicReference.endpoint(name) == null) return
    key(name, hi) {
        val context = LocalContext.current
        var busy by remember { mutableStateOf(false) }
        var result by remember { mutableStateOf<FarmPublicReference.Overview?>(null) }
        val scope = rememberCoroutineScope()
        var selectedPhoto by remember { mutableStateOf<FarmPublicReference.LoadedPhoto?>(null) }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (hi) "सिर्फ़ सार्वजनिक नाम $name GBIF/Wikimedia से जाँचा जाएगा। आपकी फ़ोटो नहीं भेजी जाएगी।"
                else "Only the public name $name is checked with GBIF/Wikimedia. Your photo is not sent.",
                style = MaterialTheme.typography.bodySmall)
            TextButton(enabled = !busy, modifier = Modifier.testTag("public_reference_lookup"), onClick = {
                if (result != null) result = null else {
                    busy = true
                    scope.launch {
                        try { result = lookup(name,
                            me.rerere.rikkahub.service.scanner.SmartScanAdminPrefs.read(context).referenceLimit) }
                        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                        catch (_: Exception) { result = FarmPublicReference.Overview(name, null, emptyList()) }
                        finally { busy = false }
                    }
                }
            }) {
                Text(when {
                    busy -> if (hi) "संदर्भ खोज रहे हैं…" else "Finding references…"
                    result != null -> if (hi) "संदर्भ छिपाएँ" else "Hide references"
                    hi -> "संदर्भ फ़ोटो ऑनलाइन देखें"
                    else -> "Look up reference photos online"
                })
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            result?.let { overview ->
                ReferenceTaxonStatus(overview, hi)
                Text(if (hi) "नाम-आधारित संदर्भ फ़ोटो" else "Name-based reference photos",
                    style = MaterialTheme.typography.titleSmall)
                Text(if (hi) "ये वास्तविक सार्वजनिक फ़ोटो हैं; आपकी फ़ोटो से दृश्य समानता या निदान जाँचा नहीं गया।"
                    else "These are public photos, not image-embedding similarity matches or a diagnosis.",
                    style = MaterialTheme.typography.bodySmall)
                if (overview.photos.isEmpty()) {
                    Text(if (hi) "कोई सत्यापित, लाइसेंसयुक्त फ़ोटो नहीं मिली।" else "No verified licensed reference photos found.",
                        modifier = Modifier.testTag("public_reference_empty"))
                } else {
                    Text(if (hi) "${overview.photos.size} उपलब्ध फ़ोटो · स्वाइप करें" else "${overview.photos.size} available photos · swipe",
                        style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth().testTag("public_reference_carousel")) {
                        items(overview.photos, key = { it.photo.source }) { item ->
                            ReferencePhotoCard(item, hi) { selectedPhoto = item }
                        }
                    }
                }
            }
        }
        selectedPhoto?.let { item -> ReferencePhotoPreview(item, hi) { selectedPhoto = null } }
    }
}

@Composable
private fun ReferenceTaxonStatus(overview: FarmPublicReference.Overview, hi: Boolean) {
    val uri = LocalUriHandler.current
    val key = overview.key?.takeIf { it.matches(Regex("[0-9]{1,20}")) }
    Column {
        Text(overview.name, style = MaterialTheme.typography.titleMedium)
        Text(if (key != null) {
            if (hi) "GBIF में वैज्ञानिक नाम का रिकॉर्ड मिला; पहचान की पुष्टि नहीं।"
            else "Scientific name record found in GBIF; not a confirmed identification."
        } else {
            if (hi) "वैज्ञानिक नाम का रिकॉर्ड अभी सत्यापित नहीं हुआ।"
            else "Could not verify the scientific name record now."
        }, style = MaterialTheme.typography.bodySmall)
        if (overview.checkedAtMillis > 0) {
            val checked = remember(overview.checkedAtMillis, hi) {
                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, if (hi) Locale("hi", "IN") else Locale.getDefault())
                    .format(Date(overview.checkedAtMillis))
            }
            Text(if (hi) "संदर्भ जाँच: $checked" else "Reference lookup: $checked",
                style = MaterialTheme.typography.labelSmall)
        }
        if (key != null) TextButton(onClick = { runCatching { uri.openUri("https://www.gbif.org/species/$key") } }) {
            Text("GBIF")
        }
        val query = URLEncoder.encode("${overview.name} agricultural information", "UTF-8")
        TextButton(onClick = { runCatching { uri.openUri("https://www.google.com/search?q=$query&tbm=isch") } }) {
            Text(if (hi) "Google Images (ब्राउज़र)" else "Google Images (browser)")
        }
        Text(if (hi) "Google परिणाम ऐप के भीतर नहीं लाए गए।" else "Google results are not retrieved in the app.",
            style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun ReferencePhotoCard(item: FarmPublicReference.LoadedPhoto, hi: Boolean, onZoom: () -> Unit) {
    Card(Modifier.width(245.dp)) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val context = LocalContext.current
            var loadFailed by remember(item.photo.source) { mutableStateOf(false) }
            val request = remember(item, context) { ImageRequest.Builder(context).data(item.bytes)
                .memoryCachePolicy(CachePolicy.DISABLED).diskCachePolicy(CachePolicy.DISABLED).build() }
            if (loadFailed) Box(Modifier.fillMaxWidth().height(152.dp), contentAlignment = Alignment.Center) {
                Text(if (hi) "फ़ोटो उपलब्ध नहीं" else "Photo unavailable")
            } else AsyncImage(model = request, contentDescription = item.photo.title,
                contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().height(152.dp).clickable(onClick = onZoom),
                onError = { loadFailed = true })
            ReferenceAttribution(item.photo, hi)
            if (!loadFailed) TextButton(onClick = onZoom) { Text(if (hi) "बड़ा देखें" else "View / zoom") }
        }
    }
}

@Composable
private fun ReferenceAttribution(photo: FarmPublicReference.PublicPhoto, hi: Boolean) {
    val uri = LocalUriHandler.current
    Text(photo.title, style = MaterialTheme.typography.labelLarge)
    Text(photo.author + photo.credit?.let { " · $it" }.orEmpty(), style = MaterialTheme.typography.bodySmall)
    Text(photo.license, style = MaterialTheme.typography.labelSmall)
    TextButton(onClick = { runCatching { uri.openUri(photo.source) } }) {
        Text(if (hi) "Wikimedia Commons स्रोत" else "Wikimedia Commons source")
    }
    FarmPublicReference.licenseUrl(photo.license)?.let { license ->
        TextButton(onClick = { runCatching { uri.openUri(license) } }) { Text(if (hi) "लाइसेंस" else "License") }
    }
}

/** Existing zoomable pager renders only the bounded downloaded bytes, no second network call. */
@Composable
private fun ReferencePhotoPreview(item: FarmPublicReference.LoadedPhoto, hi: Boolean, close: () -> Unit) {
    val state = rememberZoomablePagerState { 1 }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                TextButton(onClick = close) { Text(if (hi) "बंद करें" else "Close") }
                ImagePager(modifier = Modifier.fillMaxWidth().weight(1f), pagerState = state, imageLoader = {
                    val context = LocalContext.current
                    val request = remember(item, context) { ImageRequest.Builder(context).data(item.bytes)
                        .memoryCachePolicy(CachePolicy.DISABLED).diskCachePolicy(CachePolicy.DISABLED).build() }
                    val painter = rememberAsyncImagePainter(request)
                    Pair(painter, painter.intrinsicSize)
                })
                Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                    ReferenceAttribution(item.photo, hi)
                }
            }
        }
    }
}
