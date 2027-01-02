package com.ramagro.ai.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ramagro.ai.FarmForecastCatalog
import com.ramagro.ai.data.model.RegionPreset
import com.ramagro.ai.ui.components.RaCard
import com.ramagro.ai.ui.theme.AgroTheme

/** Calendar only needs an offline public-town choice. It never opens a second
 * forecast page, reads GPS, or submits an online forecast request. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun CalendarPublicTownPicker(lang: String, onDismiss: () -> Unit, onSelect: (RegionPreset) -> Unit,
    savedWeatherTownId: String? = null, onUseSavedArea: ((String) -> Unit)? = null,
    onOpenSharedWeather: (() -> Unit)? = null) {
    val c=AgroTheme.colors
    val en=lang=="en"
    fun t(hi: String,english: String)=if(en) english else hi
    var query by remember { mutableStateOf("") }
    val places=remember(query) {
        if(query.trim().length>=2) FarmForecastCatalog.matches(query,80)
        else FarmForecastCatalog.places.sortedByDescending { it.population }.take(80)
    }
    ModalBottomSheet(onDismissRequest=onDismiss,containerColor=c.surface) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max=460.dp).navigationBarsPadding(),
            contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            item {
                Text(t("सार्वजनिक नगर चुनें","Choose a public town"),style=MaterialTheme.typography.titleMedium,color=c.text)
                Text(t("GeoNames CC BY 4.0 · ऑफ़लाइन सूची","GeoNames CC BY 4.0 · offline directory"),style=MaterialTheme.typography.bodySmall,color=c.textMuted)
                OutlinedTextField(query,{query=it.take(160)},singleLine=true,
                    label={Text(t("राज्य / ज़िला / नगर खोजें","Search state / district / town"))},
                    modifier=Modifier.fillMaxWidth().testTag("calendar_town_query"))
            }
            val savedTown = savedWeatherTownId?.let(FarmForecastCatalog::indexOfPublicId)?.let(FarmForecastCatalog::at)
            if (savedTown != null && onUseSavedArea != null) item {
                TextButton(onClick = { onUseSavedArea(savedTown.publicId) }, modifier = Modifier.testTag("calendar_use_saved_weather_area")) {
                    Column {
                        Text(t("सहेजा मौसम क्षेत्र इस्तेमाल करें","Use saved weather area"))
                        Text(FarmForecastCatalog.label(savedTown, lang), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (onOpenSharedWeather != null) item {
                TextButton(onClick = onOpenSharedWeather, modifier = Modifier.testTag("calendar_set_shared_weather_area")) {
                    Text(t("मौसम में साझा क्षेत्र सेट करें","Set shared weather area in Weather"))
                }
            }
            items(places,key={it.publicId}) { place ->
                RaCard(onClick={onSelect(place)},modifier=Modifier.fillMaxWidth().testTag("calendar_public_town_${place.publicId}")) {
                    Text(if(en) place.nameEn else place.village,fontWeight=FontWeight.Bold,color=c.text)
                    Text(if(en) "${place.districtEn}, ${place.stateEn}" else "${place.district}, ${place.state}",
                        style=MaterialTheme.typography.bodySmall,color=c.textMuted)
                }
            }
            if(places.isEmpty()) item { Text(t("कोई मिलान नहीं। नाम बदलकर खोजें।","No matching town. Try another name."),color=c.textMuted) }
        }
    }
}
