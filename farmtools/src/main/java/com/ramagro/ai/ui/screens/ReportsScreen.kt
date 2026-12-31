package com.ramagro.ai.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.ramagro.ai.R
import com.ramagro.ai.data.local.CalculationEntity
import com.ramagro.ai.data.local.GrainLogEntity
import com.ramagro.ai.data.local.PlotEntity
import com.ramagro.ai.data.local.TokenEntity
import com.ramagro.ai.data.model.ScanReport
import com.ramagro.ai.data.model.PestRadarReport
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.ramagro.ai.ui.components.*
import com.ramagro.ai.ui.theme.AgroTheme
import com.ramagro.ai.util.IntentHelper
import java.util.Locale

@Composable
fun ReportsScreen(
    lang: String,
    reports: List<ScanReport>,
    plots: List<PlotEntity>,
    calcs: List<CalculationEntity>,
    grainLogs: List<GrainLogEntity>,
    tokens: List<TokenEntity>,
    onOpenReport: (ScanReport) -> Unit,
    onDeleteReport: (String) -> Unit,
    legacyPestReports: List<PestRadarReport> = emptyList(),
    onOpenPrivateNotes: (() -> Unit)? = null,
    diaryCount: Int = 0
) {
    val c = AgroTheme.colors
    val ctx = LocalContext.current
    fun t(hi: String, en: String) = if (lang == "en") en else hi

    var query by remember { mutableStateOf("") }
    var deleteId by remember { mutableStateOf<String?>(null) }

    val filteredReports = remember(reports, query) {
        reports.filter { r ->
            val okQ = query.isBlank() || "${r.diseaseName} ${r.crop} ${r.location}".contains(query, ignoreCase = true)
            !com.ramagro.ai.data.repository.FarmReferenceTrust.isBundledExample(r.id) && okQ
        }
    }

    val legacy = remember(legacyPestReports, query) {
        legacyPestReports.filter { it.isUserOwned && (query.isBlank() ||
            "${it.crop} ${it.pestOrDisease} ${it.symptoms}".contains(query.trim(), ignoreCase = true)) }
    }
    fun matches(value: String) = query.isBlank() || value.contains(query.trim(), ignoreCase = true)
    fun emptyText(hi: String, en: String, hasActualRecords: Boolean) =
        if (query.isNotBlank() && hasActualRecords) t("खोज से कोई रिकॉर्ड नहीं मिला", "No matching records")
        else t(hi, en)
    val filteredPlots = plots.filter { matches("${it.plotCode} ${it.name} ${it.crop}") }
    val filteredCalcs = calcs.filter { matches("${it.crop} ${it.type} NPK खाद fertilizer") }
    val filteredGrainLogs = grainLogs.filter { matches("${it.crop} seed बीज") }
    val filteredTokens = tokens.filter { matches("${it.tokenCode} ${it.crop} ${it.fertilizerName}") }

    // Summary is deliberately all saved records, independent of the text search below.
    val recordCounts = remember(reports, legacyPestReports, plots.size, calcs.size, grainLogs.size, tokens.size, diaryCount) {
        summarizeSavedRecordCounts(reports, legacyPestReports, plots.size, calcs.size,
            grainLogs.size, tokens.size, diaryCount)
    }
    val previewPainter = if (LocalInspectionMode.current) painterResource(R.drawable.img_leaf_scanner) else null

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(c.bg).testTag("farm_records_list"),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        item {
            AppHeader(
                title = t("सेव रिपोर्ट व इतिहास", "Reports & History"),
                right = { StatusBadge(t("ऑफ़लाइन", "Offline"), BadgeTone.SUCCESS) }
            )
        }

        item { SavedRecordsOverview(lang, recordCounts) }

        if (onOpenPrivateNotes != null) item {
            OutlinedButton(onClick = onOpenPrivateNotes, modifier = Modifier.fillMaxWidth().testTag("records_private_notes_open")) {
                Text(t("निजी खेती नोट्स", "Private farm notes"))
            }
        }
        item { SearchBar(query, { query = it }, t("सहेजे रिकॉर्ड खोजें...", "Search saved records...")) }
        item { Text(t("केवल आपके फ़ोन में सहेजा डेटा", "Only records saved on your phone"), color = c.textMuted, fontSize = 12.sp) }
        item { Box(Modifier.testTag("farm_records_section_scans")) { SectionHeader(t("फसल अवलोकन", "Crop observations") + " (${filteredReports.size + legacy.size})") } }
        item { Text(t("केवल सहेजे गए अवलोकन; निदान या गंभीरता तय नहीं है।", "Saved observations only; diagnosis and severity are not assessed."), color = c.textMuted, fontSize = 12.sp) }
        if (filteredReports.isEmpty() && legacy.isEmpty()) {
            item { RecordSectionEmpty(emptyText("कोई सहेजी रिपोर्ट नहीं", "No saved observations", recordCounts.observations > 0)) }
        } else {
            items(filteredReports, key = { "scan-${it.id}" }) { r ->
                val title = if (r.source == com.ramagro.ai.data.repository.FarmReferenceTrust.SOURCE) r.diseaseName else t("पुराना असत्यापित अवलोकन", "Legacy unverified observation")
                val sevLbl = t("निदान नहीं हुआ", "Unassessed")
                val sevTone = BadgeTone.NEUTRAL
                RaCard(padding = 12.dp, cornerRadius = 16.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.weight(1f).clickable { onOpenReport(r) },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (r.imagePath.isNotBlank()) AsyncImage(
                                model = com.ramagro.ai.localFarmPhoto(r.imagePath),
                                contentDescription = t("सहेजी गई फ़ोटो", "Saved photo"),
                                placeholder = previewPainter,
                                error = previewPainter,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(c.greenTint)
                                    .border(1.dp, c.divider, RoundedCornerShape(12.dp))
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = c.text)
                                Text("${r.crop} · ${r.location}", fontSize = 12.sp, color = c.textMuted)
                                Spacer(Modifier.height(4.dp))
                                StatusBadge(sevLbl, sevTone)
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { IntentHelper.shareWhatsApp(ctx, "${r.crop}: $title • ${t("निदान नहीं हुआ", "Not diagnosed")}") }) {
                                Box(modifier = Modifier.size(34.dp).clip(CircleShape).background(c.surface2), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.Share, contentDescription = "Share", tint = c.primary, modifier = Modifier.size(16.dp))
                                }
                            }
                            IconButton(onClick = { deleteId = r.id }) {
                                Box(modifier = Modifier.size(34.dp).clip(CircleShape).background(c.errorBg), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = c.error, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
        if (legacy.isNotEmpty()) {
            item { SectionHeader(t("पुराने स्थानीय कीट अवलोकन", "Previous local pest observations")) }
            items(legacy, key = { "legacy-pest-${it.id}" }) { r ->
                RaCard(padding = 10.dp, cornerRadius = 16.dp) {
                    Text(t("असत्यापित स्थानीय अवलोकन", "Unverified local observation"), style = MaterialTheme.typography.titleSmall, color = c.text)
                    Text("${r.crop} · ${r.observationDate}", color = c.textMuted)
                    Text(r.pestOrDisease, color = c.text)
                    Text(r.symptoms, color = c.text2)
                    if (r.photoPath.isNotBlank()) AsyncImage(model = com.ramagro.ai.localFarmPhoto(r.photoPath), contentDescription = t("सहेजी गई फ़ोटो", "Saved photo"), modifier = Modifier.fillMaxWidth().heightIn(max = 160.dp), contentScale = ContentScale.Fit)
                }
            }
        }
        item { Box(Modifier.testTag("farm_records_section_plots")) { SectionHeader(t("खेत के माप व Plot QR", "Field measurements & QR") + " (${filteredPlots.size})") } }
        if (filteredPlots.isEmpty()) {
            item { RecordSectionEmpty(emptyText("कोई खेत माप सहेजा नहीं", "No saved field measurements", recordCounts.plotRecords > 0)) }
        } else {
            items(filteredPlots, key = { "plot-${it.id}" }) { p ->
                RaCard(padding = 10.dp, cornerRadius = 16.dp) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(modifier = Modifier.size(42.dp).clip(CircleShape).background(c.greenTint), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.LocationOn, contentDescription = null, tint = c.primary)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(p.plotCode, fontWeight = FontWeight.Bold, color = c.text)
                                Text("${p.areaBigha} ${t("बीघा", "bigha")} · ${p.areaAcre} ${t("एकड़", "acre")}", fontSize = 12.sp, color = c.textMuted)
                            }
                        }
                        StatusBadge("Offline QR", BadgeTone.SUCCESS)
                    }
                }
            }
        }
        item { Box(Modifier.testTag("farm_records_section_calcs")) { SectionHeader(t("खाद, बीज व पानी की गणना", "Fertilizer, seed & water calculations") + " (${filteredCalcs.size + filteredGrainLogs.size})") } }
        if (filteredCalcs.isEmpty() && filteredGrainLogs.isEmpty()) {
            item { RecordSectionEmpty(emptyText("कोई सहेजी गणना नहीं", "No saved calculations", recordCounts.calculations > 0)) }
        } else {
            items(filteredCalcs, key = { "npk-${it.id}" }) { calc ->
                RaCard(padding = 10.dp, cornerRadius = 16.dp) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(modifier = Modifier.size(42.dp).clip(CircleShape).background(c.skyCard), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Grass, contentDescription = null, tint = c.info)
                            }
                            Column(Modifier.weight(1f)) {
                                Text("${calc.crop} (${calc.area} ${calc.unitLabel})", fontWeight = FontWeight.Bold, color = c.text)
                                Text("Urea ${calc.ureaKg}kg · DAP ${calc.dapKg}kg · MOP ${calc.mopKg}kg", fontSize = 12.sp, color = c.textMuted)
                            }
                        }
                        StatusBadge("NPK", BadgeTone.INFO)
                    }
                }
            }
            // The seed calculator already stores real rows in grain_logs. Keep them
            // in this combined records section; namespaced keys avoid collisions with NPK IDs.
            items(filteredGrainLogs, key = { "seed-${it.id}" }) { log ->
                RaCard(padding = 10.dp, cornerRadius = 16.dp) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.size(42.dp).clip(CircleShape).background(c.greenTint),
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Grass, contentDescription = null, tint = c.primary)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(log.crop, fontWeight = FontWeight.Bold, color = c.text)
                            Text(t("बीज गणना", "Seed calculation") + " · " +
                                String.format(Locale.US, "%.2f", log.areaBigha) + " " + t("बीघा", "bigha"), fontSize = 12.sp, color = c.text2)
                            Text(String.format(Locale.US, "%.2f", log.seedKg) + " kg · " +
                                log.totalSeeds + " " + t("अनुमानित दाने", "estimated seeds"),
                                fontSize = 12.sp, color = c.textMuted)
                            Text(log.createdAt, fontSize = 11.sp, color = c.textMuted)
                        }
                        StatusBadge(t("बीज", "Seed"), BadgeTone.SUCCESS)
                    }
                }
            }
        }
        item { Box(Modifier.testTag("farm_records_section_tokens")) { SectionHeader(t("निजी खाद पर्चियाँ", "Personal fertilizer slips") + " (${filteredTokens.size})") } }
        if (filteredTokens.isEmpty()) {
            item { RecordSectionEmpty(emptyText("कोई स्थानीय पर्ची नहीं", "No saved local slips", recordCounts.slips > 0)) }
        } else {
            items(filteredTokens, key = { "token-${it.id}" }) { tk ->
                RaCard(padding = 10.dp, cornerRadius = 16.dp) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(modifier = Modifier.size(42.dp).clip(CircleShape).background(c.yellowCard), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.QrCode2, contentDescription = null, tint = c.warning)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(tk.tokenCode, fontWeight = FontWeight.Bold, color = c.text)
                                Text("${tk.fertilizerName} × ${tk.bags}", fontSize = 12.sp, color = c.textMuted)
                            }
                        }
                        StatusBadge(t("स्थानीय", "Local"), BadgeTone.WARNING)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }

    if (deleteId != null) {
        ConfirmDialog(
            title = t("रिपोर्ट हटाएँ?", "Delete report?"),
            message = t("यह रिपोर्ट आपके फ़ोन से हट जाएगी।", "This report will be removed from local storage."),
            confirmLabel = t("हटाएँ", "Delete"),
            cancelLabel = t("रद्द करें", "Cancel"),
            onConfirm = {
                deleteId?.let(onDeleteReport)
                deleteId = null
            },
            onDismiss = { deleteId = null }
        )
    }
}

@Composable
private fun RecordSectionEmpty(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = AgroTheme.colors.textMuted,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp))
}

/** Small, accessible graph with exact numeric labels and decorative relative bars. */
@Composable
private fun SavedRecordsOverview(lang: String, counts: SavedRecordCounts) {
    val en = lang == "en"
    val c = AgroTheme.colors
    fun t(hi: String, english: String) = if (en) english else hi
    RaCard(modifier = Modifier.testTag("farm_records_chart"), padding = 12.dp, cornerRadius = 18.dp) {
        Text(t("सहेजे रिकॉर्ड का ग्राफ़", "Saved records overview"),
            style = MaterialTheme.typography.titleMedium, color = c.text)
        Text(t("फ़ोन में सहेजे सभी रिकॉर्ड की वास्तविक गिनती", "Actual counts of all records saved on this phone"),
            style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        Spacer(Modifier.height(6.dp))
        if (!counts.hasRecords) {
            Text(t("अभी कोई रिकॉर्ड नहीं है। खेत का अवलोकन, माप, गणना या डायरी सेव करने पर ग्राफ़ बनेगा।",
                "No records yet. Save an observation, field measurement, calculation or diary entry to see the graph."),
                style = MaterialTheme.typography.bodySmall, color = c.text2,
                modifier = Modifier.testTag("farm_records_chart_empty"))
        } else {
            val labels = listOf(
                t("फसल अवलोकन", "Crop observations"),
                t("खेत माप / QR", "Field measurement / QR records"),
                t("गणनाएँ", "Calculations"),
                t("खाद पर्चियाँ", "Fertilizer slips"),
                t("डायरी प्रविष्टियाँ", "Diary entries"),
            )
            val colors = listOf(c.primary, c.info, c.primary, c.warning, c.info)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                counts.values.forEachIndexed { index, count ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(labels[index], Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall, color = c.text)
                            Text(count.toString(), fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.bodyMedium, color = c.text,
                                modifier = Modifier.testTag("farm_records_chart_count_$index"))
                        }
                        // Numeric labels convey the values; color and width are not the sole information.
                        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(99.dp))
                            .background(c.surface2).clearAndSetSemantics {}) {
                            Box(Modifier.fillMaxWidth(counts.barFraction(count)).fillMaxHeight()
                                .clip(RoundedCornerShape(99.dp)).background(colors[index]))
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(t("ये रिकॉर्ड की संख्या है, अलग-अलग खेतों या पुष्ट रोगों की संख्या नहीं।",
                "These are record counts, not unique farms or confirmed diagnoses."),
                style = MaterialTheme.typography.labelSmall, color = c.textMuted)
        }
    }
}
