package com.ramagro.ai.ui.screens

import com.ramagro.ai.util.IntentHelper

import androidx.compose.ui.platform.LocalContext

import androidx.compose.runtime.saveable.rememberSaveable

import androidx.compose.material.icons.rounded.*

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ramagro.ai.ui.MainViewModel
import com.ramagro.ai.ui.components.*
import com.ramagro.ai.ui.theme.AgroTheme

@Composable
fun NotificationsScreen(vm: MainViewModel, lang: String, onBack: () -> Unit) {
    val c = AgroTheme.colors
    val en = lang == "en"
    val notifications by vm.notifications.collectAsState()
    val prefs by vm.prefs.collectAsState()
    val context = LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var delivery by remember { mutableStateOf(com.ramagro.ai.util.AlertNotifier.deliveryStatus(context)) }
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME)
                delivery = com.ramagro.ai.util.AlertNotifier.deliveryStatus(context)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    Column(modifier = Modifier.fillMaxSize().background(c.bg)) {
        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            AppHeader(
                title = if (en) "Notifications" else "सूचनाएँ व अलर्ट",
                onBack = onBack,
                right = {
                    if (notifications.any { !it.isRead }) {
                        TextButton(onClick = { vm.markAllNotificationsRead() }) {
                            Text(if (en) "Mark Read" else "पढ़ा मानें", color = c.primary, fontSize = 12.5.sp)
                        }
                    }
                }
            )
        }
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                RaCard {
                    Text(if (en) "On-device notices only" else "केवल स्थानीय सूचनाएँ", fontWeight = FontWeight.Bold, color = c.text)
                    Text(if (en) "This switch controls visible refresh notices only. Automatic town notices require separate opt-in in Weather. All notices are regional model estimates, not government warnings. Inbox entries do not prove Android delivered them." else "यह विकल्प केवल खुले पेज के रिफ्रेश पर सूचना देता है। स्वचालित नगर सूचना के लिए मौसम पेज पर अलग सहमति दें। सूचनाएँ क्षेत्रीय मॉडल अनुमान हैं, सरकारी चेतावनी नहीं। सूची में होने से Android वितरण सिद्ध नहीं होता।", color = c.textMuted, fontSize = 12.sp)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text(if (en) "Weather notice preference" else "मौसम सूचना विकल्प", modifier = Modifier.weight(1f), color = c.text)
                        Switch(checked = prefs.weatherAlert, onCheckedChange = { vm.toggleWeatherAlert() })
                    }
                    Text(when (delivery) {
                        com.ramagro.ai.FarmAlertDelivery.PermissionDenied -> if (en) "Android notification permission is denied" else "Android सूचना अनुमति नहीं मिली"
                        com.ramagro.ai.FarmAlertDelivery.AppDisabled -> if (en) "Android app notifications are off" else "Android ऐप सूचनाएँ बंद हैं"
                        com.ramagro.ai.FarmAlertDelivery.ChannelDisabled -> if (en) "Weather notification channel is off" else "मौसम सूचना चैनल बंद है"
                        com.ramagro.ai.FarmAlertDelivery.Ready -> if (en) "Android notification delivery is available (not guaranteed)" else "Android सूचना सुविधा उपलब्ध है (गारंटी नहीं)"
                        com.ramagro.ai.FarmAlertDelivery.Unavailable -> if (en) "Android notification status unavailable" else "Android सूचना स्थिति उपलब्ध नहीं"
                    }, style = MaterialTheme.typography.bodySmall, color = c.text2)
                    TextButton(onClick = {
                        runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)) }
                            .onFailure { vm.showToast(if (en) "Could not open Android notification settings" else "Android सूचना सेटिंग नहीं खुली") }
                    }) { Text(if (en) "Android notification settings" else "Android सूचना सेटिंग") }
                }
            }
            if (notifications.isEmpty()) {
                item {
                    EmptyState(
                        title = if (en) "No notifications" else "कोई सूचना नहीं",
                        icon = Icons.Default.NotificationsNone
                    )
                }
            } else {
                items(notifications, key = { it.id }) { n ->
                    RaCard(
                        containerColor = if (n.isRead) c.surface else c.greenTint,
                        borderColor = if (n.isRead) c.border else c.primary.copy(alpha = 0.25f)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                            Icon(
                                imageVector = when (n.type) {
                                    "weather" -> Icons.Default.WbSunny
                                    "alert" -> Icons.Default.Warning
                                    else -> Icons.Default.Notifications
                                },
                                contentDescription = null,
                                tint = c.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(n.title, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = c.text)
                                Spacer(Modifier.height(2.dp))
                                Text(n.body, fontSize = 12.5.sp, color = c.text2)
                                if (n.type.startsWith("weather")) {
                                    val receipt = when (n.type) {
                                        "weather_requested" -> if (en) "Android post requested · receipt unconfirmed" else "Android को भेजने का अनुरोध · प्राप्ति की पुष्टि नहीं"
                                        "weather_quiet" -> if (en) "Inbox only · quiet hours" else "केवल सूची · शांत समय"
                                        "weather_suppressed" -> if (en) "Inbox only · delivery blocked" else "केवल सूची · वितरण बंद"
                                        "weather_failed" -> if (en) "Inbox only · post failed" else "केवल सूची · भेजना विफल"
                                        "weather_pending", "weather_post_unknown" -> if (en) "Inbox · post status unknown" else "सूची · भेजने की स्थिति अज्ञात"
                                        else -> if (en) "Inbox · receipt unconfirmed" else "सूची · प्राप्ति की पुष्टि नहीं"
                                    }
                                    Text("$receipt · ${n.createdAt}", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun GlobalSearchScreen(
    vm: MainViewModel,
    lang: String,
    onBack: () -> Unit,
    onNavigate: (String) -> Unit
) {
    val c = AgroTheme.colors
    val en = lang == "en"
    var q by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val tools = remember(context, lang) {
        DirectoryChoices.read(context.getSharedPreferences("farm_directory", 0), lang).visible(en)
    }
    val hits = remember(q, tools) { tools.filter { it.matches(q) } }
    val cleaned = q.trim().lowercase()
    val showMarket = cleaned.isBlank() || listOf("mandi", "market", "enam", "e-nam", "मंडी", "बाज़ार", "बाजार").any { cleaned.contains(it) || it.contains(cleaned) }
    val showRajasthan = cleaned.isBlank() || listOf("dealer", "pacs", "rajasthan", "raj kisan", "केंद्र", "राज किसान", "राजस्थान", "डीलर").any { cleaned.contains(it) || it.contains(cleaned) }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            AppHeader(if (en) "Search farm tools" else "खेती के औज़ार खोजें", onBack = onBack)
        }
        Box(Modifier.padding(horizontal = 16.dp)) {
            SearchBar(q, { q = it.take(100) }, if (en) "Search local tools…" else "स्थानीय औज़ार खोजें…")
        }
        LazyColumn(Modifier.fillMaxSize().testTag("farm_search_results"),
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (q.isBlank()) {
                item {
                    FarmSectionHeading(if (en) "Useful tools" else "ज़रूरी औज़ार")
                    Text(if (en) "Search runs locally. No prices or dealer listings are invented." else "खोज फ़ोन पर होती है। नकली मंडी भाव या विक्रेता सूची नहीं दिखाई जाती।",
                        color = c.text2, style = MaterialTheme.typography.bodySmall)
                }
            }
            val shown = if (q.isBlank()) tools.filter { it.route in setOf("farms", "weather", "scanner", "calculator", "reports") } else hits
            if (shown.isEmpty() && !showMarket && !showRajasthan) item {
                EmptyState(if (en) "No matching tools" else "कोई औज़ार नहीं मिला", icon = Icons.Rounded.SearchOff)
            }
            items(shown, key = { it.route }) { tool ->
                FarmActionRow(tool.title(en), tool.detail(en), farmToolIcon(tool.route), { onNavigate(tool.route) },
                    Modifier.testTag("farm_search_${tool.route}"))
            }
            if (showMarket) item {
                FarmActionRow(if (en) "Official e-NAM market portal" else "आधिकारिक e-NAM मंडी पोर्टल",
                    if (en) "Open in browser to check current information" else "वर्तमान जानकारी ब्राउज़र में देखें",
                    Icons.Rounded.Storefront, { IntentHelper.openUrl(context, "https://enam.gov.in/dashboard/live_price") },
                    Modifier.testTag("farm_search_market_portal"), external = true)
            }
            if (showRajasthan) item {
                FarmActionRow(if (en) "Raj Kisan official portal" else "आधिकारिक राज किसान पोर्टल",
                    if (en) "Check Rajasthan agriculture services in browser" else "राजस्थान कृषि सेवाएँ ब्राउज़र में जाँचें",
                    Icons.Rounded.AccountBalance, { IntentHelper.openUrl(context, "https://rajkisan.rajasthan.gov.in") },
                    Modifier.testTag("farm_search_rajkisan_portal"), external = true)
            }
        }
    }
}

@Composable
fun AllServicesScreen(
    lang: String,
    onBack: () -> Unit,
    onNavigate: (String) -> Unit,
    onAskAi: (() -> Unit)? = null,
) {
    val c = AgroTheme.colors
    val en = lang == "en"
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("farm_directory", 0) }
    var choices by remember(prefs, lang) { mutableStateOf(DirectoryChoices.read(prefs, lang)) }
    var editing by remember { mutableStateOf(false) }
    val tools = choices.visible(en)
    if (editing) FarmDirectoryEditor(en, choices, { editing = false }) {
        it.save(prefs, lang)
        choices = it
        editing = false
    }
    Column(Modifier.fillMaxSize().background(c.bg)) {
        Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            AppHeader(if (en) "Farm tools" else "खेती के औज़ार", onBack = onBack)
        }
        LazyColumn(Modifier.fillMaxSize().testTag("farm_tools_directory"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item("search") {
                FarmActionRow(if (en) "Find a tool" else "औज़ार खोजें",
                    if (en) "Search local tools in English or Hindi" else "हिन्दी या अंग्रेज़ी में खोजें",
                    Icons.Rounded.Search, { onNavigate("search") }, Modifier.testTag("farm_open_search"))
            }
            if (onAskAi != null) item("ask_ai") {
                FarmActionRow(if (en) "Ask in Ram Agro AI" else "Ram Agro AI में पूछें",
                    if (en) "Ask a question; attach context only if needed" else "सवाल पूछें; ज़रूरत पर सारांश जोड़ें",
                    Icons.Rounded.Chat, onAskAi, Modifier.testTag("farm_ask_ai"))
            }
            item("edit_directory") {
                FarmActionRow(if (en) "Tool dashboard" else "औज़ार डैशबोर्ड",
                    if (en) "Edit tool names and visibility" else "औज़ारों के नाम और सूची बदलें",
                    Icons.Rounded.Settings, { editing = true }, Modifier.testTag("farm_directory_settings"))
            }
            FarmToolGroup.entries.forEach { group ->
                if (group != FarmToolGroup.GUIDES && tools.none { it.group == group }) return@forEach
                item("header_${group.name}") { FarmSectionHeading(group.label(en)) }
                items(tools.filter { it.group == group }, key = { it.route }) { tool ->
                    FarmActionRow(tool.title(en), tool.detail(en), farmToolIcon(tool.route), { onNavigate(tool.route) },
                        Modifier.testTag("farm_open_${tool.route}"))
                }
                if (group == FarmToolGroup.GUIDES) item("official_market") {
                    FarmActionRow(if (en) "Official market portal" else "आधिकारिक मंडी पोर्टल",
                        if (en) "e-NAM · opens only when tapped" else "e-NAM · टैप पर खुलेगा",
                        Icons.Rounded.Storefront, { IntentHelper.openUrl(context, "https://enam.gov.in/dashboard/live_price") },
                        Modifier.testTag("farm_market_portal"), external = true)
                }
            }
        }
    }
}
