package me.rerere.rikkahub.ui.pages.weather

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Grass
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.theme.LocalDarkMode
import me.rerere.rikkahub.weather.*
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val rainBlue = Color(0xff54b8ee)
private val etOrange = Color(0xffffb548)

/** Only the forecast's initial cache/network hydration is pending; optional
 * services such as AQI retain their own independent availability status. */
internal val LocalForecastWindowPending = staticCompositionLocalOf { false }
@Composable internal fun WeatherMissing(forecastRelated: Boolean = true) =
    Hint(if (forecastRelated && LocalForecastWindowPending.current) "—"
        else stringResource(R.string.wx_unified_missing))

internal fun weatherHourlyCardWidthDp(fontScale: Float): Int = if (fontScale > 1.25f) 148 else 108
internal fun weatherDaypartColumns(widthDp: Float, fontScale: Float): Int =
    if (widthDp < 300f || fontScale > 1.25f) 2 else 4

@Composable private fun ForecastCellValue(label: String, value: String) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = muted, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelSmall)
        Text(value, color = ink, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable internal fun WxValue(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Hint(label)
        Text(value, color = ink, fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable internal fun InlineAirQuality(state: ForecastUi, aqi: AirQualityReport?, choose: () -> Unit,
    load: () -> Unit, locale: Locale, use24: Boolean) {
    val uri = LocalUriHandler.current
    var sourceFailed by remember { mutableStateOf(false) }
    WxCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Heading(stringResource(R.string.wx_air_quality))
            Hint(stringResource(R.string.wx_unified_aqi_optional_note))
            // Retain the explicit selected-area/coordinate disclosure; no automatic request.
            Hint(stringResource(R.string.wx_aqi_disclosure))
            if (state.place == null) {
                OutlinedButton(onClick = choose) { Text(stringResource(R.string.wx_choose)) }
            } else {
                OutlinedButton(onClick = load, enabled = !state.airQualityLoading) {
                    Text(stringResource(R.string.wx_aqi_load))
                }
            }
            if (state.airQualityLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.airQualityIssue?.let { Hint(stringResource(it.label())) }
            if (aqi == null) WeatherMissing(forecastRelated = false) else {
                WxValue(stringResource(R.string.wx_aqi_us), number(aqi.usAqi?.toDouble(), locale, 0))
                WxValue("PM2.5", measure(aqi.pm25, " µg/m³", locale))
                WxValue("PM10", measure(aqi.pm10, " µg/m³", locale))
                Hint(stringResource(R.string.wx_data_time, timeLabel(aqi.time, locale, use24)) + " · " + aqi.zone.id)
                Hint(stringResource(R.string.wx_aqi_model_source))
            }
            TextButton(onClick = {
                sourceFailed = runCatching { uri.openUri("https://open-meteo.com/en/docs/air-quality-api") }.isFailure
            }) { Text(stringResource(R.string.wx_aqi_source_link)) }
            if (sourceFailed) Hint(stringResource(R.string.wx_source_failed))
        }
    }
}

@Composable internal fun SunMoonSection(state: ForecastUi, data: WeatherReport?, nowMs: Long, locale: Locale, use24: Boolean,
    open: (WeatherDetail, Int) -> Unit) {
    val daylight = homeDaylight(data, nowMs)
    val countdown = remember(data, nowMs, state.snapshot?.origin) {
        // A stale model should not issue a current countdown.
        if (data == null || state.snapshot?.ageAt(nowMs)?.origin?.let { it == WeatherOrigin.OfflineCache } != false) null else {
            val now = Instant.ofEpochMilli(nowMs)
            fun exactEvent(local: java.time.LocalDateTime?, date: LocalDate, label: Int): Pair<Instant, Int>? {
                if (local == null || local.toLocalDate() != date) return null
                val offset = data.zone.rules.getValidOffsets(local).singleOrNull() ?: return null
                return local.toInstant(offset) to label
            }
            val events = data.days.flatMap { d -> listOfNotNull(
                exactEvent(d.sunrise, d.date, R.string.wx_unified_until_sunrise),
                exactEvent(d.sunset, d.date, R.string.wx_unified_until_sunset)
            ) }.filter { (t, _) -> !t.isBefore(now) }.minByOrNull { it.first }
            events?.let { (t, label) -> label to Duration.between(now, t).toMinutes().coerceAtLeast(0L) }
        }
    }
    WxCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Heading(stringResource(R.string.wx_unified_sun_moon))
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { open(WeatherDetail.Sun, 0) }.heightIn(min = 50.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WxValue(stringResource(R.string.wx_rise), timeLabel(daylight.sunrise, locale, use24))
                DaylightArc(daylight.position, Modifier.weight(1f).height(32.dp))
                WxValue(stringResource(R.string.wx_set), timeLabel(daylight.sunset, locale, use24))
            }
            countdown?.let { (label, minutes) ->
                Hint(stringResource(label, stringResource(R.string.wx_duration, minutes / 60, minutes % 60)))
            }
            HorizontalDivider(color = border)
            MoonWeatherSummary(state, locale, use24)
            val uv = data?.let(::forecastAtHour)?.uvIndex
            WxValue(stringResource(R.string.wx_uv), uv?.let { number(it, locale) + " · " + stringResource(uvBand(it)) } ?: "—")
        }
    }
}

@Composable internal fun HourlyForecastSection(data: WeatherReport?, aqi: AirQualityReport?, hours: Int,
    onHours: (Int) -> Unit, locale: Locale, use24: Boolean, open: (WeatherDetail, Int) -> Unit) {
    WxCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Heading(stringResource(R.string.wx_hours), Modifier.weight(1f)
                    .clickable(role = Role.Button) { open(WeatherDetail.Hourly, 0) }.padding(vertical = 8.dp))
                RangeMenu(hours, onHours)
            }
            val period = data?.upcomingHours(hours).orEmpty()
            if (period.isEmpty()) WeatherMissing() else {
                val cardWidth = weatherHourlyCardWidthDp(LocalDensity.current.fontScale).dp
                FullHourlyTrend(period, locale, use24)
                LazyRow(Modifier.fillMaxWidth().testTag("weather_hour_cards"),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    items(period) { hour ->
                        WxCard(Modifier.width(cardWidth).testTag("weather_hour_${hour.time}"), color = tile) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 9.dp),
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(hour.time.toLocalDate().format(DateTimeFormatter.ofPattern("EEE d", locale)),
                                    color = muted, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
                                Text(timeLabel(hour.time, locale, use24), color = ink, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
                                WeatherVisualIcon(hour.condition, hour.isDay, Modifier.size(35.dp))
                                Text(measure(hour.temperatureC, "°C", locale, 0), color = ink, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                                HorizontalDivider(color = border)
                                ForecastCellValue(stringResource(R.string.wx_unified_rain_chance), measure(hour.precipitationChancePercent?.toDouble(), "%", locale, 0))
                                ForecastCellValue(stringResource(R.string.wx_unified_hourly_amount), measure(hour.precipitationMm, " mm", locale))
                                ForecastCellValue(stringResource(R.string.wx_wind), measure(hour.windKmh, " km/h", locale, 0))
                                if (hour.windDirectionDegrees != null) Hint(measure(hour.windDirectionDegrees?.toDouble(), "°", locale, 0))
                                ForecastCellValue(stringResource(R.string.wx_unified_aqi_hour), number(aqi?.usAqiAt(hour.time, data!!.zone)?.toDouble(), locale, 0))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun FullHourlyTrend(hours: List<WeatherHour>, locale: Locale, use24: Boolean) {
    val values = hours.mapNotNull { it.temperatureC?.takeIf(Double::isFinite) }
    if (values.isEmpty()) return
    val min = values.minOrNull() ?: return
    val max = values.maxOrNull() ?: return
    val start = hours.first().time
    val end = hours.last().time
    val span = Duration.between(start, end).toMinutes().coerceAtLeast(1L)
    val tint = if (LocalDarkMode.current) etOrange else MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().height(40.dp)) {
        val margin = 4.dp.toPx()
        if (size.width <= margin * 2 || size.height <= margin * 2) return@Canvas
        fun point(h: WeatherHour, value: Double): Offset {
            val x = if (hours.size == 1) size.width / 2 else margin +
                (Duration.between(start, h.time).toMinutes().toDouble() / span).coerceIn(0.0,1.0).toFloat() * (size.width-2*margin)
            val y = if (max == min) size.height / 2 else margin +
                ((max-value)/(max-min)).coerceIn(0.0,1.0).toFloat() * (size.height-2*margin)
            return Offset(x, y)
        }
        hours.forEachIndexed { i, h ->
            h.temperatureC?.takeIf(Double::isFinite)?.let { value ->
                val c = point(h,value)
                hours.getOrNull(i-1)?.takeIf { Duration.between(it.time,h.time) == Duration.ofHours(1) }?.let { previous ->
                    previous.temperatureC?.takeIf(Double::isFinite)?.let {
                        drawLine(tint, point(previous,it), c, 1.7.dp.toPx(), StrokeCap.Round)
                    }
                }
                drawCircle(tint,2.dp.toPx(),c)
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Hint(timeLabel(start,locale,use24))
        Hint(measure(min,"°C",locale,0)+" / "+measure(max,"°C",locale,0))
        Hint(timeLabel(end,locale,use24))
    }
}

@Composable internal fun DaypartsSection(data: WeatherReport?, aqi: AirQualityReport?, locale: Locale, use24: Boolean) {
    WxCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Heading(stringResource(R.string.wx_unified_dayparts))
            Hint(stringResource(R.string.wx_unified_daypart_note))
            if (data == null) WeatherMissing() else BoxWithConstraints {
                val columns = weatherDaypartColumns(maxWidth.value, LocalDensity.current.fontScale)
                val parts = Daypart.entries
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    parts.chunked(columns).forEach { group ->
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            group.forEach { part ->
                                val sample = data.daypartSample(data.now.time.toLocalDate(), part)
                                val label = when (part) {
                                    Daypart.Morning -> R.string.wx_unified_morning
                                    Daypart.Afternoon -> R.string.wx_unified_afternoon
                                    Daypart.Evening -> R.string.wx_unified_evening
                                    Daypart.Night -> R.string.wx_unified_night
                                }
                                WxCard(Modifier.weight(1f).fillMaxHeight().testTag("weather_daypart_${part.name}"), color = tile) {
                                    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Text(stringResource(label), color = muted, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                                            style = MaterialTheme.typography.labelSmall)
                                        WeatherVisualIcon(sample?.condition, sample?.isDay, Modifier.size(35.dp))
                                        Text(measure(sample?.temperatureC, "°C", locale, 0), color = ink,
                                            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
                                        Text(timeLabel(sample?.time, locale, use24), color = muted,
                                            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
                                        HorizontalDivider(color = border)
                                        ForecastCellValue(stringResource(R.string.wx_unified_rain_chance), measure(sample?.precipitationChancePercent?.toDouble(), "%", locale, 0))
                                        ForecastCellValue(stringResource(R.string.wx_wind), measure(sample?.windKmh, " km/h", locale, 0))
                                        ForecastCellValue(stringResource(R.string.wx_unified_us_aqi), number(sample?.let { aqi?.usAqiAt(it.time,data.zone) }?.toDouble(), locale, 0))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable internal fun SevenDaySection(data: WeatherReport?, aqi: AirQualityReport?, selected: LocalDate?,
    select: (LocalDate) -> Unit, locale: Locale, open: (WeatherDetail, Int) -> Unit) {
    WxCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionLink(stringResource(R.string.wx_days)) { open(WeatherDetail.FourDays, 0) }
            Hint(stringResource(R.string.wx_unified_day_details_hint))
            val days = data?.days.orEmpty().take(7)
            if (days.isEmpty()) WeatherMissing() else {
                if (days.size < 7) Hint(stringResource(R.string.wx_days_available, days.size))
                for (day in days) {
                    Surface(onClick = { select(day.date) }, color = if (selected == day.date) tile else panel,
                        contentColor = ink, shape = RoundedCornerShape(11.dp)) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                WeatherVisualIcon(day.condition, true, Modifier.size(32.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(dayLabel(day.date, data!!.now.time.toLocalDate(), locale), color = ink,
                                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                    Hint(stringResource(day.condition.label()))
                                }
                                Text(highLow(day, locale), color = ink, textAlign = TextAlign.End,
                                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                WxValue(stringResource(R.string.wx_unified_rain_chance), measure(day.precipitationChancePercent?.toDouble(), "%", locale, 0), Modifier.weight(1f))
                                WxValue(stringResource(R.string.wx_unified_sunshine), measure(day.sunshineDurationSeconds?.div(3600.0), " h", locale), Modifier.weight(1f))
                                WxValue(stringResource(R.string.wx_unified_aqi_daily), number(aqi?.dayMaxUsAqi(day.date, data!!.zone)?.toDouble(), locale, 0), Modifier.weight(1f))
                            }
                        }
                    }
                    HorizontalDivider(color = border)
                }
            }
        }
    }
}

@Composable internal fun SelectedDaySection(data: WeatherReport?, selected: WeatherDay?, aqi: AirQualityReport?,
    locale: Locale, use24: Boolean, open: (WeatherDetail, Int) -> Unit) {
    WxCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Heading(stringResource(R.string.wx_unified_selected_day))
            if (data == null || selected == null) WeatherMissing() else {
                Text(selected.date.format(DateTimeFormatter.ofPattern("EEE d MMM", locale)), color = ink,
                    style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                val hour = data.daypartSample(selected.date, Daypart.Afternoon)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    WeatherVisualIcon(selected.condition, true, Modifier.size(39.dp))
                    Column(Modifier.weight(1f)) {
                        WxValue(stringResource(R.string.wx_unified_sky), stringResource(selected.condition.label()))
                        WxValue(stringResource(R.string.wx_peak_uv), number(selected.maxUv, locale))
                        WxValue(stringResource(R.string.wx_unified_cloud_cover), measure(hour?.cloudCoverPercent?.toDouble(), "%", locale, 0))
                    }
                    Column(Modifier.weight(1f)) {
                        WxValue(stringResource(R.string.wx_unified_wind_max), measure(selected.windMaxKmh, " km/h", locale, 0))
                        WxValue(stringResource(R.string.wx_wind_direction), measure(selected.windDirectionDegrees?.toDouble(), "°", locale, 0))
                        WxValue(stringResource(R.string.wx_unified_aqi_daily), number(aqi?.dayMaxUsAqi(selected.date, data.zone)?.toDouble(), locale, 0))
                    }
                }
                HorizontalDivider(color = border)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    WxValue(stringResource(R.string.wx_soil_temp_6), measure(hour?.soilTemperature6cm, "°C", locale), Modifier.weight(1f))
                    WxValue(stringResource(R.string.wx_soil_3_9), surfaceSoilMoistureLabel(hour?.soilMoisture3To9cm, locale), Modifier.weight(1f))
                }
                Hint(stringResource(R.string.wx_unified_soil_day_note))
                WxValue(stringResource(R.string.wx_unified_daily_et0), measure(selected.referenceEt0Mm, " mm", locale))
                WxValue(stringResource(R.string.wx_precipitation), measure(selected.precipitationSumMm, " mm", locale))
                Hint(timeLabel(selected.sunrise, locale, use24) + " · " + timeLabel(selected.sunset, locale, use24))
                TextButton(onClick = { open(WeatherDetail.Day, data.days.indexOf(selected)) }) {
                    Text(stringResource(R.string.wx_unified_more_day))
                }
            }
        }
    }
}

/** True daily totals, with missing points disconnected and missing bars absent. No invented values. */
@Composable internal fun WaterBalanceSection(data: WeatherReport?, locale: Locale) {
    val days = data?.days.orEmpty().take(7)
    val extent = days.flatMap { listOfNotNull(it.referenceEt0Mm, it.precipitationSumMm) }
        .filter { it.isFinite() && it >= 0 }.maxOrNull()?.coerceAtLeast(1.0)
    val graphDescription = stringResource(R.string.wx_unified_water_graph)
    val chartBorder = border
    WxCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Heading(stringResource(R.string.wx_unified_water_balance))
            Hint(stringResource(R.string.wx_unified_water_balance_note))
            if (days.isEmpty() || extent == null) WeatherMissing() else {
                Canvas(Modifier.fillMaxWidth().height(99.dp).semantics { contentDescription = graphDescription }) {
                    val pad = 5.dp.toPx()
                    val height = size.height - 2 * pad
                    val width = size.width - 2 * pad
                    if (height <= 0f || width <= 0f) return@Canvas
                    val step = width / days.size
                    fun y(v: Double) = pad + height * (1.0 - (v / extent).coerceIn(0.0, 1.0)).toFloat()
                    fun x(i: Int) = pad + step * (i + .5f)
                    repeat(4) { i ->
                        val yy = pad + height * i / 3
                        drawLine(chartBorder, Offset(pad, yy), Offset(size.width - pad, yy), 1.dp.toPx())
                    }
                    days.forEachIndexed { i, day ->
                        day.precipitationSumMm?.takeIf { it.isFinite() && it >= 0 }?.let { value ->
                            val h = pad + height - y(value)
                            if (h > 0f) drawRect(rainBlue, Offset(x(i) - step * .19f, y(value)), Size(step * .38f, h))
                            else drawLine(rainBlue, Offset(x(i)-step*.19f,pad+height), Offset(x(i)+step*.19f,pad+height), 1.dp.toPx())
                        }
                        day.referenceEt0Mm?.takeIf { it.isFinite() && it >= 0 }?.let { value ->
                            val point = Offset(x(i),y(value))
                            days.getOrNull(i-1)?.takeIf { it.date.plusDays(1) == day.date }?.referenceEt0Mm
                                ?.takeIf { it.isFinite() && it >= 0 }?.let {
                                drawLine(etOrange,Offset(x(i-1),y(it)),point,2.dp.toPx(),StrokeCap.Round)
                            }
                            drawCircle(etOrange,3.dp.toPx(),point)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth()) { days.forEach { d ->
                    Text(d.date.format(DateTimeFormatter.ofPattern("d", locale)), Modifier.weight(1f),
                        color = muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
                } }
                for (d in days) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(d.date.format(DateTimeFormatter.ofPattern("EEE d",locale)), Modifier.weight(1f), color = ink)
                        WxValue(stringResource(R.string.wx_precipitation), measure(d.precipitationSumMm, " mm", locale), Modifier.weight(1f))
                        WxValue(stringResource(R.string.wx_et0), measure(d.referenceEt0Mm, " mm", locale), Modifier.weight(1f))
                    }
                }
            }
            Hint(stringResource(R.string.wx_et0_note))
            Hint(stringResource(R.string.wx_irrigation_note))
        }
    }
}

@Composable internal fun SoilProfileSection(data: WeatherReport?, locale: Locale, open: (WeatherDetail, Int) -> Unit) {
    val now = data?.now
    WxCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Heading(stringResource(R.string.wx_unified_soil_profile))
            Hint(stringResource(R.string.wx_unified_soil_layers_note))
            // This cutaway is purely illustrative. The numeric labels below use actual provider layers.
            SoilProfileVisual(Modifier.fillMaxWidth().height(90.dp))
            Heading(stringResource(R.string.wx_unified_soil_moisture_title))
            val moisture = listOf(R.string.wx_soil_0_1 to now?.surfaceSoilMoisture,
                R.string.wx_soil_1_3 to now?.soilMoisture1To3cm, R.string.wx_soil_3_9 to now?.soilMoisture3To9cm,
                R.string.wx_soil_9_27 to now?.soilMoisture9To27cm, R.string.wx_soil_27_81 to now?.soilMoisture27To81cm)
            val layers = listOf(0xff493022, 0xff5c3b28, 0xff6c4932, 0xff7c563c, 0xff916742)
            moisture.forEachIndexed { i, (label, value) ->
                val dark = LocalDarkMode.current
                Surface(color = if (dark) Color(layers[i]) else tile, shape = RoundedCornerShape(5.dp)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(label), Modifier.weight(1f), color = ink, style = MaterialTheme.typography.bodyMedium)
                        Icon(Icons.Rounded.WaterDrop, null, Modifier.size(16.dp), tint = if (dark) rainBlue else MaterialTheme.colorScheme.primary)
                        Text(surfaceSoilMoistureLabel(value, locale), color = ink, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Heading(stringResource(R.string.wx_unified_soil_temperature_title))
            val temp = listOf(R.string.wx_soil_temp_0 to now?.soilTemperature0cm, R.string.wx_soil_temp_6 to now?.soilTemperature6cm,
                R.string.wx_soil_temp_18 to now?.soilTemperature18cm, R.string.wx_soil_temp_54 to now?.soilTemperature54cm)
            temp.forEach { (label, value) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(label), Modifier.weight(1f), color = muted)
                    Text(measure(value, "°C", locale), color = ink, fontWeight = FontWeight.SemiBold)
                }
            }
            TextButton(onClick = { open(WeatherDetail.Soil, 0) }) { Text(stringResource(R.string.wx_soil)) }
        }
    }
}

private fun PlantingCrop.caption(): Int = when (this) {
    PlantingCrop.Garlic -> R.string.wx_unified_crop_garlic
    PlantingCrop.Peas -> R.string.wx_unified_crop_peas
    PlantingCrop.Cabbage -> R.string.wx_unified_crop_cabbage
    PlantingCrop.Onion -> R.string.wx_unified_crop_onion
    PlantingCrop.Beetroot -> R.string.wx_unified_crop_beetroot
    PlantingCrop.Carrot -> R.string.wx_unified_crop_carrot
    PlantingCrop.Potato -> R.string.wx_unified_crop_potato
    PlantingCrop.Corn -> R.string.wx_unified_crop_corn
    PlantingCrop.Tomato -> R.string.wx_unified_crop_tomato
    PlantingCrop.Cucumber -> R.string.wx_unified_crop_cucumber
    PlantingCrop.Pepper -> R.string.wx_unified_crop_pepper
    PlantingCrop.Zucchini -> R.string.wx_unified_crop_zucchini
    PlantingCrop.Marigold -> R.string.wx_unified_crop_marigold
    PlantingCrop.Rose -> R.string.wx_unified_crop_rose
    PlantingCrop.Petunia -> R.string.wx_unified_crop_petunia
    PlantingCrop.Chrysanthemum -> R.string.wx_unified_crop_chrysanthemum
}

private fun PlantingStatus.caption(): Int = when (this) {
    PlantingStatus.CheckField -> R.string.wx_unified_check_field
    PlantingStatus.CoolSoil -> R.string.wx_unified_cool_soil
    PlantingStatus.HotSoil -> R.string.wx_unified_hot_soil
    PlantingStatus.FrostRisk -> R.string.wx_unified_frost_risk
    PlantingStatus.CheckSeason -> R.string.wx_unified_check_season
    PlantingStatus.MissingData -> R.string.wx_unified_missing
    PlantingStatus.StaleForecast -> R.string.wx_unified_stale
}

@Composable internal fun PlantingSection(snapshot: WeatherSnapshot?, nowMs: Long, locale: Locale, place: WeatherPlace? = snapshot?.place) {
    var category by rememberSaveable { mutableStateOf("regional") }
    val readiness = remember(snapshot, category, nowMs) {
        snapshot.plantingReadiness(if (category == "flowers") PlantingGroup.Flowers else PlantingGroup.Vegetables, nowMs)
    }
    val uri = LocalUriHandler.current
    var sourceFailed by remember { mutableStateOf(false) }
    WxCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Heading(stringResource(R.string.wx_unified_planting_readiness))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                FilterChip(selected = category == "regional", onClick = { category = "regional" },
                    label = { Text(stringResource(R.string.wx_regional_crops)) })
                FilterChip(selected = category == "vegetables", onClick = { category = "vegetables" },
                    label = { Text(stringResource(R.string.wx_unified_vegetables)) })
                FilterChip(selected = category == "flowers", onClick = { category = "flowers" },
                    label = { Text(stringResource(R.string.wx_unified_flowers)) })
            }
            if (category == "regional") {
                RegionalCropCards(place, snapshot, nowMs, locale)
            } else {
                Hint(stringResource(R.string.wx_regional_reference_only))
                Hint(stringResource(R.string.wx_unified_planting_note))
                // Small phones and large accessibility fonts get a single-column list, no clipped status.
                BoxWithConstraints {
                    val columns = if (maxWidth < 280.dp || LocalDensity.current.fontScale > 1.20f) 1 else 2
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        readiness.chunked(columns).forEach { group ->
                            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                group.forEach { entry ->
                                    WxCard(Modifier.weight(1f).fillMaxHeight(), color = tile) {
                                        Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                                CropVisual(entry.crop.name.lowercase(Locale.ROOT), Modifier.size(35.dp))
                                                Text(stringResource(entry.crop.caption()), Modifier.weight(1f), color = ink,
                                                    fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                                            }
                                            val statusColor = if (entry.status == PlantingStatus.CheckField) {
                                                if (LocalDarkMode.current) Color(0xffa8e58d) else MaterialTheme.colorScheme.primary
                                            } else if (entry.status in setOf(PlantingStatus.CoolSoil,PlantingStatus.HotSoil,PlantingStatus.FrostRisk)) {
                                                if (LocalDarkMode.current) etOrange else MaterialTheme.colorScheme.error
                                            } else muted
                                            Text(stringResource(entry.status.caption()), color = statusColor, style = MaterialTheme.typography.bodySmall)
                                            entry.minimumSoilC?.let { Hint(stringResource(R.string.wx_unified_soil_minimum, measure(it, "°C", locale))) }
                                            entry.observedSoilC?.let { Hint(stringResource(R.string.wx_unified_soil_observed, measure(it, "°C", locale))) }
                                            entry.nextReviewDate?.let {
                                                Hint(stringResource(R.string.wx_unified_review_date, it.format(DateTimeFormatter.ofPattern("EEE d",locale))))
                                            }
                                        }
                                    }
                                }
                                repeat(columns-group.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
                Hint(stringResource(R.string.wx_unified_planting_sources_note))
                Column {
                    TextButton(onClick = { sourceFailed = runCatching { uri.openUri(WeatherPlantingSources.UW_EXTENSION) }.isFailure }) {
                        Text(stringResource(R.string.wx_unified_planting_source_uw))
                    }
                    TextButton(onClick = { sourceFailed = runCatching { uri.openUri(WeatherPlantingSources.UMN_EXTENSION) }.isFailure }) {
                        Text(stringResource(R.string.wx_unified_planting_source_umn))
                    }
                    TextButton(onClick = { sourceFailed = runCatching { uri.openUri(WeatherPlantingSources.ICAR) }.isFailure }) {
                        Text(stringResource(R.string.wx_unified_planting_source_icar))
                    }
                }
                if (sourceFailed) Hint(stringResource(R.string.wx_source_failed))
            }
        }
    }
}

@Composable internal fun FarmGuidanceSection(snapshot: WeatherSnapshot?, nowMs: Long, locale: Locale, open: (WeatherDetail, Int) -> Unit) {
    WxCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Heading(stringResource(R.string.wx_unified_advice))
            Hint(stringResource(R.string.wx_unified_advice_note))
            val tools = listOf(
                Triple(WeatherDetail.Irrigation, R.string.wx_irrigation_short, Icons.Rounded.WaterDrop),
                Triple(WeatherDetail.Fieldwork, R.string.wx_fieldwork_short, Icons.Rounded.Air),
                Triple(WeatherDetail.Planner, R.string.wx_planner_short, Icons.Rounded.CalendarToday),
                Triple(WeatherDetail.Crop, R.string.wx_crop_short, Icons.Rounded.Grass)
            )
            for ((detail, desc, icon) in tools) {
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { open(detail, 0) }.heightIn(min = 48.dp)
                    .padding(5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(icon, null, Modifier.size(24.dp), tint = if (LocalDarkMode.current) Color(0xffa6d6a1) else MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(detail.label()), color = ink, fontWeight = FontWeight.SemiBold)
                        Hint(stringResource(desc))
                    }
                    Icon(Icons.Rounded.KeyboardArrowRight, null, Modifier.size(18.dp), tint = muted)
                }
                HorizontalDivider(color = border)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Warning, null, Modifier.size(22.dp), tint = muted)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.wx_unified_alerts), color = ink, fontWeight = FontWeight.SemiBold)
                    Hint(stringResource(R.string.wx_unified_alerts_note))
                }
            }
            ModelAlertSignals(snapshot, nowMs, locale)
        }
    }
}

/** Same conservative model signal thresholds as the existing local farm weather policy.
 * These are inline estimates only: no scheduled notice, no notification-side effect and no
 * claim of official alert coverage. Unknown/stale fields do not imply absence of risk. */
@Composable private fun ModelAlertSignals(snapshot: WeatherSnapshot?, nowMs: Long, locale: Locale) {
    val report = snapshot?.ageAt(nowMs)?.takeIf { it.origin != WeatherOrigin.OfflineCache }?.report
    if (report == null) {
        Hint(stringResource(if (snapshot == null) R.string.wx_unified_missing else R.string.wx_unified_stale))
        return
    }
    var displayed = false
    var completeDays = 0
    val start = report.now.time.toLocalDate()
    for (i in 0L..2L) {
        val date = start.plusDays(i)
        val day = report.days.singleOrNull { it.date == date } ?: continue
        val matchedHours = report.hours.filter { it.time.toLocalDate() == date }
        val gust = if (i == 0L) listOfNotNull(report.now.windGustKmh, matchedHours.mapNotNull { it.windGustKmh }.maxOrNull()).maxOrNull()
            else matchedHours.mapNotNull { it.windGustKmh }.maxOrNull()
        // A lower observed gust is not evidence of safety if any upcoming hour is missing,
        // therefore mark the no-signal case as an incomplete scan unless every field is known.
        if (day.maxC != null && day.minC != null && day.precipitationSumMm != null &&
            day.condition != WeatherKind.Unknown && matchedHours.size == 24 &&
            matchedHours.map { it.time.hour }.toSet().size == 24 && matchedHours.all { it.windGustKmh != null }) completeDays++
        val signals = buildList {
            day.maxC?.takeIf { it >= 40.0 }?.let { add(R.string.wx_unified_heat_signal to measure(it,"°C",locale)) }
            day.minC?.takeIf { it <= 3.0 }?.let { add(R.string.wx_unified_cold_signal to measure(it,"°C",locale)) }
            gust?.takeIf { it >= 35.0 }?.let { add(R.string.wx_unified_wind_signal to measure(it," km/h",locale)) }
            day.precipitationSumMm?.takeIf { it >= 25.0 }?.let { add(R.string.wx_unified_rain_signal to measure(it," mm",locale)) }
            if (day.condition == WeatherKind.Thunderstorm) add(R.string.wx_unified_storm_signal to "")
        }
        if (signals.isNotEmpty()) {
            displayed = true
            Hint(dayLabel(date,start,locale))
            for ((label, value) in signals) {
                Text(stringResource(label) + if (value.isBlank()) "" else " · " + value, color = ink,
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    if (!displayed) Hint(stringResource(if (completeDays == 3) R.string.wx_unified_no_model_signals else R.string.wx_unified_alert_scan_incomplete))
    else if (completeDays != 3) Hint(stringResource(R.string.wx_unified_alert_scan_incomplete))
}

@Composable internal fun RadarUnavailableSection() {
    WxCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Heading(stringResource(R.string.wx_unified_radar))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Icon(Icons.Rounded.Sensors, null, tint = muted)
                Text(stringResource(R.string.wx_unified_radar_unavailable), color = ink, fontWeight = FontWeight.SemiBold)
            }
            Hint(stringResource(R.string.wx_unified_radar_note))
        }
    }
}
