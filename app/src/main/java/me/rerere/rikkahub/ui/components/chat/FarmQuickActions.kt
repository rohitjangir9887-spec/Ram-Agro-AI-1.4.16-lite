package me.rerere.rikkahub.ui.components.chat

import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.widget.Toast
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ramagro.ai.FarmEntry
import com.ramagro.ai.ui.screens.rememberFarmDictation
import com.ramagro.ai.ui.components.rememberFarmMascotPowerSaverActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode

@Composable
internal fun FarmSunrise(modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawCircle(Color(0x40FFDB68), h * .23f, Offset(w * .68f, h * .55f))
        drawCircle(Color(0x90FFDB68), h * .14f, Offset(w * .68f, h * .55f))
        repeat(3) { layer ->
            val y = h * (.66f + layer * .11f)
            val hill = Path().apply {
                moveTo(0f, h)
                quadraticBezierTo(w * .62f, y - h * .18f, w, y)
                lineTo(w, h)
                close()
            }
            drawPath(hill, Color(0xFF789C38).copy(alpha = .13f + layer * .05f))
        }
    }
}

@Composable
internal fun FarmTalkRow(hi: Boolean, motion: Boolean, draft: (String) -> Unit) {
    val listen = rememberFarmDictation(!hi, draft)
    val color = Color(0xFFA8E98A)
    var visible by remember { mutableStateOf(false) }
    // The parent owns lifecycle, system/app reduced motion and scrolling. Also stop this
    // decorative loop when clipped, covered by another window, or on battery saver.
    val animateWave = farmTalkMotionAllowed(
        motion, visible, LocalWindowInfo.current.isWindowFocused, rememberFarmMascotPowerSaverActive(),
    )
    Row(Modifier.fillMaxWidth().onGloballyPositioned { coordinates ->
        visible = coordinates.isAttached && !coordinates.boundsInWindow().isEmpty
    }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(onClick = listen, modifier = Modifier.weight(1.4f), color = Color(0xFF192E16),
            contentColor = Color.White, shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, color)) {
            Row(Modifier.heightIn(min = 68.dp).padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Icon(Icons.Rounded.Mic, null, tint = color)
                Text(if (hi) "बोलकर पूछें" else "Speak", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                val pulse = if (animateWave) rememberInfiniteTransition(label = "speech").animateFloat(
                    .4f, 1f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "wave") else null
                Canvas(Modifier.size(24.dp)) {
                    repeat(5) { n ->
                        val x = size.width * (.1f + n * .2f)
                        val half = size.height * (.46f - kotlin.math.abs(n - 2) * .14f) * (pulse?.value ?: 1f)
                        drawLine(color, Offset(x, center.y - half), Offset(x, center.y + half), 2.dp.toPx())
                    }
                }
            }
        }
        Surface(onClick = { draft("") }, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Row(Modifier.heightIn(min = 68.dp).padding(9.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                Icon(Icons.Rounded.Edit, null)
                Text(if (hi) "लिखें" else "Type", fontWeight = FontWeight.Bold)
            }
        }
    }
}

internal fun netSale(quantity: String, rate: String, costs: String): String? {
    fun amount(raw: String): BigDecimal? = raw.trim().takeIf {
        Regex("[0-9]{1,9}([.][0-9]{1,3})?").matches(it)
    }?.toBigDecimalOrNull()
    val q = amount(quantity)?.takeIf { it.signum() > 0 } ?: return null
    val r = amount(rate)?.takeIf { it.signum() > 0 } ?: return null
    val c = amount(costs) ?: return null
    return (q * r - c).setScale(2, RoundingMode.HALF_UP).toPlainString()
}

@Composable
internal fun FarmShortcuts(hi: Boolean, draft: (String) -> Unit, open: (FarmEntry) -> Unit) {
    val context = LocalContext.current
    fun t(h: String, e: String) = if (hi) h else e
    fun launch(intent: Intent) {
        runCatching { context.startActivity(intent) }.onFailure {
            Toast.makeText(context, t("इसे खोलने वाला ऐप नहीं मिला", "No compatible app found"), Toast.LENGTH_LONG).show()
        }
    }
    fun web(url: String) = launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    val options = linkedMapOf(
        "market" to t("मंडी भाव", "Mandi prices"),
        "natural" to t("प्राकृतिक खेती", "Natural farming"),
        "notice" to t("सूचनाएँ", "Notices"),
        "remind" to t("याद दिलाएँ", "Reminder"),
        "photo" to t("फसल की तस्वीरें", "Crop pictures")
    )
    var hidden by remember(context) {
        mutableStateOf(readHiddenFarmShortcuts {
            context.getSharedPreferences("farm_shortcuts", 0).getStringSet("hidden", null)
        })
    }
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var panel by rememberSaveable { mutableStateOf("") }
    fun select(key: String) {
        when (key) {
            "natural" -> open(FarmEntry.Natural)
            "notice" -> open(FarmEntry.Notices)
            "remind" -> launch(Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.Events.TITLE, t("खेत का काम", "Farm task")))
            else -> panel = key
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(t("मेरे काम", "Quick actions"), Modifier.weight(1f), fontWeight = FontWeight.Bold)
        TextButton(onClick = { panel = "manage" }) { Text(t("बदलें", "Edit")) }
    }
    options.filterKeys { it !in hidden }.entries.toList().chunked(2).forEach { pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pair.forEach { item ->
                OutlinedButton(onClick = { select(item.key) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    contentPadding = PaddingValues(6.dp)) { Text(item.value) }
            }
        }
    }
    if (panel.isEmpty()) return
    val close = { panel = "" }
    AlertDialog(onDismissRequest = close,
        title = { Text(options[panel] ?: t("इस फ़ोन के शॉर्टकट", "Shortcuts on this phone")) },
        confirmButton = { TextButton(onClick = close) { Text(t("बंद करें", "Close")) } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (panel) {
                    "manage" -> options.forEach { (key, name) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(name, Modifier.weight(1f))
                            Switch(key !in hidden, enabled = !saving, onCheckedChange = { show ->
                                if (!saving) {
                                    val next = if (show) hidden - key else hidden + key
                                    saving = true
                                    scope.launch {
                                        try {
                                            val saved = withContext(Dispatchers.IO) {
                                                saveHiddenFarmShortcuts(next) { value ->
                                                    context.getSharedPreferences("farm_shortcuts", 0).edit()
                                                        .putStringSet("hidden", value).commit()
                                                }
                                            }
                                            if (saved) hidden = next
                                            else Toast.makeText(context,
                                                t("बदलाव सेव नहीं हुआ। फिर कोशिश करें।", "Could not save changes. Please try again."),
                                                Toast.LENGTH_LONG).show()
                                        } finally { saving = false }
                                    }
                                }
                            })
                        }
                    }
                    "photo" -> {
                        Text(t("Google पर उदाहरण देखें। इनसे रोग की पुष्टि नहीं होती।", "View Google Images examples. These cannot confirm a diagnosis."))
                        listOf("गेहूँ" to "Wheat", "धान" to "Rice", "सरसों" to "Mustard", "कपास" to "Cotton").forEach { (h, e) ->
                            OutlinedButton(onClick = {
                                web("https://www.google.com/search?tbm=isch&q=" + Uri.encode("$e crop leaf symptoms ICAR"))
                            }) { Text(t(h,e)) }
                        }
                    }
                    "market" -> {
                        Button(onClick = { web("https://enam.gov.in/dashboard/live_price") }) {
                            Text(t("eNAM पर भाव देखें", "View eNAM prices"))
                        }
                        Text(t("मंडी, तारीख और किस्म जाँचकर भाव भरें।", "Check market, date and variety before entering the rate."))
                        var qty by rememberSaveable { mutableStateOf("") }
                        var rate by rememberSaveable { mutableStateOf("") }
                        var cost by rememberSaveable { mutableStateOf("0") }
                        OutlinedTextField(qty, { qty = it.take(13) }, label = { Text(t("वज़न (क्विंटल)", "Weight (quintals)")) }, singleLine = true)
                        OutlinedTextField(rate, { rate = it.take(13) }, label = { Text(t("₹ प्रति क्विंटल", "₹ per quintal")) }, singleLine = true)
                        OutlinedTextField(cost, { cost = it.take(13) }, label = { Text(t("ढुलाई और कटौती ₹", "Total deductions ₹")) }, singleLine = true)
                        val net = netSale(qty, rate, cost)
                        if (net != null) {
                            Text(t("शुद्ध रकम", "Net proceeds") + " ₹$net", fontWeight = FontWeight.Bold)
                            TextButton(onClick = {
                                close()
                                draft(t("मंडी का हिसाब समझाएँ", "Explain this mandi sale") +
                                    " $qty q × ₹$rate/q − ₹$cost = ₹$net")
                            }) { Text(t("चैट में हिसाब देखें", "Review in chat")) }
                        } else Text(t("वज़न और भाव शून्य से बड़े रखें।", "Enter positive weight and price."))
                    }
                }
            }
        })
}
