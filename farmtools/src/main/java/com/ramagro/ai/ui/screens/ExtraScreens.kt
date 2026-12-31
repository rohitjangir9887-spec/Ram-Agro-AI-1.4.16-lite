package com.ramagro.ai.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZoneId
import coil3.compose.AsyncImage
import com.ramagro.ai.R
import com.ramagro.ai.data.model.AgriArticle
import com.ramagro.ai.data.model.ThemeMode
import com.ramagro.ai.ui.MainViewModel
import com.ramagro.ai.ui.components.*
import com.ramagro.ai.ui.theme.AgroTheme
import com.ramagro.ai.util.IntentHelper

@Composable
fun SchemesScreen(vm: MainViewModel, lang: String, onBack: () -> Unit, onAskAi: ((String) -> Unit)? = null) {
    val c = AgroTheme.colors
    val en = lang == "en"
    val context = LocalContext.current
    val prefs by vm.prefs.collectAsState()
    var filter by remember { mutableStateOf(SchemeApplicationFilter.ALL) }
    val hasVerified = vm.schemes.any {
        farmSchemeGuide(it.id, en)?.applicationStatus?.let { status ->
            status != SchemeApplicationStatus.CHECK_PORTAL
        } == true
    }
    val visible = vm.schemes.filter {
        !hasVerified || filter.accepts(farmSchemeGuide(it.id, en)?.applicationStatus ?: SchemeApplicationStatus.CHECK_PORTAL)
    }
    val zone = remember { ZoneId.of("Asia/Kolkata") }
    var today by remember { mutableStateOf(LocalDate.now(zone)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Recalculate age while visible, without any network request or change to the reviewed date.
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                today = LocalDate.now(zone)
                delay(3_600_000L)
            }
        }
    }
    Column(modifier = Modifier.fillMaxSize().background(c.bg)) {
        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            AppHeader(title = if (en) "Govt. Schemes" else "सरकारी कृषि योजनाएँ", onBack = onBack)
        }
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                RaCard {
                    Text(if (en) "Official scheme directory" else "आधिकारिक योजना सूची", fontWeight = FontWeight.Bold, color = c.text)
                    Text(if (en) "Saved reference list. A verified live feed for deadlines and availability is not available; automatic live updates are not supported. Open the official directory for current information. AGRO AI is an independent app, not an official government service, and does not send farmer records." else
                        "सहेजी संदर्भ सूची। अंतिम तिथि और उपलब्धता के लिए सत्यापित लाइव फ़ीड नहीं है; स्वतः लाइव अपडेट उपलब्ध नहीं हैं। ताज़ा जानकारी के लिए आधिकारिक सूची खोलें। AGRO AI स्वतंत्र ऐप है, सरकारी सेवा नहीं; किसान के रिकॉर्ड नहीं भेजता।", style = MaterialTheme.typography.bodySmall, color = c.text2)
                    PrimaryButton(text = if (en) "Latest agriculture schemes" else "ताज़ा कृषि योजनाएँ",
                        icon = Icons.Default.OpenInNew, variant = ButtonVariant.SOFT, compact = true,
                        onClick = { IntentHelper.openUrl(context, officialFarmSchemeCatalog(en)) })
                    TextButton(onClick = { IntentHelper.openUrl(context, officialRajasthanSchemeCatalog(en)) },
                        modifier = Modifier.fillMaxWidth().testTag("scheme_rajasthan_directory")) {
                        Text(if (en) "Rajasthan schemes · myScheme" else "राजस्थान की योजनाएँ · myScheme")
                    }
                    TextButton(onClick = { IntentHelper.openUrl(context, RAJ_KISAN_NEWS) },
                        modifier = Modifier.fillMaxWidth().testTag("scheme_rajasthan_news")) {
                        Text(if (en) "Raj Kisan · official news" else "राज किसान · आधिकारिक समाचार")
                    }
                    TextButton(onClick = { IntentHelper.openUrl(context, RAJ_KISAN_APPLICATION_STATUS) },
                        modifier = Modifier.fillMaxWidth().testTag("scheme_rajasthan_application_status")) {
                        Text(if (en) "Raj Kisan · check my application" else "राज किसान · अपना आवेदन देखें")
                    }
                    Text(if (en) "Dates and eligibility can vary by scheme, district and season. Enter personal details only on the official portal. These links open in your browser." else
                        "आवेदन तिथियाँ और पात्रता योजना, जिला और मौसम के अनुसार बदल सकती हैं। निजी जानकारी केवल आधिकारिक पोर्टल पर भरें। ये लिंक ब्राउज़र में खुलते हैं।",
                        style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                }
            }
            if (hasVerified) item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(SchemeApplicationFilter.entries) { option ->
                        FilterChip(selected = filter == option, onClick = { filter = option }, label = { Text(option.label(en)) })
                    }
                }
            }
            if (visible.isEmpty()) item {
                RaCard {
                    Text(if (en) "No application windows of this type have been verified in the reference list. Check the official portal for current availability." else
                        "इस प्रकार की आवेदन अवधि संदर्भ सूची में सत्यापित नहीं है। वर्तमान उपलब्धता आधिकारिक पोर्टल पर जाँचें।", color = c.text2, style = MaterialTheme.typography.bodyMedium)
                }
            }
            items(visible, key = { it.id }) { s ->
                val saved = prefs.savedSchemes.contains(s.id)
                val guide = farmSchemeGuide(s.id, en)
                RaCard {
                    // Category icon, not an official photo. No unlicensed photo is bundled.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            val status = guide?.applicationStatus ?: SchemeApplicationStatus.CHECK_PORTAL
                            StatusBadge(status.label(en), when (status) {
                                SchemeApplicationStatus.OPEN_VERIFIED -> BadgeTone.SUCCESS
                                SchemeApplicationStatus.CLOSED_VERIFIED -> BadgeTone.WARNING
                                SchemeApplicationStatus.CHECK_PORTAL -> BadgeTone.NEUTRAL
                            })
                            Spacer(Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(when (s.id) { "s1", "s3" -> Icons.Default.AccountBalance; "s2" -> Icons.Default.Agriculture; "s4" -> Icons.Default.Eco; else -> Icons.Default.Grass },
                                    contentDescription = null, tint = c.primary, modifier = Modifier.size(24.dp))
                                Text(guide?.title ?: s.name, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = c.text)
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(if (en) "What it is" else "योजना क्या है", fontWeight = FontWeight.SemiBold, color = c.primary)
                            Text(guide?.purpose ?: s.benefit, fontSize = 14.sp, color = c.text)
                            Spacer(Modifier.height(6.dp))
                            Text(if (en) "What to check" else "क्या जाँचें", fontWeight = FontWeight.SemiBold, color = c.primary)
                            Text(guide?.check ?: s.desc, fontSize = 13.sp, color = c.text2)
                            guide?.let {
                                Spacer(Modifier.height(6.dp))
                                Text(if (en) "Application dates" else "आवेदन तिथियाँ", fontWeight = FontWeight.SemiBold, color = c.primary)
                                Text((if (en) "Start: " else "शुरू: ") + (it.applicationStart ?: if (en) "Not verified" else "सत्यापित नहीं"), color = c.text2, style = MaterialTheme.typography.bodySmall)
                                Text((if (en) "Last date: " else "अंतिम तिथि: ") + (it.applicationEnd ?: if (en) "Not verified" else "सत्यापित नहीं"), color = c.text2, style = MaterialTheme.typography.bodySmall)
                                Text((if (en) "Official source: " else "आधिकारिक स्रोत: ") + it.source, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                                val age = schemeReferenceAgeDays(it.referenceCheckedOn, today)
                                Text((if (en) "Reference checked: " else "संदर्भ जाँच: ") + it.referenceCheckedOn +
                                    (age?.let { days ->
                                        if (days == 0L) (if (en) " · today" else " · आज")
                                        else if (en) " · $days days ago" else " · $days दिन पहले"
                                    } ?: ""), style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                            }
                        }
                        IconButton(onClick = { vm.toggleSavedScheme(s.id) }) {
                            Icon(
                                if (saved) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                                contentDescription = "Save scheme",
                                tint = if (saved) c.primary else c.textMuted
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    PrimaryButton(
                        text = guide?.action ?: if (en) "Open Official Portal" else "आधिकारिक पोर्टल खोलें",
                        icon = Icons.Default.OpenInNew,
                        variant = ButtonVariant.SOFT,
                        compact = true,
                        onClick = { IntentHelper.openUrl(context, guide?.url ?: s.url) }
                    )
                    if (s.id == "s1") {
                        TextButton(onClick = { IntentHelper.openUrl(context, PM_KISAN_REGISTRATION) },
                            modifier = Modifier.fillMaxWidth().testTag("scheme_pmkisan_registration")) {
                            Text(if (en) "New farmer registration" else "नए किसान का पंजीकरण")
                        }
                    }
                    if (guide != null && onAskAi != null) {
                        TextButton(onClick = { onAskAi(if (en) "Explain ${guide.title} and official application steps." else "${guide.title} और आधिकारिक आवेदन प्रक्रिया समझाइए।") }, modifier = Modifier.fillMaxWidth().testTag("farm_scheme_ai_${s.id}")) {
                            Text(if (en) "Ask AI about this scheme" else "इस योजना के बारे में AI से पूछें")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ArticlesScreen(
    vm: MainViewModel,
    lang: String,
    initialArticleId: String?,
    onBack: () -> Unit
) {
    val c = AgroTheme.colors
    val en = lang == "en"
    val context = LocalContext.current
    val speakingId by vm.speakingId.collectAsState()
    var active by remember(initialArticleId) {
        mutableStateOf<AgriArticle?>(vm.articles.firstOrNull { it.id == initialArticleId })
    }

    Column(modifier = Modifier.fillMaxSize().background(c.bg)) {
        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            AppHeader(
                title = if (active != null) (if (en) "Article" else "कृषि लेख") else (if (en) "Offline learning articles" else "ऑफ़लाइन खेती के लेख"),
                onBack = {
                    if (active != null) active = null else onBack()
                }
            )
        }
        val current = active
        if (current != null) {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    RaCard {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusBadge(current.tag, BadgeTone.SUCCESS)
                            StatusBadge(current.readTime, BadgeTone.NEUTRAL)
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(current.title, style = MaterialTheme.typography.titleLarge, color = c.text)
                        Spacer(Modifier.height(10.dp))
                        Text(current.summary, fontSize = 14.5.sp, lineHeight = 22.sp, color = c.text2)
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val spId = "art_${current.id}"
                            AudioControls(
                                speaking = speakingId == spId,
                                onToggle = { vm.toggleSpeak(spId, "${current.title}. ${current.summary}") },
                                labelListen = if (en) "Listen" else "सुनें",
                                labelStop = if (en) "Stop" else "रोकें"
                            )
                            PrimaryButton(
                                text = "WhatsApp",
                                icon = Icons.Default.Share,
                                variant = ButtonVariant.OUTLINE,
                                compact = true,
                                onClick = { IntentHelper.shareWhatsApp(context, "${current.title}\n\n${current.summary}") },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(vm.articles, key = { it.id }) { a ->
                    RaCard(onClick = { active = a }) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusBadge(a.tag, BadgeTone.SUCCESS)
                            StatusBadge(a.readTime, BadgeTone.NEUTRAL)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(a.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = c.text)
                        Spacer(Modifier.height(4.dp))
                        Text(a.summary, fontSize = 12.5.sp, color = c.text2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
fun ProfileScreen(
    vm: MainViewModel,
    lang: String,
    onNavigate: (String) -> Unit,
    onBack: (() -> Unit)? = null,
    onAskAi: (() -> Unit)? = null,
) = FarmProfileContent(vm, lang, onNavigate, onBack, onAskAi)
