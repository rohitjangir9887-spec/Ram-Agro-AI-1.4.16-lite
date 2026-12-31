package com.ramagro.ai.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ramagro.ai.FarmAskDraft
import com.ramagro.ai.data.seed.AgriData
import com.ramagro.ai.ui.MainViewModel
import com.ramagro.ai.ui.components.*
import com.ramagro.ai.ui.theme.AgroTheme
import com.ramagro.ai.util.GeoMath
import com.ramagro.ai.util.GrainNumbers
import com.ramagro.ai.util.IntentHelper
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun GrainCalcScreen(
    vm: MainViewModel,
    lang: String,
    onBack: () -> Unit,
    onAskAi: ((String?) -> Unit)? = null,
) {
    val c = AgroTheme.colors
    val en = lang == "en"
    fun t(english: String, hindi: String) = if (en) english else hindi
    val context = LocalContext.current
    val prefs by vm.prefs.collectAsState()
    val bighaSqm = GeoMath.sqmPerBigha(prefs.bighaType, prefs.customBighaSqm)
    val areaLabel = t("Bigha", "बीघा") + " (" + "%.1f".format(Locale.US, bighaSqm) + " m²)"
    val weather by vm.weather.collectAsState()

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // Every section remains in the same list. Chips only scroll to its heading.
    // Keys below keep these entry points stable when results change.
    val sectionIndices = listOf(0, 3, 7)
    val section by remember { derivedStateOf {
        when {
            listState.firstVisibleItemIndex >= sectionIndices[2] -> 2
            listState.firstVisibleItemIndex >= sectionIndices[1] -> 1
            else -> 0
        }
    } }
    var seedCrop by rememberSaveable { mutableStateOf("गेहूँ") }
    var seedBigha by rememberSaveable { mutableStateOf("") }
    var seedRate by rememberSaveable { mutableStateOf("") }
    var seedsPerGram by rememberSaveable { mutableStateOf("") }
    var germination by rememberSaveable { mutableStateOf("") }
    var waterBigha by rememberSaveable { mutableStateOf("") }
    var depthMm by rememberSaveable { mutableStateOf("") }
    var soilPh by rememberSaveable { mutableStateOf("") }
    var soilTestNote by rememberSaveable { mutableStateOf("") }
    var bighaInput by rememberSaveable { mutableStateOf("1") }

    val seed = GrainNumbers.seed(seedBigha.toDoubleOrNull(), seedRate.toDoubleOrNull(),
        seedsPerGram.toDoubleOrNull(), germination.toDoubleOrNull(), bighaSqm)
    val water = GrainNumbers.water(waterBigha.toDoubleOrNull(), depthMm.toDoubleOrNull(), bighaSqm)
    val area = GrainNumbers.area(bighaInput.toDoubleOrNull(), bighaSqm)
    val ph = GrainNumbers.soilPh(soilPh.toDoubleOrNull())
    val currentDay = weather.forecast.firstOrNull { it.dateIso == weather.modelTimeIso.take(10) }
    val waterWeatherReady = weather.status == com.ramagro.ai.data.model.WeatherLoadStatus.READY && !weather.isStale && currentDay != null
    // Do not attach free text, IDs, location or a saved log instead of the current form.
    val aiSummary = FarmAskDraft.currentGrainSummary(seedCrop, seed, water, area, ph, bighaSqm)

    Column(modifier = Modifier.fillMaxSize().background(c.bg)) {
        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            AppHeader(title = t("Seeds, Soil & Area", "बीज, मिट्टी व क्षेत्रफल"), onBack = onBack)
        }
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(t("All calculators on one page • jump to a section", "सभी हिसाब एक पेज पर • भाग चुनकर पहुँचें"),
                fontSize = 12.sp, color = c.textMuted)
            SegmentedToggle(
                options = listOf(t("Seeds", "बीज हिसाब"), t("Soil/Water", "मिट्टी/पानी"), t("Area Conv", "बीघा बदलें")),
                selectedIndex = section,
                onSelect = { index -> scope.launch { listState.animateScrollToItem(sectionIndices[index]) } }
            )
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "seed-heading") { SectionHeading(t("1. Seed calculation", "1. बीज का हिसाब"), "grain_seed_section") }
            item(key = "seed-input") {
                RaCard {
                    Text(t("Seed & Plant Count Calculator", "बीज मात्रा व दाना संख्या"), style = MaterialTheme.typography.titleMedium, color = c.text)
                    Spacer(Modifier.height(10.dp))
                    WrapChipRow(AgriData.SCAN_CROPS.dropLast(1), seedCrop) { seedCrop = it }
                    Text(t("Enter your actual seed label or KVK-recommended rate and measured germination. No preset rates.",
                        "बीज पैकेट/KVK से तय दर और अंकुरण भरें। कोई अनुमानित दर नहीं।"), fontSize = 12.sp, color = c.textMuted)
                    Spacer(Modifier.height(10.dp))
                    CalcField(seedBigha, { seedBigha = it }, areaLabel, Modifier.testTag("seed_bigha_input"))
                    CalcField(seedRate, { seedRate = it }, t("Seed rate (kg/acre)", "बीज दर (kg/एकड़)"))
                    CalcField(seedsPerGram, { seedsPerGram = it }, t("Measured seeds per gram", "प्रति ग्राम दाने"))
                    CalcField(germination, { germination = it }, t("Test germination (%)", "परीक्षित अंकुरण (%)"))
                }
            }
            item(key = "seed-result") {
                RaCard(containerColor = c.greenTint, borderColor = c.primary.copy(alpha = 0.2f)) {
                    MetricRow(t("Calculated seed", "गणना की बीज मात्रा"), seed.kg?.let { "${number(it, 2)} kg" } ?: "—")
                    MetricRow(t("Est. Total Seeds", "कुल अनुमानित दाने"), seed.seeds?.let(GeoMath::formatInr) ?: "—")
                    MetricRow(t("Expected plants (entered germination)", "भरे अंकुरण से अनुमानित पौधे"), seed.expectedPlants?.let(GeoMath::formatInr) ?: "—")
                    val total = seed.seeds?.toDouble()
                    val plants = seed.expectedPlants?.toDouble()
                    if (total != null && plants != null && total > 0.0) {
                        Spacer(Modifier.height(10.dp))
                        Text(t("Measured germination chart", "परीक्षित अंकुरण का ग्राफ़"), style = MaterialTheme.typography.titleSmall, color = c.text)
                        ResultBar(t("Total seeds", "कुल दाने"), GeoMath.formatInr(total.toInt()), total, total, c.info)
                        ResultBar(t("Est. plants", "अनुमानित पौधे"), GeoMath.formatInr(plants.toInt()), plants, total, c.success)
                        Text(t("Estimate only; field emergence can differ.", "सिर्फ़ अनुमान; खेत में उगाव अलग हो सकता है।"), fontSize = 11.sp, color = c.textMuted)
                    }
                    Spacer(Modifier.height(10.dp))
                    PrimaryButton(
                        text = t("Save Seed Log Offline", "बीज हिसाब सेव करें"),
                        icon = Icons.Default.Save, compact = true,
                        enabled = seed.area != null && seed.kg != null && seed.seeds != null && seed.expectedPlants != null,
                        onClick = {
                            if (seed.area != null && seed.kg != null && seed.seeds != null && seed.expectedPlants != null)
                                vm.saveGrainLog(seedCrop, seed.area, seed.kg, seed.seeds)
                        }
                    )
                }
            }
            item(key = "soil-heading") { SectionHeading(t("2. Soil and water", "2. मिट्टी और पानी"), "grain_soil_section") }
            item(key = "weather") {
                RaCard {
                    Text(t("Public town weather reference", "सार्वजनिक नगर का मौसम संदर्भ"), style = MaterialTheme.typography.titleMedium, color = c.text)
                    Spacer(Modifier.height(8.dp))
                    if (waterWeatherReady && currentDay != null) {
                        Text(t("Actual town model data, not a farm measurement or irrigation prescription.",
                            "नगर का वास्तविक मॉडल पूर्वानुमान, खेत का माप या सिंचाई की सलाह नहीं।"), fontSize = 12.sp, color = c.text2)
                        val et = currentDay.et0Mm?.toDouble()?.takeIf { it.isFinite() && it >= 0 }
                        val rain = currentDay.rainMm?.toDouble()?.takeIf { it.isFinite() && it >= 0 }
                        MetricRow(t("Daily reference ET₀", "दैनिक संदर्भ ET₀"), et?.let { "${number(it, 2)} mm" } ?: "—")
                        MetricRow(t("Daily model rain", "दैनिक मॉडल बारिश"), rain?.let { "${number(it, 2)} mm" } ?: "—")
                        if (et != null && rain != null && maxOf(et, rain) > 0.0) {
                            Spacer(Modifier.height(8.dp))
                            val maximum = maxOf(et, rain)
                            Text(t("Forecast comparison (mm)", "पूर्वानुमान की तुलना (mm)"), style = MaterialTheme.typography.titleSmall, color = c.text)
                            ResultBar("ET₀", "${number(et, 2)} mm", et, maximum, c.warning)
                            ResultBar(t("Rain", "बारिश"), "${number(rain, 2)} mm", rain, maximum, c.info)
                        }
                    } else Text(t("No recent consented town forecast. The manual volume calculator below works offline.",
                        "ताज़ा नगर पूर्वानुमान नहीं। नीचे का मैनुअल कैलकुलेटर ऑफ़लाइन काम करता है।"), fontSize = 12.sp, color = c.text2)
                }
            }
            item(key = "water-calc") {
                RaCard {
                    Text(t("Offline water volume calculator", "ऑफ़लाइन सिंचाई जल कैलकुलेटर"), style = MaterialTheme.typography.titleMedium, color = c.text)
                    Text(t("Enter a water depth you have chosen with local advice. This converts depth × field area into litres; it does not recommend a depth.",
                        "स्थानीय सलाह से तय पानी की गहराई दर्ज करें। यह गहराई × क्षेत्रफल का लीटर में हिसाब है, सिंचाई की सलाह नहीं।"), fontSize = 12.sp, color = c.textMuted)
                    Spacer(Modifier.height(8.dp))
                    CalcField(waterBigha, { waterBigha = it }, areaLabel, Modifier.testTag("grain_water_bigha_input"))
                    CalcField(depthMm, { depthMm = it }, t("Chosen water depth (mm)", "तय पानी की गहराई (mm)"))
                    if (water.litres != null) {
                        MetricRow(t("Water volume", "पानी का आयतन"), "${number(water.litres, 1)} L")
                        Text(t("1 mm over 1 m² = 1 litre.", "1 वर्ग मीटर पर 1 mm = 1 लीटर।"), fontSize = 12.sp, color = c.textMuted)
                    } else Text(t("Enter a valid field area and depth.", "सही क्षेत्रफल और गहराई भरें।"), fontSize = 12.sp, color = c.textMuted)
                }
            }
            item(key = "soil-test") {
                RaCard {
                    Text(t("Local soil test notes", "स्थानीय मिट्टी जाँच नोट्स"), style = MaterialTheme.typography.titleMedium, color = c.text)
                    Text(t("No remote soil or satellite service is connected. Enter results from your laboratory test. These draft notes remain on this screen; use Farm Diary to save them.",
                        "कोई दूरस्थ मिट्टी या सैटेलाइट सेवा जुड़ी नहीं है। अपनी लैब रिपोर्ट भरें। यह ड्राफ़्ट इसी स्क्रीन पर है; सुरक्षित रखने के लिए खेत डायरी का उपयोग करें।"), fontSize = 12.sp, color = c.textMuted)
                    Spacer(Modifier.height(8.dp))
                    CalcField(soilPh, { soilPh = it.take(20) }, "pH")
                    if (ph != null) {
                        ResultBar(t("Entered pH (scale 0–14)", "भरा pH (0–14 पैमाना)"), number(ph, 2), ph, 14.0, c.info)
                        Text(t("Scale only; not a crop suitability diagnosis.", "केवल पैमाना; फसल उपयुक्तता का निदान नहीं।"), fontSize = 11.sp, color = c.textMuted)
                    } else if (soilPh.isNotBlank()) {
                        Text(t("Enter a valid pH from 0 to 14.", "0 से 14 के बीच वैध pH भरें।"), fontSize = 12.sp, color = c.textMuted)
                    }
                    OutlinedTextField(value = soilTestNote, onValueChange = { soilTestNote = it.take(500) },
                        label = { Text(t("Soil test observations", "मिट्टी जाँच विवरण")) }, minLines = 2, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                    PrimaryButton(text = t("Open Soil Health Card Portal", "मृदा स्वास्थ्य कार्ड पोर्टल खोलें"),
                        icon = Icons.Default.OpenInNew, variant = ButtonVariant.SOFT, compact = true,
                        onClick = { IntentHelper.openUrl(context, "https://soilhealth.dac.gov.in") })
                }
            }
            item(key = "area-heading") { SectionHeading(t("3. Area conversion", "3. क्षेत्रफल की इकाई बदलें"), "grain_area_section") }
            item(key = "area-converter") {
                RaCard {
                    Text(t("Rajasthan Bigha Converter", "बीघा · एकड़ · हेक्टेयर कन्वर्टर"),
                        style = MaterialTheme.typography.titleMedium, color = c.text)
                    Spacer(Modifier.height(10.dp))
                    CalcField(bighaInput, { bighaInput = it }, areaLabel, Modifier.testTag("converter_bigha_input"))
                    Spacer(Modifier.height(12.dp))
                    val sqm = area.sqm
                    MetricRow(t("Acre", "एकड़"), sqm?.let { number(it / 4046.8564, 3) } ?: "—")
                    MetricRow(t("Hectare", "हेक्टेयर"), sqm?.let { number(it / 10000.0, 3) } ?: "—")
                    MetricRow(t("Kachha Bigha", "कच्चा बीघा"), sqm?.let { number(it / 1618.74, 3) } ?: "—")
                    MetricRow(t("Guntha", "गुंटा"), sqm?.let { number(it / 101.17, 2) } ?: "—")
                    MetricRow(t("Square Meters (m²)", "वर्ग मीटर (m²)"), sqm?.let { GeoMath.formatInr(it.roundToInt()) } ?: "—")
                    if (sqm == null) Text(t("Enter a valid area.", "सही क्षेत्रफल भरें।"), fontSize = 12.sp, color = c.textMuted)
                    Text(t("All numbers describe the same area in different units, using your configured local bigha.",
                        "यह एक ही क्षेत्रफल अलग-अलग इकाइयों में है, आपकी चुनी स्थानीय बीघा इकाई से।"), fontSize = 12.sp, color = c.textMuted)
                }
            }
            if (onAskAi != null) item(key = "ask-ai") {
                RaCard {
                    Text(t("Understand your calculation with AI", "AI से अपना हिसाब समझें"), style = MaterialTheme.typography.titleMedium, color = c.text)
                    Text(t("Review the current calculated summary before adding it to a local AI chat draft. Soil notes and other private records stay on the phone.",
                        "AI चैट का मसौदा बनाने से पहले आज का हिसाब जाँचें। मिट्टी के नोट्स व निजी रिकॉर्ड फ़ोन पर रहेंगे।"), fontSize = 12.sp, color = c.textMuted)
                    Spacer(Modifier.height(10.dp))
                    PrimaryButton(text = t("Review & ask Ram Agro AI", "जाँचकर Ram Agro AI से पूछें"),
                        icon = Icons.Default.Chat, compact = true, modifier = Modifier.testTag("grain_review_ask_ai"),
                        onClick = { onAskAi(aiSummary) })
                }
            }
        }
    }
}

private fun number(value: Double, digits: Int): String = String.format(Locale.US, "%.${digits}f", value)

@Composable
private fun SectionHeading(text: String, tag: String) {
    val c = AgroTheme.colors
    Text(text, color = c.text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).testTag(tag))
}

@Composable
private fun CalcField(value: String, change: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    OutlinedTextField(value = value, onValueChange = change, label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true,
        modifier = modifier.fillMaxWidth())
}

@Composable
private fun ResultBar(label: String, display: String, value: Double, scale: Double, tint: androidx.compose.ui.graphics.Color) {
    val c = AgroTheme.colors
    val fraction = GrainNumbers.fraction(value, scale) ?: return
    MetricRow(label, display)
    Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(8.dp)).background(c.border.copy(alpha = 0.45f))) {
        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().clip(RoundedCornerShape(8.dp)).background(tint))
    }
}

@Composable
private fun MetricRow(label: String, value: String) {
    val c = AgroTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f), fontSize = 13.sp, color = c.text2)
        Text(value, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = c.text)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WrapChipRow(items: List<String>, selected: String, onSelect: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { item -> FilterChipPill(text = item, selected = item == selected, onClick = { onSelect(item) }) }
    }
}
