package me.rerere.rikkahub.ui.pages.weather

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ramagro.ai.FarmWeatherAreaName
import me.rerere.rikkahub.R
import me.rerere.rikkahub.weather.*
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun RegionalSeason.caption() = when (this) {
    RegionalSeason.Rabi -> R.string.wx_regional_rabi
    RegionalSeason.Kharif -> R.string.wx_regional_kharif
    RegionalSeason.Zaid -> R.string.wx_regional_zaid
    RegionalSeason.TamilNavarai -> R.string.wx_regional_navarai
    RegionalSeason.TamilKar -> R.string.wx_regional_kar
    RegionalSeason.TamilSamba -> R.string.wx_regional_samba
    RegionalSeason.Tropical -> R.string.wx_regional_tropical
}

private fun CropWeatherEvidence.caption() = when (this) {
    CropWeatherEvidence.Missing -> R.string.wx_regional_missing
    CropWeatherEvidence.Stale -> R.string.wx_regional_stale
    CropWeatherEvidence.Incomplete -> R.string.wx_regional_incomplete
    CropWeatherEvidence.Available -> R.string.wx_regional_model_available
}

/** Uses the selected forecast area only; nearby-town names are from the bundled public
 * GeoNames extract and no GPS/network read or additional permission is requested here. */
@Composable internal fun RegionalCropCards(
    place: WeatherPlace?,
    snapshot: WeatherSnapshot?,
    nowMs: Long,
    locale: Locale,
) {
    val regionHint = remember(place, locale.language) {
        if (place?.isApproximateWeatherArea() == true)
            FarmWeatherAreaName.nearbyCropArea(place.latitude, place.longitude, locale.language)
                ?.let { CropRegionHint(it.state, it.label) }
        else null
    }
    val plan = remember(place, snapshot, nowMs, regionHint) { regionalCropPlan(place, snapshot, nowMs, regionHint) }
    val uri = LocalUriHandler.current
    var failed by remember { mutableStateOf(false) }
    Text(stringResource(R.string.wx_regional_title), color = ink, fontWeight = FontWeight.SemiBold)
    Hint(stringResource(R.string.wx_regional_caution))
    if (plan == null) {
        Hint(stringResource(if (place == null) R.string.wx_regional_choose_area else R.string.wx_regional_unknown_area))
    } else {
        Text(
            stringResource(
                if (plan.source == CropRegionSource.ApproximatePublicTown) R.string.wx_regional_near
                else R.string.wx_regional_state,
                plan.region,
            ),
            color = ink, fontWeight = FontWeight.SemiBold,
        )
        if (plan.source == CropRegionSource.ApproximatePublicTown) {
            Hint(stringResource(R.string.wx_regional_approximate))
        }
        Text(stringResource(plan.season.caption()), color = ink, fontWeight = FontWeight.SemiBold)
        Hint(stringResource(R.string.wx_regional_calendar_today, plan.date.format(DateTimeFormatter.ofPattern("d MMM yyyy", locale))))
        Hint(stringResource(plan.evidence.caption()))
        plan.modeledSoilTemperature?.let {
            Hint(stringResource(R.string.wx_regional_soil_temp, measure(it, "°C", locale)))
        }
        plan.modeledSoilMoisture?.let {
            Hint(stringResource(R.string.wx_regional_soil_moisture, measure(it * 100, "%", locale)))
        }
        if (plan.broadSummerExamples) Hint(stringResource(R.string.wx_regional_summer_examples))
        if (plan.crops.isEmpty()) Hint(stringResource(R.string.wx_regional_no_season))
        BoxWithConstraints {
            val columns = if (maxWidth < 280.dp || LocalDensity.current.fontScale > 1.20f) 1 else 2
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                plan.crops.chunked(columns).forEach { group ->
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        group.forEach { crop ->
                            WxCard(Modifier.weight(1f).fillMaxHeight(), color = tile) {
                                Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                        CropVisual(crop.artwork, Modifier.size(35.dp))
                                        Text(crop.label(locale.language), Modifier.weight(1f), color = ink,
                                            fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                                    }
                                    Hint(stringResource(R.string.wx_regional_crop_verify))
                                }
                            }
                        }
                        repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
    Column {
        val sources = buildList {
            if (plan?.season in setOf(RegionalSeason.TamilNavarai, RegionalSeason.TamilKar, RegionalSeason.TamilSamba))
                add(R.string.wx_regional_source_tnau to RegionalCropSources.TNAU_RICE)
            add(R.string.wx_regional_source_icar_calendar to RegionalCropSources.ICAR_CALENDAR)
            add(R.string.wx_regional_source_icar_rabi to RegionalCropSources.ICAR_RABI)
            add(R.string.wx_regional_source_icar_kharif to RegionalCropSources.ICAR_KHARIF)
            add(R.string.wx_regional_source_des to RegionalCropSources.DES_APY)
            if (regionHint != null) add(R.string.wx_regional_source_geonames to RegionalCropSources.GEONAMES)
        }
        sources.forEach { (label, link) ->
            TextButton(onClick = { failed = runCatching { uri.openUri(link) }.isFailure }) {
                Text(stringResource(label))
            }
        }
    }
    if (failed) Hint(stringResource(R.string.wx_source_failed))
}
