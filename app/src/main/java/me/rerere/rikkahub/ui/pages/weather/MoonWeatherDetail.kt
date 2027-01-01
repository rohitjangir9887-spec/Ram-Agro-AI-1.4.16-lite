package me.rerere.rikkahub.ui.pages.weather

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ramagro.ai.FarmWeatherAreaName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.R
import me.rerere.rikkahub.weather.LunarDay
import me.rerere.rikkahub.weather.calculateLunarDay
import me.rerere.rikkahub.weather.isApproximateWeatherArea
import org.shredzone.commons.suncalc.MoonPhase
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private sealed interface MoonResult {
    data object Loading : MoonResult
    data object Missing : MoonResult
    data class Ready(val day: LunarDay, val town: String) : MoonResult
}

@Composable
internal fun MoonWeatherDetail(state: ForecastUi, locale: Locale, use24: Boolean, selectedDate: LocalDate?,
    onChoose: () -> Unit, modifier: Modifier = Modifier) {
    val result = rememberMoonWeatherResult(state, locale, selectedDate)
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (val current = result) {
            MoonResult.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
            MoonResult.Missing -> {
                Hint(stringResource(R.string.wx_moon_missing))
                OutlinedButton(onClick = onChoose) { Text(stringResource(R.string.wx_change)) }
            }
            is MoonResult.Ready -> {
                val day = current.day
                val fmt = DateTimeFormatter.ofPattern(if (use24) "HH:mm" else "h:mm a", locale)
                val percent = NumberFormat.getPercentInstance(locale).apply { maximumFractionDigits = 1 }.format(day.fraction)
                Heading(current.town)
                Hint(day.date.format(DateTimeFormatter.ofPattern("dd MMM yyyy", locale)) + " · " + day.zone.id)
                WxCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        MoonRow(R.string.wx_moon_rise, day.rise?.format(fmt) ?: stringResource(R.string.wx_moon_no_event))
                        MoonRow(R.string.wx_moon_set, day.set?.format(fmt) ?: stringResource(R.string.wx_moon_no_event))
                        MoonRow(R.string.wx_moon_phase, stringResource(day.nearestPhase.moonLabel()))
                        MoonRow(R.string.wx_moon_illumination, percent)
                        if (day.alwaysUp) Hint(stringResource(R.string.wx_moon_always_up))
                        if (day.alwaysDown) Hint(stringResource(R.string.wx_moon_always_down))
                    }
                }
                Hint(stringResource(R.string.wx_moon_approx_note))
                Hint(stringResource(R.string.wx_moon_provider))
            }
        }
    }
}
@Composable
private fun rememberMoonWeatherResult(state: ForecastUi, locale: Locale, selectedDate: LocalDate?): MoonResult {
    val snapshot = state.snapshot?.takeIf { it.place == state.place }
    val result by produceState<MoonResult>(MoonResult.Loading, snapshot, selectedDate, locale) {
        value = MoonResult.Loading
        value = withContext(Dispatchers.Default) {
            val snap = snapshot ?: return@withContext MoonResult.Missing
            val place = snap.place
            val town = if (place.isApproximateWeatherArea())
                FarmWeatherAreaName.nearbyPublicTown(place.latitude, place.longitude, locale.language)
            else FarmWeatherAreaName.PublicTownCenter(place.latitude, place.longitude, place.label)
            if (town == null) return@withContext MoonResult.Missing
            val date = selectedDate ?: snap.report.now.time.toLocalDate()
            val day = calculateLunarDay(date, snap.report.zone, town.latitude, town.longitude)
                ?: return@withContext MoonResult.Missing
            MoonResult.Ready(day, town.label)
        }
    }
    return result
}

/** The same local astronomical calculation shown inside the canonical weather scroll. */
@Composable
internal fun MoonWeatherSummary(state: ForecastUi, locale: Locale, use24: Boolean) {
    val result = rememberMoonWeatherResult(state, locale, selectedDate = null)
    when (result) {
        MoonResult.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
        MoonResult.Missing -> Hint(stringResource(R.string.wx_moon_missing))
        is MoonResult.Ready -> {
            val day = result.day
            val fmt = DateTimeFormatter.ofPattern(if (use24) "HH:mm" else "h:mm a", locale)
            val percent = NumberFormat.getPercentInstance(locale).apply { maximumFractionDigits = 1 }.format(day.fraction)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WeatherVisualIcon(me.rerere.rikkahub.weather.WeatherKind.Clear, false, Modifier.size(43.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MoonRow(R.string.wx_moon_phase, stringResource(day.nearestPhase.moonLabel()))
                    MoonRow(R.string.wx_moon_illumination, percent)
                    MoonRow(R.string.wx_moon_rise, day.rise?.format(fmt) ?: stringResource(R.string.wx_moon_no_event))
                    MoonRow(R.string.wx_moon_set, day.set?.format(fmt) ?: stringResource(R.string.wx_moon_no_event))
                    if (day.alwaysUp) Hint(stringResource(R.string.wx_moon_always_up))
                    if (day.alwaysDown) Hint(stringResource(R.string.wx_moon_always_down))
                }
            }
            Hint(result.town + " · " + day.date.format(DateTimeFormatter.ofPattern("dd MMM yyyy", locale)))
            Hint(stringResource(R.string.wx_moon_approx_note))
            Hint(stringResource(R.string.wx_moon_provider))
        }
    }
}

@Composable private fun MoonRow(label: Int, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(label), Modifier.weight(1f), color = muted)
        Text(value, Modifier.weight(1f), color = ink)
    }
}

private fun MoonPhase.Phase.moonLabel(): Int = when (this) {
    MoonPhase.Phase.NEW_MOON -> R.string.wx_moon_new
    MoonPhase.Phase.WAXING_CRESCENT -> R.string.wx_moon_wax_crescent
    MoonPhase.Phase.FIRST_QUARTER -> R.string.wx_moon_first_quarter
    MoonPhase.Phase.WAXING_GIBBOUS -> R.string.wx_moon_wax_gibbous
    MoonPhase.Phase.FULL_MOON -> R.string.wx_moon_full
    MoonPhase.Phase.WANING_GIBBOUS -> R.string.wx_moon_wane_gibbous
    MoonPhase.Phase.LAST_QUARTER -> R.string.wx_moon_last_quarter
    MoonPhase.Phase.WANING_CRESCENT -> R.string.wx_moon_wane_crescent
}
