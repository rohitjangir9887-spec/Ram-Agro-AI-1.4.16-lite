package com.ramagro.ai.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.ramagro.ai.R
import com.ramagro.ai.data.local.FarmEntity
import com.ramagro.ai.data.model.WeatherData
import com.ramagro.ai.data.model.WeatherLoadStatus
import com.ramagro.ai.ui.components.*
import com.ramagro.ai.ui.theme.AgroTheme
import com.ramagro.ai.ui.theme.DevanagariFontFamily
import com.ramagro.ai.util.GeoMath
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private data class ServiceTile(
    val id: String,
    val hi: String,
    val en: String,
    val icon: ImageVector,
    val bg: Color,
    val fg: Color,
    val action: () -> Unit
)

@Composable
fun HomeScreen(
    lang: String,
    farmerName: String,
    locationName: String,
    weather: WeatherData,
    savedFarms: List<FarmEntity>,
    unreadCount: Int,
    nimKeySet: Boolean,
    speakingId: String?,
    onToggleLang: () -> Unit,
    onRefreshWeather: () -> Unit,
    onToggleSpeak: (String, String) -> Unit,
    onNavigate: (String) -> Unit,
    onOpenScanner: (String) -> Unit,
    onUploadPhoto: () -> Unit,
    onOpenMapMeasure: () -> Unit,
    onOpenMandi: () -> Unit,
    onOpenGpt: (String) -> Unit,
    onExit: () -> Unit = {},
    farmerAreaLabel: String? = null,
) {
    val c = AgroTheme.colors
    fun t(hi: String, en: String) = if (lang == "en") en else hi

    var wxTab by remember { mutableIntStateOf(0) }
    var wxExpanded by remember { mutableStateOf(false) }
    var aiQuery by remember { mutableStateOf("") }

    val totalAreaBigha = savedFarms.sumOf { it.areaBigha }
    val primaryFarm = savedFarms.firstOrNull()
    val daysSinceSowing = remember(primaryFarm?.sowingDate) {
        primaryFarm?.sowingDate?.takeIf { it.isNotBlank() }?.let { raw ->
            runCatching {
                val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(raw) ?: return@let null
                ((System.currentTimeMillis() - d.time) / 86_400_000L).toInt().coerceAtLeast(0)
            }.getOrNull()
        }
    }

    val displayLocation = displayFarmPlaceName(locationName, lang)
    val summary = GeoMath.buildHonestWeatherSummary(
        location = displayLocation,
        weather = weather,
        lang = lang
    )

    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val wxBg = when {
        hour >= 20 || hour < 5 -> c.wxNightBg
        weather.condition.contains("बारिश") || weather.condition.contains("Rain", true) -> c.wxRainBg
        weather.condition.contains("बादल") || weather.condition.contains("Cloud", true) || weather.condition.contains("कोहरा") -> c.wxCloudyBg
        (weather.temp ?: 0) >= 28 -> c.wxSunnyBg
        else -> c.wxClearBg
    }
    val wxFg = if (hour >= 20 || hour < 5) c.wxNightFg else c.text

    val services = listOf(
        ServiceTile("farms", "मेरे खेत और फसलें", "My Farms & Crops", Icons.Default.Agriculture, c.greenTint, c.primary) { onNavigate("farms") },
        ServiceTile("calc", "खाद गणना", "Fertilizer", Icons.Default.Calculate, c.yellowCard, c.warning) { onNavigate("calculator") },
        ServiceTile("grain", "दाना हिसाब", "Seed Calc", Icons.Default.Grass, c.greenTint, c.primary) { onNavigate("graincalc") },
        ServiceTile("weather", "मौसम", "Weather", Icons.Default.WbSunny, c.skyCard, c.info) { onNavigate("weather") },
        ServiceTile("mandi", "मंडी भाव", "Mandi", Icons.AutoMirrored.Filled.TrendingUp, c.greenTint, c.primary) { onOpenMandi() },
        ServiceTile("token", "खाद टोकन", "QR Token", Icons.Default.QrCode2, c.skyCard, c.info) { onNavigate("token") },
        ServiceTile("schemes", "योजनाएँ", "Schemes", Icons.Default.AccountBalance, c.yellowCard, c.warning) { onNavigate("schemes") }
    )

    val heroPainter = if (LocalInspectionMode.current) painterResource(R.drawable.farmer_mascot) else null
    val leafPainter = if (LocalInspectionMode.current) painterResource(R.drawable.scanner_leaf) else null

    LazyColumn(
        modifier = Modifier.testTag("farm_home_list")
            .fillMaxSize()
            .background(c.bg),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Compact Top App Bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    FarmChromeButton(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack,
                        t("चैट पर वापस", "Back to chat"), onExit, Modifier.testTag("farm_back_to_chat"))
                    Text(t("खेती", "Farm"), style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp),
                        color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { onNavigate("map") }, modifier = Modifier.testTag("home_map_button")) {
                        Icon(Icons.Default.Map, contentDescription = t("खेत नक्शा", "Offline field map"), tint = c.primary, modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = { onNavigate("search") }, modifier = Modifier.testTag("home_search_button")) {
                        Icon(Icons.Default.Search, contentDescription = t("खोजें", "Search"), tint = c.text, modifier = Modifier.size(20.dp))
                    }
                    Surface(
                        onClick = onToggleLang,
                        shape = RoundedCornerShape(999.dp),
                        color = c.greenTint,
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("home_lang_button")
                    ) {
                        Text(
                            text = if (lang == "en") "हिं" else "EN",
                            color = c.primary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                    IconButton(onClick = { onNavigate("notifications") }, modifier = Modifier.testTag("home_notif_button")) {
                        Box {
                            Icon(Icons.Default.Notifications, contentDescription = t("सूचनाएँ", "Notifications"), tint = c.text, modifier = Modifier.size(20.dp))
                            if (unreadCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .align(Alignment.TopEnd)
                                        .clip(CircleShape)
                                        .background(c.error)
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            RaCard(onClick = { onNavigate("services") }, modifier = Modifier.fillMaxWidth().testTag("farm_all_tools")) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Apps, contentDescription = null, tint = c.primary)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(t("सभी औज़ार", "All farm tools"), style = MaterialTheme.typography.titleMedium, color = c.text)
                        Text(t("खेत, मौसम, स्कैनर और डायरी", "Fields, weather, scanner and records"), color = c.textMuted, fontSize = 12.sp)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = c.text2)
                }
            }
        }

        // Matches the chat drawer greeting: quiet neutral chrome, real name and approved mascot.
        item {
            Box(
                modifier = Modifier.fillMaxWidth().heightIn(min = 132.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(c.surface)
                    .border(1.dp, c.border, RoundedCornerShape(24.dp))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(bottom = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = t("नमस्ते, ${farmerName.ifBlank { "किसान" }}", "Namaste, ${farmerName.ifBlank { "Farmer" }}"),
                            style = MaterialTheme.typography.titleLarge,
                            color = c.text,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Surface(
                                onClick = { onNavigate("weather") },
                                shape = RoundedCornerShape(999.dp),
                                color = c.surface2,
                                border = BorderStroke(1.dp, c.border)
                            ) {
                                Row(
                                    modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Default.LocationOn, contentDescription = null, tint = c.text2, modifier = Modifier.size(13.dp))
                                    Text(farmerAreaLabel ?: displayLocation, fontSize = 11.5.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Surface(
                                onClick = { onNavigate("natural") },
                                shape = RoundedCornerShape(999.dp),
                                color = c.surface2,
                                border = BorderStroke(1.dp, c.border)
                            ) {
                                Row(
                                    modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(Icons.Default.Spa, contentDescription = null, tint = c.success, modifier = Modifier.size(12.dp))
                                    Text(t("प्राकृतिक", "Natural"), color = c.text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                    AsyncImage(
                        model = R.drawable.farmer_mascot,
                        contentDescription = null,
                        placeholder = heroPainter,
                        error = heroPainter,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(104.dp)
                            .align(Alignment.Bottom)
                    )
                }
            }
        }

        // 3. Live Weather Dashboard Card
        item {
            RaCard(
                containerColor = wxBg,
                borderColor = c.border,
                cornerRadius = 16.dp,
                onClick = { onNavigate("weather") },
                modifier = Modifier.testTag("home_weather_card")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.LocationOn, contentDescription = null, tint = c.primary, modifier = Modifier.size(15.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(displayLocation, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = wxFg, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                when {
                                    weather.status == WeatherLoadStatus.LOADING -> t("मौसम लोड हो रहा है…", "Loading forecast…")
                                    weather.status == WeatherLoadStatus.ERROR -> t("अनुपलब्ध", "Unavailable")
                                    weather.status == WeatherLoadStatus.EMPTY -> t("नगर का मौसम लें", "Choose forecast")
                                    weather.isStale -> "${weather.source} · ${t("पुराना कैश", "Stale Cache")}"
                                    !weather.live -> "${weather.source} · ${t("सहेजा पूर्वानुमान", "Cached")}"
                                    else -> "${weather.source} · ${t("ताज़ा मॉडल", "Updated model")}"
                                },
                                fontSize = 10.5.sp,
                                color = wxFg.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = onRefreshWeather) {
                            Icon(Icons.Default.Refresh, contentDescription = t("रिफ़्रेश", "Refresh"), tint = wxFg, modifier = Modifier.size(16.dp))
                        }
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(c.surface.copy(alpha = 0.75f))
                            .padding(2.dp)
                    ) {
                        listOf(t("आज", "Today"), t("4 दिन", "4-Day")).forEachIndexed { i, lbl ->
                            val act = wxTab == i
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (act) c.primary else Color.Transparent)
                                    .clickable { wxTab = i }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(lbl, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = if (act) c.btnDarkFg else c.text)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        WeatherGlyph(weather.condition, size = 38.dp)
                        Column {
                            Text(weather.temp?.let { "$it°C" } ?: "—", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = wxFg)
                            Text(
                                "${weather.condition.ifBlank { t("डेटा लंबित", "Pending") }} · ${weather.feelsLike?.let { t("महसूस $it°", "Feels $it°") } ?: "—"}",
                                fontSize = 12.sp,
                                color = wxFg.copy(alpha = 0.85f)
                            )
                        }
                    }
                    StatusBadge(
                        text = when (weather.sprayOk) {
                            true -> t("स्प्रे अनुकूल*", "Spray OK*")
                            false -> t("हवा/बारिश सावधानी", "Wind/Rain Caution")
                            null -> t("अज्ञात", "Unknown")
                        },
                        tone = when (weather.sprayOk) {
                            true -> BadgeTone.SUCCESS
                            false -> BadgeTone.WARNING
                            null -> BadgeTone.NEUTRAL
                        }
                    )
                }

                Spacer(Modifier.height(10.dp))
                if (wxTab == 0) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        WeatherMetric(Icons.Default.WaterDrop, t("नमी", "Humidity"), weather.humidity?.let { "$it%" } ?: "—", wxFg)
                        WeatherMetric(Icons.Default.Air, t("हवा", "Wind"), weather.wind?.let { "$it km/h" } ?: "—", wxFg)
                        WeatherMetric(Icons.Default.Grass, t("मिट्टी*", "Soil*"), weather.soilMoisture?.let { "$it%" } ?: "—", wxFg)
                        WeatherMetric(Icons.Default.Umbrella, t("बारिश", "Rain"), weather.rainProb?.let { "$it%" } ?: t("अज्ञात", "N/A"), wxFg)
                    }
                } else {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        weather.forecast.take(4).forEach { d ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                                Text(d.day, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = wxFg)
                                Text("${d.max}°/${d.min}°", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = wxFg)
                                Text(d.rainProb?.let { "$it% ${t("बारिश", "rain")}" } ?: (d.rainMm?.let { "${it}mm" } ?: "—"), fontSize = 10.sp, color = wxFg.copy(alpha = 0.8f))
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = c.surface,
                    border = BorderStroke(1.dp, c.divider),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(t("खेती मौसम सारांश", "Farming Weather Summary"), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = c.text)
                            AudioControls(
                                speaking = speakingId == "home_wx",
                                onToggle = { onToggleSpeak("home_wx", summary) },
                                labelListen = t("सुनें", "Listen"),
                                labelStop = t("रोकें", "Stop")
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = summary.replace("\n", " "),
                            fontSize = 12.5.sp,
                            color = c.text2,
                            maxLines = if (wxExpanded) 8 else 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (wxExpanded) t("कम देखें", "Less") else t("विस्तार से देखें", "Read more"),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.primary,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clickable { wxExpanded = !wxExpanded }
                                    .padding(vertical = 4.dp, horizontal = 2.dp)
                            )
                            Text(
                                text = t("पूरा मौसम ›", "Full forecast ›"),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.text2,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clickable { onNavigate("weather") }
                                    .padding(vertical = 4.dp, horizontal = 2.dp)
                            )
                        }
                    }
                }
            }
        }

        // 4. One real combined farm/crop record destination.
        item {
            RaCard(containerColor = c.sageCard, onClick = { onNavigate("farms") }) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Icon(Icons.Default.Agriculture, contentDescription = null, tint = c.primary, modifier = Modifier.size(22.dp))
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = c.text2, modifier = Modifier.size(18.dp))
                }
                Text(t("मेरे खेत और फसलें", "My Farms & Crops"), style = MaterialTheme.typography.titleMedium, color = c.text)
                Text(if (savedFarms.isNotEmpty()) "${savedFarms.size} ${t("खेत", "farms")} · ${"%.2f".format(Locale.US, totalAreaBigha)} ${t("बीघा", "Bigha")}"
                    else t("खेत और फसल जोड़ें", "Add farms and crops"), fontSize = 12.sp, color = c.text2)
                primaryFarm?.let {
                    Text("${it.crop}${if (daysSinceSowing != null) " · $daysSinceSowing ${t("दिन", "days")}" else ""}",
                        fontSize = 12.sp, color = c.text2)
                }
                Text(t("नक्शा, बुवाई तिथि और डायरी", "Field map, sowing dates and diary"), fontSize = 12.sp, color = c.textMuted)
            }
        }

        // 5. Split Crop Scanner Card + 4 Mode Chips + Natural Farming Highlight
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RaCard(padding = 0.dp, cornerRadius = 16.dp) {
                    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                        AsyncImage(
                            model = R.drawable.scanner_leaf,
                            contentDescription = "Leaf scanner preview",
                            placeholder = leafPainter,
                            error = leafPainter,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .width(116.dp)
                                .fillMaxHeight()
                                .heightIn(min = 148.dp)
                                .background(c.mintCard)
                        )
                        Column(
                            modifier = Modifier.weight(1f).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column {
                                Text(t("फ़सल की जाँच", "Crop Scanner"), style = MaterialTheme.typography.titleMedium, color = c.text)
                                Text(t("पत्ती की फ़ोटो से लक्षण व सही मार्गदर्शन", "Identify symptoms with leaf photo"), fontSize = 12.sp, color = c.text2)
                            }
                            PrimaryButton(
                                text = t("कैमरा खोलें", "Open Camera"),
                                icon = Icons.Default.PhotoCamera,
                                variant = ButtonVariant.DARK,
                                compact = true,
                                onClick = { onOpenScanner("disease") },
                                modifier = Modifier.testTag("home_open_scanner_button")
                            )
                            PrimaryButton(
                                text = t("गैलरी से चुनें", "Upload Photo"),
                                icon = Icons.Default.Upload,
                                variant = ButtonVariant.OUTLINE,
                                compact = true,
                                onClick = onUploadPhoto,
                                modifier = Modifier.testTag("home_upload_photo_button")
                            )
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        Triple("disease", t("रोग", "Disease"), Icons.Default.Eco),
                        Triple("pest", t("कीट", "Pest"), Icons.Default.BugReport),
                        Triple("nutrient", t("पोषण", "Nutrient"), Icons.Default.WaterDrop),
                        Triple("weed", t("खरपतवार", "Weed"), Icons.Default.Spa)
                    ).forEach { (id, lbl, icon) ->
                        Surface(
                            onClick = { onOpenScanner(id) },
                            modifier = Modifier.weight(1f).minimumInteractiveComponentSize(),
                            shape = RoundedCornerShape(10.dp),
                            color = c.surface2,
                            border = BorderStroke(1.dp, c.border)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(icon, contentDescription = null, tint = c.primary, modifier = Modifier.size(13.dp))
                                Spacer(Modifier.width(3.dp))
                                Text(lbl, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }

                RaCard(
                    containerColor = c.mintCard,
                    padding = 12.dp,
                    onClick = { onNavigate("natural") },
                    modifier = Modifier.testTag("home_natural_card")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(c.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Spa, contentDescription = null, tint = c.btnDarkFg, modifier = Modifier.size(20.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(t("प्राकृतिक खेती", "Natural Farming"), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(t("ICAR/KVK संदर्भ और आपकी मात्रा गणना", "ICAR/KVK topics & your quantity calculator"), fontSize = 11.5.sp, color = c.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = c.primary)
                    }
                }
            }
        }

        // 5b. Prime Spot — Ram AI Bot Assistant Card (Olive-Sage Botanical)
        item {
            RaCard(containerColor = c.sageCard, borderColor = c.border, cornerRadius = 18.dp, padding = 13.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFF43473D), Color(0xFF30332F))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.SmartToy, contentDescription = null, tint = Color(0xFFC7F57A), modifier = Modifier.size(21.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(t("राम एग्रो AI से पूछें", "Ask Ram Agro AI"), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(
                                t("फसल, खाद और खेती योजना पर सवाल", "Ask about crops, inputs and farm planning"),
                                fontSize = 11.2.sp,
                                color = c.text2,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Surface(
                        onClick = { onOpenGpt("") },
                        shape = RoundedCornerShape(999.dp),
                        color = c.surface,
                        border = BorderStroke(1.dp, c.border)
                    ) {
                        Text(
                            t("चैट खोलें", "Chat"),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.primary,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        t("गेहूँ पीला रतुआ", "Wheat rust"),
                        t("सरसों माहू उपाय", "Aphids"),
                        t("खाद की मात्रा", "NPK dose")
                    ).forEach { chip ->
                        Surface(
                            onClick = { onOpenGpt(chip) },
                            shape = RoundedCornerShape(999.dp),
                            color = c.surface,
                            border = BorderStroke(1.dp, c.border),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text(chip, fontSize = 11.sp, color = c.text, maxLines = 1, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.surface)
                        .border(1.dp, c.border, RoundedCornerShape(14.dp))
                        .padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (aiQuery.isEmpty()) {
                            Text(t("खेती से जुड़ा सवाल लिखें…", "Ask a farming question…"), fontSize = 13.sp, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        BasicTextField(
                            value = aiQuery,
                            onValueChange = { aiQuery = it },
                            singleLine = true,
                            textStyle = TextStyle(color = c.text, fontSize = 13.5.sp, fontFamily = DevanagariFontFamily),
                            cursorBrush = SolidColor(c.primary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    IconButton(onClick = { onNavigate("agrigpt") }) {
                        Icon(Icons.Default.MenuBook, contentDescription = t("ऑफ़लाइन गाइड खोलें", "Open offline guide"), tint = c.text2, modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = {
                            val q = aiQuery.trim()
                            aiQuery = ""
                            onOpenGpt(q)
                        }
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFF43473D), Color(0xFF30332F))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }

        // 6. Main Services: actual shortcuts, responsive equal-width/equal-height tiles.
        item {
            Column {
                SectionHeader(
                    title = t("मुख्य सेवाएँ", "Main Services"),
                    actionLabel = t("सभी देखें", "All"),
                    onAction = { onNavigate("services") }
                )
                Spacer(Modifier.height(6.dp))
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
                    val columns = when {
                        maxWidth < 260.dp || fontScale > 1.5f -> 2
                        maxWidth < 380.dp || fontScale > 1.15f -> 3
                        else -> 4
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        services.chunked(columns).forEach { rowItems ->
                            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                rowItems.forEach { svc ->
                                    Column(
                                        modifier = Modifier.weight(1f).heightIn(min = 68.dp).fillMaxHeight()
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable(onClick = svc.action)
                                            .testTag("farm_home_service_${svc.id}")
                                            .padding(vertical = 6.dp, horizontal = 3.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Box(
                                            modifier = Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(svc.bg),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(svc.icon, contentDescription = null, tint = svc.fg, modifier = Modifier.size(21.dp))
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = t(svc.hi, svc.en),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = c.text,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                                repeat(columns - rowItems.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }

        // 9. Real saved outline preview; never draw a fabricated farm, road or river.
        item {
            val preview = remember(savedFarms) { latestSavedFieldPreview(savedFarms) }
            RaCard(modifier = Modifier.testTag("farm_home_map_card"), onClick = { onNavigate("map") }) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(t("खेत का नक्शा", "Farm Map"), style = MaterialTheme.typography.titleMedium, color = c.text,
                        modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = t("नक्शा खोलें", "Open map"), tint = c.text2)
                }
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp)
                        .clip(RoundedCornerShape(12.dp)).background(c.surface2)
                        .border(1.dp, c.divider, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (preview != null) {
                        Canvas(Modifier.fillMaxWidth().height(120.dp).testTag("farm_home_map_saved_outline")) {
                            val square = minOf(size.width, size.height) * .80f
                            val left = (size.width - square) / 2f
                            val top = (size.height - square) / 2f
                            val shape = Path().apply {
                                preview.points.forEachIndexed { index, point ->
                                    val x = left + point.x * square
                                    val y = top + point.y * square
                                    if (index == 0) moveTo(x, y) else lineTo(x, y)
                                }
                                close()
                            }
                            drawPath(shape, color = c.primary.copy(alpha = .16f))
                            drawPath(shape, color = c.primary, style = Stroke(width = 2.5.dp.toPx()))
                        }
                    } else {
                        Column(Modifier.padding(12.dp).testTag("farm_home_map_empty"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Default.Map, contentDescription = null, tint = c.primary, modifier = Modifier.size(32.dp))
                            Text(t("कोई खेत सीमा सहेजी नहीं गई", "No saved field boundary yet"),
                                style = MaterialTheme.typography.bodySmall, color = c.text, textAlign = TextAlign.Center)
                            Text(t("नक्शा खोलें या GPS से मापें", "Open map or measure with GPS"),
                                style = MaterialTheme.typography.labelSmall, color = c.textMuted, textAlign = TextAlign.Center)
                        }
                    }
                }
                if (preview != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(preview.name + " · " + String.format(Locale.US, "%.2f", preview.areaBigha) + " " + t("बीघा", "bigha"),
                        style = MaterialTheme.typography.bodySmall, color = c.text)
                    Text(t("अंतिम सहेजी सीमा · ऑफ़लाइन · सर्वेक्षण नहीं", "Latest saved outline · offline · not a survey"),
                        style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                }
                Spacer(Modifier.height(8.dp))
                PrimaryButton(t("खेत नापें", "Measure field"), onOpenMapMeasure, Modifier.fillMaxWidth(),
                    ButtonVariant.SOFT, Icons.Default.SquareFoot, compact = true)
            }
        }

        // 11. Saved records and government schemes
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(
                    title = t("योजनाएँ व खेती ज्ञान", "Schemes & Learning"),
                    actionLabel = t("खेती गाइड", "Guides"),
                    onAction = { onNavigate("agrigpt") }
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RaCard(modifier = Modifier.weight(1f), onClick = { onNavigate("reports") }) {
                        Icon(Icons.Default.Description, contentDescription = null, tint = c.primary, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.height(4.dp))
                        Text(t("मेरी रिपोर्ट", "My Reports"), style = MaterialTheme.typography.titleMedium, color = c.text)
                        Text(t("स्कैन, टोकन व गणना", "Scans, tokens & calcs"), fontSize = 12.sp, color = c.textMuted)
                    }
                    RaCard(modifier = Modifier.weight(1f), onClick = { onNavigate("schemes") }) {
                        Icon(Icons.Default.AccountBalance, contentDescription = null, tint = c.primary, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.height(4.dp))
                        Text(t("सरकारी योजनाएँ", "Govt Schemes"), style = MaterialTheme.typography.titleMedium, color = c.text)
                        Text(t("PM-KISAN, PMFBY, KCC", "Official links"), fontSize = 12.sp, color = c.textMuted)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun WeatherMetric(icon: ImageVector, label: String, value: String, fg: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Icon(icon, contentDescription = null, tint = fg.copy(alpha = 0.72f), modifier = Modifier.size(12.dp))
            Text(label, fontSize = 11.sp, color = fg.copy(alpha = 0.72f))
        }
        Text(value, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = fg)
    }
}
