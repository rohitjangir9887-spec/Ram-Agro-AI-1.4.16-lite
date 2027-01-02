package com.ramagro.ai.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ramagro.ai.FarmWeatherAlertCategory
import com.ramagro.ai.ScheduledWeatherAlertSettings

/** Called by the host Weather consent panel only, after a separate forecast-sync grant exists. */
@Composable
fun ScheduledWeatherAlertControls(publicTownId: String?, generation: String?, language: String, syncEnabled: Boolean) {
    val context = LocalContext.current
    val en = language == "en"
    var state by remember(context, publicTownId, generation) { mutableStateOf(ScheduledWeatherAlertSettings.read(context)) }
    var error by remember(context, publicTownId, generation) { mutableStateOf(false) }
    val label = remember(publicTownId, language) { ScheduledWeatherAlertSettings.publicTownLabel(publicTownId, language) }
    val active = syncEnabled && state.active(publicTownId, generation)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(if (en) "Automatic farm weather notices" else "स्वचालित खेती मौसम सूचनाएँ", Modifier.weight(1f))
            Switch(active, onCheckedChange = { enabled ->
                error = !ScheduledWeatherAlertSettings.setEnabled(context, enabled, publicTownId, generation)
                state = ScheduledWeatherAlertSettings.read(context)
            }, enabled = (syncEnabled && label != null && generation != null), modifier = Modifier.testTag("scheduled_weather_alert_opt_in"))
        }
        Text(when {
            !syncEnabled -> if (en) "Enable the separate town forecast sync first. Existing refresh-only notices stay unchanged." else "पहले अलग नगर पूर्वानुमान सिंक चालू करें। पुराने रिफ्रेश वाले सूचना विकल्प नहीं बदलेंगे।"
            label == null -> if (en) "Choose a supported public catalogue town; approximate GPS areas cannot enable automatic notices." else "सूची से सार्वजनिक नगर चुनें; अनुमानित GPS क्षेत्र से स्वचालित सूचना चालू नहीं होगी।"
            else -> if (en) "$label · checks during scheduled sync, timing may vary. Only model-based risks; no new GPS or network request." else "$label · निर्धारित सिंक पर जाँच, समय बदल सकता है। केवल मॉडल आधारित जोखिम; नया GPS या नेटवर्क अनुरोध नहीं।"
        }, style = MaterialTheme.typography.bodySmall)
        if (active) {
            FarmWeatherAlertCategory.entries.forEach { category ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (en) category.en else category.hi, Modifier.weight(1f))
                    Switch(category in state.categories, onCheckedChange = { enabled ->
                        error = !ScheduledWeatherAlertSettings.setCategory(context, category, enabled)
                        state = ScheduledWeatherAlertSettings.read(context)
                    }, modifier = Modifier.testTag("scheduled_weather_category_${category.key}"))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (en) "Quiet hours: 22:00–06:00 IST" else "शांत समय: रात 10–सुबह 6 बजे IST", Modifier.weight(1f))
                Switch(state.quiet, onCheckedChange = { enabled ->
                    error = !ScheduledWeatherAlertSettings.setQuiet(context, enabled)
                    state = ScheduledWeatherAlertSettings.read(context)
                }, modifier = Modifier.testTag("scheduled_weather_quiet"))
            }
            Text(if (en) "During quiet hours, save notices in the inbox only. Android may also block or delay delivery. No receipt is guaranteed." else "शांत समय में केवल सूची में सूचनाएँ सेव होंगी। Android वितरण रोक या देर कर सकता है; मिलने की गारंटी नहीं।", style = MaterialTheme.typography.bodySmall)
        }
        if (error) Text(if (en) "Could not save alert preference. Check the town and storage, then retry." else "सूचना विकल्प सेव नहीं हुआ। नगर व स्टोरेज जाँच कर पुनः प्रयास करें।", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}
