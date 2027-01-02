package com.ramagro.ai.ui.screens

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.ramagro.ai.NaturalQuantity
import com.ramagro.ai.data.seed.NaturalFarmingData
import com.ramagro.ai.data.seed.NaturalKind
import com.ramagro.ai.data.seed.NaturalTopic
import com.ramagro.ai.data.seed.NaturalTopicDetails
import com.ramagro.ai.ui.MainViewModel
import com.ramagro.ai.ui.components.*
import com.ramagro.ai.ui.theme.AgroTheme
import com.ramagro.ai.util.IntentHelper
import java.util.Locale

@Composable
fun NaturalFarmingScreen(vm: MainViewModel, lang: String, onBack: () -> Unit,
    onAskAi: ((String, String?) -> Unit)? = null) {
    val c = AgroTheme.colors
    var pageLanguage by rememberSaveable(lang) { mutableStateOf(lang) }
    val en = pageLanguage == "en"
    val context = LocalContext.current
    val farms by vm.farms.collectAsState()
    fun t(hi: String, english: String) = if (en) english else hi
    var search by rememberSaveable { mutableStateOf("") }
    var area by rememberSaveable { mutableStateOf("") }
    var rate by rememberSaveable { mutableStateOf("") }
    var unit by rememberSaveable { mutableStateOf("L") }
    val quantity = NaturalQuantity.parse(area, rate, unit)
    val savedAcres = farms.takeIf { it.isNotEmpty() }?.sumOf { it.areaAcre }?.takeIf { it.isFinite() && it > 0 && it <= 100000 }
    val prefs = remember(context) { context.getSharedPreferences("natural_lessons_v1", Context.MODE_PRIVATE) }
    var edits by remember(prefs) { mutableStateOf(readLessons(prefs)) }
    var admin by remember { mutableStateOf(false) }
    val unlock = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        admin = it.resultCode == Activity.RESULT_OK
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { admin = false }
    if (admin) {
        NaturalDashboard(prefs, edits, en, { edits = it; search = "" }, { admin = false })
        return
    }
    var bookmarks by remember(prefs) { mutableStateOf(prefs.getStringSet("bookmarks", null).orEmpty().toSet()) }
    var savedOnly by rememberSaveable { mutableStateOf(false) }
    val visible = NaturalFarmingData.TOPICS.filter { edits[lessonKey(it, en)]?.hidden != true }
    val topics = visible.filter { !savedOnly || it.en in bookmarks }.filter { topic ->
        search.isBlank() || listOf(en, !en).any { language ->
            val lesson = edits[lessonKey(topic, language)] ?: LessonEdit.original(topic, language)
            !lesson.hidden && lesson.matches(search)
        }
    }
    var selectedTopic by rememberSaveable { mutableStateOf<String?>(null) }
    var calculatorOnly by rememberSaveable { mutableStateOf(false) }
    val selected = visible.firstOrNull { it.en == selectedTopic }
    BackHandler(enabled = selected != null || calculatorOnly) {
        if (calculatorOnly) calculatorOnly = false else selectedTopic = null
    }
    if (selected != null && !calculatorOnly) {
        NaturalTopicDetailScreen(selected, en, edits[lessonKey(selected, en)],
            bookmarked = selected.en in bookmarks,
            onBookmark = {
                bookmarks = if (selected.en in bookmarks) bookmarks - selected.en else bookmarks + selected.en
                prefs.edit().putStringSet("bookmarks", bookmarks).apply()
            },
            onBack = { selectedTopic = null },
            onCalculator = { calculatorOnly = true },
            onAskAi = onAskAi)
        return
    }
    Column(Modifier.fillMaxSize().background(c.bg)) {
        Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { AppHeader(title = if (calculatorOnly) t("मात्रा की गणना", "Quantity calculator") else t("प्राकृतिक खेती", "Natural farming"), onBack = { if (calculatorOnly) calculatorOnly = false else onBack() }) {
            if (!calculatorOnly) IconButton(onClick = {
                val guard = context.getSystemService(KeyguardManager::class.java)
                @Suppress("DEPRECATION")
                val intent = guard?.createConfirmDeviceCredentialIntent(t("एडमिन डैशबोर्ड", "Admin dashboard"), t("इस फ़ोन की पुष्टि करें", "Confirm device lock"))
                if (intent == null) Toast.makeText(context, t("पहले फ़ोन का स्क्रीन लॉक सेट करें", "Set a screen lock first"), Toast.LENGTH_LONG).show()
                else try { unlock.launch(intent) } catch (_: android.content.ActivityNotFoundException) {
                    Toast.makeText(context, t("स्क्रीन लॉक उपलब्ध नहीं है", "Screen lock unavailable"), Toast.LENGTH_LONG).show()
                }
            }, modifier = Modifier.testTag("natural_admin")) {
                Icon(Icons.Default.Settings, t("एडमिन डैशबोर्ड", "Admin dashboard"), tint = c.primary)
            }
        } }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!calculatorOnly) {
                item { RaCard(containerColor = c.greenTint) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Default.Spa, null, tint = c.primary, modifier = Modifier.size(42.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t("प्राकृतिक खेती सीखें", "Learn natural farming"), style = MaterialTheme.typography.titleLarge, color = c.text)
                            Text(t("${visible.size} विषय · प्रशिक्षण गाइड", "${visible.size} topics · Training guide"), color = c.text2)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChipPill("हिंदी", !en, { pageLanguage = "hi" }); FilterChipPill("English", en, { pageLanguage = "en" })
                    }
                    Text(t("स्थानीय परिस्थितियों के लिए मार्गदर्शन लें। ये प्रशिक्षण संदर्भ हैं, कोई प्रमाणित सार्वभौमिक खुराक या लाभ का वादा नहीं।", "Confirm practices for local conditions. These training references do not prescribe a universal dose or guarantee benefits."), fontSize = 12.sp, color = c.text2)
                    TextButton(onClick = { calculatorOnly = true }) {
                        Icon(Icons.Default.Calculate, null)
                        Spacer(Modifier.width(8.dp))
                        Text(t("मात्रा की गणना", "Quantity calculator"))
                    }
                } }
                item { SearchBar(value = search, onValueChange = { search = it }, placeholder = t("प्रशिक्षण विषय खोजें…", "Search training topics…")) }
                item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChipPill(t("सभी", "All"), !savedOnly, { savedOnly = false })
                    FilterChipPill(t("सहेजे गए", "Saved"), savedOnly, { savedOnly = true })
                } }
                items(topics, key = { it.en }) { topic ->
                    val edit = edits[lessonKey(topic, en)]
                    val icon = when (topic.kind) {
                        NaturalKind.LIQUID -> Icons.Default.WaterDrop
                        NaturalKind.SEED -> Icons.Default.Grass
                        NaturalKind.SOIL -> Icons.Default.Agriculture
                        NaturalKind.MULCH -> Icons.Default.Spa
                        NaturalKind.PEST -> Icons.Default.BugReport
                    }
                    RaCard(modifier = Modifier.testTag("natural_topic_${topic.en}"), onClick = { selectedTopic = topic.en }) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Surface(shape = RoundedCornerShape(14.dp), color = c.greenTint) {
                                Box(Modifier.size(54.dp), contentAlignment = Alignment.Center) { Icon(icon, null, tint = c.primary, modifier = Modifier.size(28.dp)) }
                            }
                            Column(Modifier.weight(1f)) {
                                Text(edit?.fields?.get(0) ?: t(topic.hi, topic.en), style = MaterialTheme.typography.titleMedium, color = c.text)
                                Text(edit?.fields?.get(1) ?: t(topic.detailHi, topic.detailEn), fontSize = 12.sp, color = c.text2)
                                if (edit != null) Text(t("स्थानीय संस्करण", "Local edition"), color = c.primary, fontSize = 12.sp)
                            }
                            Icon(Icons.Default.ChevronRight, t("विवरण", "Details"), tint = c.primary)
                        }
                    }
                }
                if (topics.isEmpty()) item {
                    Text(if (visible.isEmpty()) t("सभी विषय छिपे हैं। सेटिंग से दिखाएँ।", "All topics hidden. Restore in settings.") else if (savedOnly && search.isBlank()) t("विषय खोलकर बुकमार्क दबाएँ।", "Open a lesson and tap the bookmark.") else t("कोई मिलान नहीं", "No matching topic"), color = c.textMuted)
                }
                item { RaCard {
                    Text(t("प्रशिक्षण स्रोत", "Training resources"), color = c.text)
                    Spacer(Modifier.height(8.dp))
                    PrimaryButton(text = t("सरकारी प्राकृतिक खेती पोर्टल", "Government natural farming portal"), icon = Icons.AutoMirrored.Filled.OpenInNew, onClick = { IntentHelper.openUrl(context, NaturalFarmingData.PORTAL) })
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = { IntentHelper.openUrl(context, NaturalFarmingData.TRAINING_TOOLKIT) }) {
                        Text(t("NITI Aayog प्रशिक्षण गाइड", "NITI Aayog training toolkit"))
                    }
                } }
            }
            item { RaCard {
                Text(t("आपकी तय मात्रा का हिसाब", "Your chosen quantity calculator"), style = MaterialTheme.typography.titleMedium, color = c.text)
                Text(t("स्थानीय विशेषज्ञ से तय प्रति एकड़ दर लिखें। यह केवल गुणा है, खुराक की सिफारिश नहीं।", "Enter your locally confirmed per-acre rate. This is arithmetic, not a recommended dose."), fontSize = 12.sp, color = c.textMuted)
                if (savedAcres != null) TextButton(onClick = { area = String.format(Locale.US, "%.6f", savedAcres) }) {
                    Text(t("कुल सहेजा खेत क्षेत्रफल भरें", "Use total saved farm area"))
                }
                OutlinedTextField(area, { area = it }, label = { Text(t("क्षेत्रफल (एकड़)", "Area (acres)")) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth().testTag("natural_acres"))
                OutlinedTextField(rate, { rate = it }, label = { Text(t("आपकी दर प्रति एकड़", "Your rate per acre")) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth().testTag("natural_rate"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { FilterChipPill("L", unit == "L", { unit = "L" }); FilterChipPill("kg", unit == "kg", { unit = "kg" }) }
                Text(t("कुल मात्रा", "Calculated total") + ": " + (quantity?.total?.let { "${"%.2f".format(Locale.US,it)} $unit" } ?: "—"), color = c.text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("natural_total"))
                if (quantity == null && (area.isNotBlank() || rate.isNotBlank())) Text(t("मान्य क्षेत्रफल और दर लिखें।", "Enter a valid area and rate."), color = c.textMuted)
                if (onAskAi != null) TextButton(onClick = {
                    quantity?.let { value -> onAskAi(t("मेरी चुनी दर की गणना समझाएँ; खुराक निर्धारित न करें।", "Explain the math for my chosen rate; do not prescribe a dose."), value.summary()) }
                }, enabled = quantity != null) { Text(t("गणना की समीक्षा AI से", "Review calculation with AI")) }
            } }
        }
    }
}


/** Offline training details; opening this page never fetches images or sends an AI request. */
@Composable
internal fun NaturalTopicDetailScreen(
    topic: NaturalTopic, en: Boolean, edit: LessonEdit?, bookmarked: Boolean, onBookmark: () -> Unit, onBack: () -> Unit, onCalculator: () -> Unit,
    onAskAi: ((String, String?) -> Unit)?,
) {
    val c = AgroTheme.colors
    val context = LocalContext.current
    fun t(hi: String, english: String) = if (en) english else hi
    val detail = NaturalTopicDetails.forTopic(topic)
    Column(Modifier.fillMaxSize().background(c.bg).testTag("natural_topic_detail")) {
        Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            AppHeader(title = edit?.fields?.get(0) ?: t(topic.hi, topic.en), onBack = onBack) {
                IconButton(onClick = onBookmark) {
                    Icon(if (bookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                        if (bookmarked) t("सहेजे से हटाएँ", "Remove bookmark") else t("विषय सहेजें", "Bookmark lesson"), tint = c.primary)
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                RaCard(containerColor = c.greenTint) {
                    Text(edit?.fields?.get(0) ?: t(topic.hi, topic.en), style = MaterialTheme.typography.headlineSmall, color = c.text)
                    Text(edit?.fields?.get(1) ?: t(topic.detailHi, topic.detailEn), color = c.text2)
                    if (edit != null) Text(t("इस फ़ोन पर बदला पाठ। मूल विषय · ${topic.hi}", "Edited on this phone · Original topic: ${topic.en}"), color = c.primary)
                    Text(t("प्रशिक्षण संदर्भ • स्थानीय विशेषज्ञ से पुष्टि करें", "Training reference • confirm locally"), color = c.primary, fontSize = 12.sp)
                }
            }
            item { RaCard {
                val photo = topic.photo
                if (photo == null) {
                    Text(t("इस विषय की असली प्रशिक्षण फ़ोटो आधिकारिक गाइड में देखें। ऐप में पुनर्प्रयोग की अनुमति सत्यापित नहीं है।",
                        "See the actual training photo in the official guide. In-app reuse permission is not verified."),
                        fontSize = 12.sp, color = c.textMuted)
                    if (topic.manualFigures.isNotEmpty()) {
                        Text(t("NITI Aayog · फरवरी 2026 प्रशिक्षण गाइड · ब्राउज़र लिंक", "NITI Aayog · February 2026 training guide · browser links"),
                            fontSize = 12.sp, color = c.textMuted)
                        topic.manualFigures.forEach { figure ->
                            TextButton(onClick = { IntentHelper.openUrl(context, figure.url) },
                                modifier = Modifier.fillMaxWidth().testTag("natural_manual_figure_${figure.pdfPage}")) {
                                Text(t("फ़ोटो देखें: ${figure.titleHi}", "View photo: ${figure.titleEn}"))
                            }
                        }
                    }
                } else {
                    // Intentionally not saveable: never fetch a remote photo merely by opening/restoring the page.
                    var showPhoto by remember(topic.en) { mutableStateOf(false) }
                    var photoFailed by remember(topic.en) { mutableStateOf(false) }
                    Text(t(photo.titleHi, photo.titleEn), color = c.text2, fontSize = 12.sp)
                    Text("${photo.author} · ${photo.license} · Wikimedia Commons",
                        color = c.textMuted, fontSize = 12.sp)
                    OutlinedButton(onClick = { showPhoto = !showPhoto; photoFailed = false }) {
                        Text(if (showPhoto) t("फ़ोटो छिपाएँ", "Hide photo")
                            else t("संदर्भ फ़ोटो देखें (इंटरनेट)", "View reference photo (internet)"))
                    }
                    if (showPhoto) {
                        AsyncImage(model = photo.image, contentDescription = t(photo.titleHi, photo.titleEn),
                            modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp),
                            contentScale = ContentScale.Fit, onError = { photoFailed = true })
                        if (photoFailed) Text(t("फ़ोटो लोड नहीं हुई। मूल स्रोत खोलें।",
                            "Photo could not load. Open its source."), color = c.textMuted, fontSize = 12.sp)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { IntentHelper.openUrl(context, photo.source) }, modifier = Modifier.weight(1f)) {
                            Text(t("मूल फ़ोटो", "Original photo"))
                        }
                        TextButton(onClick = { IntentHelper.openUrl(context, photo.licenseUrl) }, modifier = Modifier.weight(1f)) {
                            Text(t("लाइसेंस", "License"))
                        }
                    }
                }
            } }
            items(detail.sections.size) { index ->
                val section = detail.sections[index]
                RaCard {
                    Text(t(section.titleHi, section.titleEn), color = c.primary, style = MaterialTheme.typography.titleMedium)
                    val original = t(section.textHi, section.textEn)
                    val body = edit?.fields?.get(index + 2) ?: original
                    Text(body, color = c.text, style = MaterialTheme.typography.bodyMedium)
                    if (index == detail.sections.lastIndex && body != original) {
                        Text(t("मूल सावधानी", "Original caution"), color = c.primary)
                        Text(original, color = c.text)
                    }
                }
            }
            item { RaCard {
                Text(t("मूल प्रशिक्षण स्रोत", "Original training source"), color = c.text, style = MaterialTheme.typography.titleMedium)
                OutlinedButton(onClick = { IntentHelper.openUrl(context, detail.source) }, modifier = Modifier.fillMaxWidth()) {
                    Text(t("विधि और विवरण देखें", "Read method and details"))
                }
                TextButton(onClick = { IntentHelper.openUrl(context, topic.source) }) {
                    Text(t("ICAR प्रशिक्षण", "ICAR training"))
                }
            } }
            item {
                OutlinedButton(onClick = onCalculator, modifier = Modifier.fillMaxWidth().testTag("natural_detail_calculator")) {
                    Text(t("आपकी चुनी मात्रा की गणना", "Calculate your chosen quantity"))
                }
                if (onAskAi != null) PrimaryButton(
                    text = t("मेरी फसल के लिए AI से पूछें", "Ask AI for my crop"),
                    icon = Icons.Default.Spa,
                    onClick = { onAskAi(topic.question(en), null) }
                )
                Text(t("सवाल पहले समीक्षा के लिए खुलेगा। कोई फोटो या खेत की जानकारी अपने आप नहीं भेजी जाएगी।",
                    "Review the question before sending. No photo or farm data is sent automatically."),
                    color = c.textMuted, fontSize = 12.sp)
            }
        }
    }
}
