package com.ramagro.ai.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ramagro.ai.data.local.DiaryEntity
import com.ramagro.ai.data.local.FarmEntity
import com.ramagro.ai.data.seed.AgriData
import com.ramagro.ai.ui.MainViewModel
import com.ramagro.ai.FarmPublicAreaLookup
import com.ramagro.ai.FarmForecastCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.ramagro.ai.ui.components.*
import com.ramagro.ai.ui.theme.AgroTheme
import java.util.Locale

@Composable
fun MyFarmsScreen(
    vm: MainViewModel,
    lang: String,
    onBack: () -> Unit,
    onRequestMapGps: () -> Unit,
    savedWeatherTownId: String? = null,
    sharedAreaReady: Boolean = true,
    onOpenSharedWeather: (() -> Unit)? = null,
    onOpenCalculatorWithArea: (Double) -> Unit,
    startOnDiary: Boolean = false,
    startOnMap: Boolean = false,
    startMapMeasurement: Boolean = false,
    onMapFocusConsumed: () -> Unit = {},
    startWithAddFarm: Boolean = false,
    onInitialAddFormConsumed: () -> Unit = {}
) {
    val c = AgroTheme.colors
    val en = lang == "en"
    val farms by vm.farms.collectAsState()
    val diary by vm.diary.collectAsState()

    var showAddFarm by rememberSaveable(startOnDiary) { mutableStateOf(!startOnDiary && startWithAddFarm) }
    LaunchedEffect(startWithAddFarm) { if (startWithAddFarm) onInitialAddFormConsumed() }
    var farmName by rememberSaveable { mutableStateOf("") }
    var farmCrop by rememberSaveable { mutableStateOf("गेहूँ") }
    var farmBigha by rememberSaveable { mutableStateOf("2") }
    var sowingDate by rememberSaveable { mutableStateOf("") }
    var cropMenuOpen by remember { mutableStateOf(false) }

    var diaryActivity by rememberSaveable { mutableStateOf("सिंचाई") }
    var diaryNote by rememberSaveable { mutableStateOf("") }
    // null: no field choice yet; 0: explicitly general; otherwise actual saved field ID.
    var diaryFarmId by rememberSaveable { mutableStateOf<Long?>(null) }
    var diaryFarmMenuOpen by remember { mutableStateOf(false) }
    val chosenDiaryFarm = farms.firstOrNull { it.id == diaryFarmId }
    val diaryTargetReady = diaryFarmId == 0L || chosenDiaryFarm != null || (diaryFarmId == null && farms.isEmpty())
    var activityMenuOpen by remember { mutableStateOf(false) }
    var editCropTarget by remember { mutableStateOf<FarmEntity?>(null) }
    var editedCrop by remember { mutableStateOf("") }
    var editedSowing by remember { mutableStateOf("") }
    var savingCrop by remember { mutableStateOf(false) }
    var cropSaveFailed by remember { mutableStateOf(false) }
    var deleteConfirmFarm by remember { mutableStateOf<FarmEntity?>(null) }
    var deleteConfirmDiary by remember { mutableStateOf<DiaryEntity?>(null) }
    var proposedFieldArea by remember { mutableStateOf<Pair<Long, Int>?>(null) }
    var findingFieldArea by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    // Freeze ordering for this route instance: consuming the focus flag or hydrating
    // saved fields must not move the map away from the first displayed frame.
    val mapFirst = rememberSaveable { startOnMap }
    val listState = key(startOnDiary) { rememberLazyListState() }
    val order = FarmSectionOrder.of(mapFirst, startOnDiary, farms.size, diary.size)
    val farmStart = order.farms
    val diaryStart = order.diary
    val mapStart = order.map
    val mapItemVisible by remember(listState) {
        derivedStateOf { listState.layoutInfo.visibleItemsInfo.any { it.key == "farm_inline_map" } }
    }
    val mapSession = remember { FieldMapSession(vm.publicArea.value.takeIf { sharedAreaReady }?.center
        ?: com.ramagro.ai.data.model.GeoPoint(0.0, 0.0)) }
    fun jumpTo(index: Int) { scope.launch { listState.animateScrollToItem(index) } }
    fun openMapMeasure() { mapSession.measureRequested = true; jumpTo(mapStart) }
    LaunchedEffect(startOnMap) {
        if (startOnMap) {
            if (startMapMeasurement) mapSession.measureRequested = true
            listState.scrollToItem(mapStart)
            onMapFocusConsumed()
        }
    }
    var savingFarm by remember { mutableStateOf(false) }
    var savingDiary by remember { mutableStateOf(false) }
    var farmSaveFailed by remember { mutableStateOf(false) }
    var diarySaveFailed by remember { mutableStateOf(false) }
    val saving = savingFarm || savingDiary || savingCrop
    fun waitForSave() = vm.showToast(if (en) "Wait for the save to finish." else "सेव पूरा होने दें।")
    BackHandler(enabled = saving) { waitForSave() }

    val activities = if (en) {
        listOf("Irrigation", "Spraying", "Fertilizer", "Weeding", "Harvest")
    } else {
        listOf("सिंचाई", "छिड़काव (स्प्रे)", "खाद / यूरिया", "निराई-गुड़ाई", "कटाई")
    }

    val totalBigha = remember(farms) { farms.sumOf { it.areaBigha } }
    val totalAcre = remember(farms) { farms.sumOf { it.areaAcre } }

    val farmsSection: LazyListScope.() -> Unit = {
        item(key = "farms_heading") {
            Text(if (en) "My Farms & Crops" else "मेरे खेत और फसलें", style = MaterialTheme.typography.titleLarge, color = c.text,
                modifier = Modifier.testTag("farms_section_heading"))
        }
        item {
            // Summary strip
            RaCard(containerColor = c.greenTint, borderColor = c.primary.copy(alpha = 0.2f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = if (en) "Total Registered Area" else "कुल पंजीकृत क्षेत्रफल",
                            fontSize = 12.sp,
                            color = c.text2
                        )
                        Text(
                            text = "${"%.2f".format(Locale.US, totalBigha)} ${if (en) "Bigha" else "बीघा"} · ${"%.2f".format(Locale.US, totalAcre)} ${if (en) "Acre" else "एकड़"}",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.text
                        )
                    }
                    StatusBadge(
                        text = "${farms.size} ${if (en) "Plots" else "खेत"}",
                        tone = BadgeTone.SUCCESS
                    )
                }
            }
        }

        if (showAddFarm) {
            item {
                RaCard {
                    Text(
                        text = if (en) "Add New Farm Plot" else "नया खेत जोड़ें",
                        style = MaterialTheme.typography.titleMedium,
                        color = c.text
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = farmName,
                        enabled = !savingFarm,
                        onValueChange = { farmName = it },
                        label = { Text(if (en) "Plot Name" else "खेत का नाम") },
                        placeholder = { Text(if (en) "e.g., East Tube-well Plot" else "जैसे: पूर्वी ट्यूबवेल वाला खेत") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("farm_name_input")
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(modifier = Modifier.weight(1f)) {
                            OutlinedTextField(
                                value = farmCrop,
                        enabled = !savingFarm,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text(if (en) "Crop" else "फ़सल") },
                                trailingIcon = {
                                    IconButton(enabled = !savingFarm, onClick = { cropMenuOpen = true }) {
                                        Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                            DropdownMenu(expanded = cropMenuOpen, onDismissRequest = { cropMenuOpen = false }) {
                                AgriData.CROPS_NPK.forEach { crop ->
                                    DropdownMenuItem(
                                        text = { Text(if (en) "${crop.nameEn} (${crop.name})" else crop.name) },
                                        onClick = {
                                            farmCrop = crop.name
                                            cropMenuOpen = false
                                        }
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = farmBigha,
                        enabled = !savingFarm,
                            onValueChange = { farmBigha = it },
                            label = { Text(if (en) "Bigha" else "बीघा") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(0.75f).testTag("farm_bigha_input")
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = sowingDate,
                        enabled = !savingFarm,
                        onValueChange = { sowingDate = it },
                        label = { Text(if (en) "Sowing Date (optional)" else "बुवाई तिथि (वैकल्पिक)") },
                        placeholder = { Text("YYYY-MM-DD") },
                        isError = normalizedSowingDateForSave(sowingDate) == null,
                        supportingText = if (normalizedSowingDateForSave(sowingDate) == null) ({
                            Text(if (en) "Enter a valid date or leave blank" else "सही तिथि दें या खाली छोड़ें")
                        }) else null,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (farmSaveFailed) Text(if (en) "Not saved. Retry." else "सेव नहीं हुआ। फिर कोशिश करें।",
                        color = c.error)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton(
                            text = if (savingFarm) { if (en) "Saving…" else "सेव हो रहा है…" } else if (en) "Save Offline" else "सेव करें",
                            enabled = !saving && farmBigha.toDoubleOrNull()?.let { it.isFinite() && it > 0 && it <= 210000 } == true &&
                                normalizedFarmCropForSave(farmCrop) != null && normalizedSowingDateForSave(sowingDate) != null,
                            icon = Icons.Default.Check,
                            onClick = {
                                if (!savingFarm) {
                                    val b = farmBigha.toDoubleOrNull() ?: Double.NaN
                                    val name = farmName.trim(); val crop = farmCrop; val sowing = sowingDate.trim()
                                    savingFarm = true; farmSaveFailed = false
                                    scope.launch {
                                        try {
                                            if (vm.addFarm(name, crop, b, sowing)) {
                                                farmName = ""; sowingDate = ""; showAddFarm = false
                                            } else farmSaveFailed = true
                                        } finally { savingFarm = false }
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f).testTag("save_farm_button")
                        )
                        PrimaryButton(
                            text = if (en) "GPS Measure" else "GPS माप",
                            icon = Icons.Default.Map,
                            variant = ButtonVariant.SOFT,
                            onClick = { openMapMeasure() },
                            enabled = !saving,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        } else {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton(
                        text = if (en) "Add Farm" else "खेत जोड़ें",
                        icon = Icons.Default.Add,
                        compact = true,
                        onClick = { showAddFarm = true },
                        modifier = Modifier.weight(1f)
                    )
                    PrimaryButton(
                        text = if (en) "GPS Map Measure" else "GPS नक्शा माप",
                        icon = Icons.Default.SatelliteAlt,
                        variant = ButtonVariant.SOFT,
                        compact = true,
                        onClick = { openMapMeasure() },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        if (farms.isEmpty()) {
            item {
                EmptyState(
                    title = if (en) "No farms saved yet" else "अभी कोई खेत दर्ज नहीं",
                    desc = if (en) "Add a farm plot manually or measure its boundary on the GPS map." else "अपना खेत जोड़ें या GPS नक्शे से सीमा नापें।",
                    icon = Icons.Default.Grass,
                    actionLabel = if (en) "Measure with GPS" else "GPS से नापें",
                    onAction = { openMapMeasure() }
                )
            }
        } else {
            items(farms, key = { "farm_${it.id}" }) { farm ->
                FarmCard(
                    farm = farm,
                    en = en,
                    onCalc = { onOpenCalculatorWithArea(farm.areaSqm / 4046.8564) },
                    onEditCrop = {
                        editCropTarget = farm; editedCrop = farm.crop; editedSowing = farm.sowingDate; cropSaveFailed = false
                    },
                    onUseLocalArea = if (farm.polygonJson.isBlank()) null else ({
                        if (!findingFieldArea && !mapSession.measureMode.value) {
                            findingFieldArea = true
                            scope.launch {
                                try {
                                    val result = withContext(Dispatchers.Default) {
                                        FarmPublicAreaLookup.nearSavedField(farm.polygonJson)
                                    }
                                    if (result != null && farms.any { it.id == farm.id } && !mapSession.measureMode.value)
                                        proposedFieldArea = farm.id to result
                                    else vm.showToast(if (en) "No nearby listed public town. Choose one manually."
                                        else "निकट सूचीबद्ध नगर नहीं मिला। स्वयं नगर चुनें।")
                                } finally { findingFieldArea = false }
                            }
                        }
                    }),
                    onDelete = { deleteConfirmFarm = farm }
                )
            }
        }
    }
    val diarySection: LazyListScope.() -> Unit = {
        item(key = "diary_heading") {
            Text(if (en) "Farm diary" else "खेत डायरी", style = MaterialTheme.typography.titleLarge, color = c.text,
                modifier = Modifier.testTag("diary_section_heading"))
        }
        item {
            RaCard {
                Text(
                    text = if (en) "Log Field Activity" else "खेत कार्य दर्ज करें",
                    style = MaterialTheme.typography.titleMedium,
                    color = c.text
                )
                Spacer(Modifier.height(10.dp))
                if (farms.isEmpty() && diaryFarmId == null) {
                    Text(if (en) "General activity · no saved field" else "सामान्य काम · कोई खेत सहेजा नहीं है",
                        color = c.text2, modifier = Modifier.testTag("diary_field_target"))
                } else {
                    Box(Modifier.fillMaxWidth()) {
                        val generalLabel = if (en) "General activity (no field)" else "सामान्य काम (बिना खेत)"
                        OutlinedTextField(
                            value = chosenDiaryFarm?.let { "${it.name} · ${displayFarmCrop(it.crop, en)}" }
                                ?: if (diaryFarmId == 0L) generalLabel else "",
                            enabled = !savingDiary,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(if (en) "Choose field" else "खेत चुनें") },
                            trailingIcon = {
                                IconButton(enabled = !savingDiary, onClick = { diaryFarmMenuOpen = true },
                                    modifier = Modifier.testTag("diary_choose_field")) {
                                    Icon(Icons.Default.ArrowDropDown, contentDescription = if (en) "Choose field" else "खेत चुनें")
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("diary_field_target"),
                        )
                        DropdownMenu(expanded = diaryFarmMenuOpen, onDismissRequest = { diaryFarmMenuOpen = false }) {
                            DropdownMenuItem(text = { Text(generalLabel) }, onClick = {
                                diaryFarmId = 0L
                                diaryFarmMenuOpen = false
                            })
                            farms.forEach { farm ->
                                DropdownMenuItem(text = { Text("${farm.name} · ${displayFarmCrop(farm.crop, en)}") }, onClick = {
                                    diaryFarmId = farm.id
                                    diaryFarmMenuOpen = false
                                })
                            }
                        }
                    }
                    if (!diaryTargetReady) Text(if (en) "Choose the field or general activity before saving." else "सेव करने से पहले खेत या सामान्य काम चुनें।", color = c.text2)
                }
                Spacer(Modifier.height(8.dp))
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = diaryActivity,
                        enabled = !savingDiary,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(if (en) "Activity" else "कार्य का प्रकार") },
                        trailingIcon = {
                            IconButton(enabled = !savingDiary, onClick = { activityMenuOpen = true }) {
                                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    DropdownMenu(expanded = activityMenuOpen, onDismissRequest = { activityMenuOpen = false }) {
                        activities.forEach { act ->
                            DropdownMenuItem(
                                text = { Text(act) },
                                onClick = {
                                    diaryActivity = act
                                    activityMenuOpen = false
                                }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = diaryNote,
                        enabled = !savingDiary,
                    onValueChange = { diaryNote = it },
                    label = { Text(if (en) "Note / Quantity" else "नोट / मात्रा") },
                    placeholder = { Text(if (en) "e.g., 1st irrigation, 45 kg urea" else "जैसे: पहली सिंचाई, 1 बोरी यूरिया") },
                    modifier = Modifier.fillMaxWidth().testTag("diary_note_input")
                )
                if (diarySaveFailed) Text(if (en) "Not saved. Retry." else "सेव नहीं हुआ। फिर कोशिश करें।", color = c.error)
                Spacer(Modifier.height(10.dp))
                PrimaryButton(
                    text = if (savingDiary) { if (en) "Saving…" else "सेव हो रहा है…" } else if (en) "Save Diary Entry" else "डायरी में जोड़ें",
                    enabled = !saving && diaryTargetReady,
                    icon = Icons.Default.Save,
                    compact = true,
                    onClick = {
                        if (!savingDiary && diaryTargetReady) {
                            val activity = diaryActivity; val note = diaryNote
                            val selectedFarmId = chosenDiaryFarm?.id
                            savingDiary = true; diarySaveFailed = false
                            scope.launch {
                                try {
                                    if (vm.addDiaryEntry(selectedFarmId, activity, note)) diaryNote = ""
                                    else diarySaveFailed = true
                                } finally { savingDiary = false }
                            }
                        }
                    },
                    modifier = Modifier.testTag("save_diary_button")
                )
            }
        }

        if (diary.isEmpty()) {
            item {
                EmptyState(
                    title = if (en) "No diary entries" else "डायरी खाली है",
                    desc = if (en) "Track irrigation, spraying, and fertilizer dates offline." else "सिंचाई, छिड़काव और खाद की तारीख यहाँ सुरक्षित रखें।",
                    icon = Icons.Default.MenuBook
                )
            }
        } else {
            items(diary, key = { "diary_${it.id}" }) { entry ->
                RaCard {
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
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(c.greenTint),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.EventNote, contentDescription = null, tint = c.primary, modifier = Modifier.size(20.dp))
                            }
                            Column {
                                Text(entry.activity, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = c.text)
                                Text(entry.note, fontSize = 12.5.sp, color = c.text2)
                                val fieldName = farms.firstOrNull { it.id == entry.farmId }?.name
                                val identity = fieldName ?: if (entry.farmId == 0L) {
                                    if (en) "General activity" else "सामान्य काम"
                                } else if (en) "Saved field removed" else "सहेजा खेत हट चुका है"
                                Text(listOf(identity, entry.crop, entry.date).filter { it.isNotBlank() }.joinToString(" · "),
                                    fontSize = 11.sp, color = c.textMuted)
                            }
                        }
                        IconButton(onClick = { deleteConfirmDiary = entry }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = if (en) "Delete" else "हटाएँ", tint = c.textMuted)
                        }
                    }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
    ) {
        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            AppHeader(
                title = if (en) "My Farms & Crops" else "मेरे खेत और फसलें",
                onBack = { if (saving) waitForSave() else onBack() },
                right = {
                    IconButton(
                        enabled = !saving,
                        onClick = {
                            showAddFarm = !showAddFarm
                            jumpTo(farmStart)
                        },
                        modifier = Modifier.testTag("add_farm_toggle")
                    ) {
                        Icon(
                            imageVector = if (showAddFarm) Icons.Default.Close else Icons.Default.Add,
                            contentDescription = if (en) "Add farm" else "खेत जोड़ें",
                            tint = c.primary
                        )
                    }
                }
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().testTag("farm_diary_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "section_navigation") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { jumpTo(farmStart) }, enabled = !saving, modifier = Modifier.weight(1f)) {
                        Text(if (en) "My Farms (${farms.size})" else "मेरे खेत (${farms.size})")
                    }
                    OutlinedButton(onClick = { jumpTo(diaryStart) }, enabled = !saving, modifier = Modifier.weight(1f)) {
                        Text(if (en) "Diary (${diary.size})" else "डायरी (${diary.size})")
                    }
                    OutlinedButton(onClick = { jumpTo(mapStart) }, enabled = !saving, modifier = Modifier.weight(1f).testTag("farm_inline_map_jump")) {
                        Text(if (en) "Map" else "नक्शा")
                    }
                }
            }
            val mapSection: LazyListScope.() -> Unit = {
                item(key = "farm_inline_map") {
                    Box(Modifier.fillMaxWidth().testTag("farm_inline_map_section")) {
                        FieldMapSection(vm = vm, lang = lang, session = mapSession,
                            savedWeatherTownId = savedWeatherTownId, parentVisible = mapItemVisible,
                            sharedAreaReady = sharedAreaReady,
                            onOpenSharedWeather = onOpenSharedWeather,
                            onRequestGps = onRequestMapGps, onUseAreaInCalc = onOpenCalculatorWithArea)
                    }
                }
            }
            if (mapFirst) mapSection()
            if (startOnDiary) { diarySection(); farmsSection() } else { farmsSection(); diarySection() }
            if (!mapFirst) mapSection()
        }
    }

    proposedFieldArea?.let { (farmId, index) ->
        val town = FarmForecastCatalog.at(index)
        if (town != null && farms.any { it.id == farmId }) AlertDialog(
            onDismissRequest = { proposedFieldArea = null },
            title = { Text(if (en) "Use nearby public area?" else "निकट सार्वजनिक क्षेत्र इस्तेमाल करें?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(FarmForecastCatalog.label(town, lang), fontWeight = FontWeight.Bold)
                    Text(if (en) "A local lookup guessed this public town from the rounded field area. It may not be your exact village. Only this town is selected; the field name, GPS corners and boundary stay on this phone. Online weather and maps still require their own permission."
                        else "फ़ोन की स्थानीय खोज ने खेत के अनुमानित क्षेत्र से यह सार्वजनिक नगर चुना है। यह आपका सटीक गाँव नहीं भी हो सकता है। केवल नगर चुना जाएगा; खेत का नाम, GPS कोने और सीमा फ़ोन पर रहेंगे। ऑनलाइन मौसम और नक्शे की अनुमति अलग है।")
                }
            },
            confirmButton = { TextButton(enabled = sharedAreaReady && !mapSession.measureMode.value, onClick = {
                if (vm.selectSavedFieldPublicTown(index)) proposedFieldArea = null
            }) { Text(if (en) "Use public town" else "सार्वजनिक नगर चुनें") } },
            dismissButton = { TextButton(onClick = { proposedFieldArea = null }) { Text(if (en) "Cancel" else "रद्द करें") } }
        )
    }

    editCropTarget?.let { target ->
        val valid = normalizedFarmCropForSave(editedCrop) != null && normalizedSowingDateForSave(editedSowing) != null
        AlertDialog(
            onDismissRequest = { if (!savingCrop) editCropTarget = null },
            title = { Text(if (en) "Edit crop and sowing date" else "फसल और बुवाई तिथि बदलें") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(target.name)
                    OutlinedTextField(editedCrop, { editedCrop = it }, enabled = !savingCrop, singleLine = true,
                        label = { Text(if (en) "Crop" else "फसल") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(editedSowing, { editedSowing = it }, enabled = !savingCrop, singleLine = true,
                        label = { Text(if (en) "Sowing date (YYYY-MM-DD)" else "बुवाई तिथि (YYYY-MM-DD)") },
                        isError = normalizedSowingDateForSave(editedSowing) == null,
                        supportingText = if (normalizedSowingDateForSave(editedSowing) == null) ({
                            Text(if (en) "Enter a valid date or leave blank" else "सही तिथि दें या खाली छोड़ें")
                        }) else null, modifier = Modifier.fillMaxWidth())
                    if (cropSaveFailed) Text(if (en) "Not saved. Try again." else "सेव नहीं हुआ। फिर कोशिश करें।", color = c.error)
                }
            },
            confirmButton = {
                TextButton(enabled = valid && !savingCrop, onClick = {
                    savingCrop = true; cropSaveFailed = false
                    scope.launch {
                        try {
                            if (vm.updateFarmCrop(target.id, editedCrop, editedSowing)) editCropTarget = null
                            else cropSaveFailed = true
                        } finally { savingCrop = false }
                    }
                }) { Text(if (en) "Save" else "सेव करें") }
            },
            dismissButton = { TextButton(enabled = !savingCrop, onClick = { editCropTarget = null }) { Text(if (en) "Cancel" else "रद्द करें") } }
        )
    }

    deleteConfirmFarm?.let { target ->
        ConfirmDialog(
            title = if (en) "Delete Farm?" else "खेत हटाएँ?",
            message = if (en) "Remove \"${target.name}\" from offline records?" else "\"${target.name}\" को ऑफ़लाइन सूची से हटाएँ?",
            confirmLabel = if (en) "Delete" else "हटाएँ",
            cancelLabel = if (en) "Cancel" else "रद्द करें",
            onConfirm = {
                vm.deleteFarm(target.id)
                deleteConfirmFarm = null
            },
            onDismiss = { deleteConfirmFarm = null }
        )
    }

    deleteConfirmDiary?.let { target ->
        ConfirmDialog(
            title = if (en) "Delete Entry?" else "प्रविष्टि हटाएँ?",
            message = target.note,
            confirmLabel = if (en) "Delete" else "हटाएँ",
            cancelLabel = if (en) "Cancel" else "रद्द करें",
            onConfirm = {
                vm.deleteDiaryEntry(target.id)
                deleteConfirmDiary = null
            },
            onDismiss = { deleteConfirmDiary = null }
        )
    }
}

@Composable
private fun FarmCard(
    farm: FarmEntity,
    en: Boolean,
    onCalc: () -> Unit,
    onEditCrop: () -> Unit,
    onUseLocalArea: (() -> Unit)? = null,
    onDelete: () -> Unit
) {
    val c = AgroTheme.colors
    RaCard {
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
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.greenTint)
                        .border(1.dp, c.primary.copy(alpha = 0.2f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Agriculture, contentDescription = null, tint = c.primary, modifier = Modifier.size(22.dp))
                }
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(farm.name, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = c.text)
                        if (farm.source == "gps") {
                            StatusBadge(text = "GPS", tone = BadgeTone.INFO)
                        }
                    }
                    Text(
                        text = "${displayFarmCrop(farm.crop, en)} · ${farm.areaBigha} ${if (en) "Bigha" else "बीघा"} (${"%.3f".format(Locale.US, farm.areaAcre)} ${if (en) "Acre" else "एकड़"})",
                        fontSize = 12.5.sp,
                        color = c.text2
                    )
                    if (farm.plotCode.isNotBlank() || farm.sowingDate.isNotBlank()) {
                        Text(
                            text = listOfNotNull(
                                farm.plotCode.takeIf { it.isNotBlank() },
                                farm.sowingDate.takeIf { it.isNotBlank() }?.let { (if (en) "Sown: " else "बुवाई: ") + it }
                            ).joinToString(" · "),
                            fontSize = 11.sp,
                            color = c.textMuted
                        )
                    }
                }
            }
            IconButton(onClick = onEditCrop) {
                Icon(Icons.Default.Edit, contentDescription = if (en) "Edit crop" else "फसल बदलें", tint = c.primary)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.DeleteOutline, contentDescription = if (en) "Delete" else "हटाएँ", tint = c.textMuted)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton(
                text = if (en) "Fertilizer Calc" else "खाद गणना",
                icon = Icons.Default.Calculate,
                variant = ButtonVariant.SOFT,
                compact = true,
                onClick = onCalc,
                modifier = Modifier.weight(1f)
            )
            if (farm.areaSqm > 0) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.surface2)
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("${farm.areaSqm} m²", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.text2)
                }
            }
        }
        onUseLocalArea?.let { use ->
            TextButton(onClick = use, modifier = Modifier.testTag("farm_use_public_area")) {
                Text(if (en) "Use nearby public town" else "निकट सार्वजनिक नगर इस्तेमाल करें")
            }
        }
    }
}
