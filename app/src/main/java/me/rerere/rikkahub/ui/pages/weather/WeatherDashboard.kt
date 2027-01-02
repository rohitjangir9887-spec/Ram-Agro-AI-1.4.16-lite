package me.rerere.rikkahub.ui.pages.weather

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.motion.LocalMotionPolicy
import me.rerere.rikkahub.ui.theme.LocalDarkMode
import me.rerere.rikkahub.weather.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable internal fun ForecastDashboard(
    state: ForecastUi, hours:Int, setHours:(Int)->Unit, locale:Locale, use24:Boolean,
    choose:()->Unit, refresh:()->Unit, open:(WeatherDetail,Int)->Unit,
    loadAirQuality: () -> Unit = {},
    backgroundSettings: (@Composable () -> Unit)? = null,
) {
    val snapshot = state.snapshot?.takeIf { it.place == state.place }
    val data = snapshot?.report
    val forecastPending = state.place != null && data == null && state.isForecastPending
    val nowMs = rememberDaylightNow()
    val aqi = state.airQuality?.takeIf { it.hasCurrentModelTime(nowMs) && state.place != null }
    val days = data?.days.orEmpty()
    var selectedDate by rememberSaveable(state.place?.id, state.place?.latitude, state.place?.longitude) {
        mutableStateOf<String?>(null)
    }
    val selected = days.firstOrNull { it.date.toString() == selectedDate }
        ?: days.firstOrNull { it.date == data?.now?.time?.toLocalDate() } ?: days.firstOrNull()
    val today = days.firstOrNull { it.date == data?.now?.time?.toLocalDate() }
    val first = data?.let(::forecastAtHour)
    val uv = first?.uvIndex
    CompositionLocalProvider(LocalForecastWindowPending provides forecastPending) {
    Column(Modifier.fillMaxSize().testTag("canonical_weather_dashboard").verticalScroll(rememberScrollState()).padding(horizontal=12.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp)) {
        // Preserve the existing native weather page typography, toolbar and card system.
        Column(Modifier.padding(start=9.dp,top=5.dp,bottom=1.dp)) {
            Text(stringResource(R.string.wx_brand),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold,color=ink)
            Text(stringResource(R.string.wx_tagline),style=MaterialTheme.typography.bodyMedium,color=muted)
        }
        WxCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(13.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                Surface(onClick=choose,modifier=Modifier.testTag("weather_location_picker"),color=tile,shape=RoundedCornerShape(22.dp)) {
                    Row(Modifier.fillMaxWidth().heightIn(min=44.dp).padding(horizontal=9.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(7.dp)){
                        Icon(Icons.Rounded.LocationOn,null,Modifier.size(18.dp),tint=ink)
                        Text(state.place?.let { displayWeatherPlace(it, locale.language) }
                            ?:stringResource(R.string.wx_choose),Modifier.weight(1f),maxLines=2,overflow=TextOverflow.Ellipsis,
                            style=MaterialTheme.typography.labelLarge,color=ink)
                        Icon(Icons.Rounded.KeyboardArrowDown,null,Modifier.size(18.dp),tint=muted)
                    }
                }
                state.place?.let { place ->
                    Hint(stringResource(if (place.isApproximateWeatherArea()) R.string.wx_bg_saved_approximate
                        else R.string.wx_bg_saved_public), Modifier.testTag("weather_saved_location_source"))
                }
                // The no-place guidance belongs beside the location action, not below
                // the full metric grid where it is hidden on small phones.
                if (state.place == null || forecastPending) WeatherStatus(state.copy(snapshot = null), choose, refresh)
                val nightOrDayArt = LocalDarkMode.current && data?.now?.isDay != null
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp))) {
                    if (nightOrDayArt) WeatherFarmBackdrop(Modifier.matchParentSize(), data?.now?.isDay)
                    Row(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=14.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(R.string.wx_current),color=ink,
                                style=MaterialTheme.typography.labelLarge,fontWeight=FontWeight.Bold)
                            Text(if (data!=null) measure(data.now.temperatureC,"°C",locale,0) else "—",
                                color=ink,fontSize=37.sp,lineHeight=43.sp,fontWeight=FontWeight.Bold)
                            if (!forecastPending) Text(stringResource(data?.now?.condition?.label()?:R.string.wx_no_live),
                                color=ink,style=MaterialTheme.typography.titleSmall)
                            if (data?.now?.feelsLikeC != null) Hint(stringResource(R.string.wx_unified_feels,
                                measure(data.now.feelsLikeC,"°C",locale,0)))
                            today?.let { Text(highLow(it,locale),color=ink,fontWeight=FontWeight.SemiBold) }
                        }
                        WeatherVisualIcon(data?.now?.condition,data?.now?.isDay,Modifier.size(88.dp),animated=true)
                    }
                }
                HorizontalDivider(color=border)
                // Fixed two-column grouping stays legible at 320dp and accessibility font sizes.
                data class Metric(val title:Int,val detail:WeatherDetail?,val icon:ImageVector,val value:String)
                val metrics=listOf(
                    Metric(R.string.wx_humidity,WeatherDetail.Humidity,Icons.Rounded.Opacity,measure(data?.now?.humidityPercent?.toDouble(),"%",locale,0)),
                    Metric(R.string.wx_wind,WeatherDetail.Wind,Icons.Rounded.Air,measure(data?.now?.windKmh," km/h",locale,0)),
                    Metric(R.string.wx_unified_rain_chance,WeatherDetail.Precipitation,Icons.Rounded.Umbrella,measure(first?.precipitationChancePercent?.toDouble(),"%",locale,0)),
                    Metric(R.string.wx_uv,WeatherDetail.UV,Icons.Rounded.WbSunny,if(uv!=null) number(uv,locale)+" · "+stringResource(uvBand(uv)) else "—"),
                    Metric(R.string.wx_unified_us_aqi,null,Icons.Rounded.Air,number(aqi?.usAqi?.toDouble(),locale,0)),
                    Metric(R.string.wx_unified_daily_et0,WeatherDetail.Irrigation,Icons.Rounded.WaterDrop,measure(today?.referenceEt0Mm," mm",locale)),
                    Metric(R.string.wx_unified_current_amount,WeatherDetail.Precipitation,Icons.Rounded.Umbrella,measure(data?.now?.precipitationMm," mm",locale)),
                    Metric(R.string.wx_soil_temp_6,WeatherDetail.Soil,Icons.Rounded.Sensors,measure(data?.now?.soilTemperature6cm,"°C",locale))
                )
                BoxWithConstraints {
                    val columns=if(maxWidth < 215.dp || LocalDensity.current.fontScale>1.4f) 1 else 2
                    Column { metrics.chunked(columns).forEachIndexed { i,group ->
                        if(i>0) HorizontalDivider(color=border)
                        Row(Modifier.fillMaxWidth()) {
                            group.forEach { metric ->
                                val click = metric.detail?.let { detail -> Modifier.clickable(role=Role.Button){open(detail,0)} } ?: Modifier
                                Column(Modifier.weight(1f).then(click).heightIn(min=54.dp)
                                    .padding(horizontal=4.dp,vertical=4.dp),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                                        Icon(metric.icon,null,Modifier.size(15.dp),tint=muted)
                                        Text(stringResource(metric.title),Modifier.weight(1f),style=MaterialTheme.typography.labelSmall,color=muted)
                                    }
                                    Text(metric.value,color=ink,style=MaterialTheme.typography.bodySmall,fontWeight=FontWeight.SemiBold)
                                }
                            }
                        }
                    } }
                }
                data?.now?.let { now ->
                    if (now.windDirectionDegrees != null || now.windGustKmh != null) {
                        Hint(stringResource(R.string.wx_wind_direction)+" "+measure(now.windDirectionDegrees?.toDouble(),"°",locale,0)+
                            " · "+stringResource(R.string.wx_gust)+" "+measure(now.windGustKmh," km/h",locale))
                    }
                }
                if (state.place != null && !forecastPending) {
                    HorizontalDivider(color=border)
                    WeatherStatus(state.copy(snapshot = snapshot), choose, refresh)
                }
            }
        }
        backgroundSettings?.invoke()
        SunMoonSection(state,data,nowMs,locale,use24,open)
        HourlyForecastSection(data,aqi,hours,setHours,locale,use24,open)
        DaypartsSection(data,aqi,locale,use24)
        SevenDaySection(data,aqi,selected?.date,{selectedDate=it.toString()},locale,open)
        SelectedDaySection(data,selected,aqi,locale,use24,open)
        WaterBalanceSection(data,locale)
        SoilProfileSection(data,locale,open)
        PlantingSection(snapshot,nowMs,locale,state.place)
        // Keep original planning and safe farm-tool detail actions accessible within
        // the canonical weather page. The mascot animation is reused, not replaced.
        WxCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                com.ramagro.ai.ui.components.FarmMascotAnimation(
                    modifier = Modifier.size(74.dp),
                    enabled = !LocalMotionPolicy.current.reduceMotion,
                    tapLabel = stringResource(R.string.fh_weather_mascot),
                    tapTag = "weather_farmer_replay",
                    weather = true,
                )
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    Heading(stringResource(R.string.wx_tools))
                    Hint(stringResource(R.string.wx_unified_advice_note))
                }
            }
        }
        FarmGuidanceSection(snapshot,nowMs,locale,open)
        InlineAirQuality(state,aqi,choose,loadAirQuality,locale,use24)
        RadarUnavailableSection()
        TextButton(onClick={open(WeatherDetail.Sources,0)},modifier=Modifier.fillMaxWidth()){
            Text(stringResource(R.string.wx_about),textAlign=TextAlign.Center)
        }
        Spacer(Modifier.height(8.dp))
    }
    }
}
@Composable internal fun dayLabel(date:LocalDate,today:LocalDate,locale:Locale)=when(date) {
    today -> stringResource(R.string.wx_today)
    today.plusDays(1) -> stringResource(R.string.wx_tomorrow)
    else -> date.format(DateTimeFormatter.ofPattern("EEE d",locale))
}
internal fun highLow(d:WeatherDay,locale:Locale) = measure(d.maxC,"°",locale,0)+" / "+measure(d.minC,"°",locale,0)

@Composable internal fun SectionLink(title:String,action:()->Unit){
    Row(Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=action).heightIn(min=44.dp),
        verticalAlignment=Alignment.CenterVertically){Heading(title,Modifier.weight(1f));Icon(Icons.Rounded.KeyboardArrowRight,null,Modifier.size(19.dp),tint=muted)}
}
@Composable internal fun RangeMenu(hours:Int,onRange:(Int)->Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick={expanded=true},contentPadding=PaddingValues(horizontal=9.dp,vertical=4.dp)){
            Text(stringResource(R.string.wx_range,hours),style=MaterialTheme.typography.labelMedium,color=ink)
            Icon(Icons.Rounded.KeyboardArrowDown,null,Modifier.size(15.dp),tint=muted)
        }
        DropdownMenu(expanded,{expanded=false}) { listOf(12,24,48).forEach { count ->
            DropdownMenuItem(text={Text(stringResource(R.string.wx_range,count))},onClick={expanded=false;onRange(count)})
        } }
    }
}

@Composable internal fun HourChart(points:List<WeatherHour>,locale:Locale,use24:Boolean) {
    if(points.isEmpty()) return
    val fg=if(LocalDarkMode.current) Color(0xffffb548) else MaterialTheme.colorScheme.primary; val reduce=LocalMotionPolicy.current.reduceMotion
    var drawn by remember(points) { mutableStateOf(false) }; LaunchedEffect(points){drawn=true}
    val reveal by animateFloatAsState(if(drawn || reduce) 1f else 0f, tween(if(reduce) 0 else 280),label="forecast_line")
    val degrees=points.map{it.temperatureC}; val min=degrees.filterNotNull().minOrNull()?:0.0; val max=degrees.filterNotNull().maxOrNull()?:min
    Column(verticalArrangement=Arrangement.spacedBy(3.dp)){
        Row(Modifier.fillMaxWidth()){
            points.forEach { p -> Text(measure(p.temperatureC,"°",locale,0),Modifier.weight(1f),color=ink,textAlign=TextAlign.Center,style=MaterialTheme.typography.labelLarge) }
        }
        Canvas(Modifier.fillMaxWidth().height(26.dp)){
            val step=size.width/points.size
            fun xy(i:Int,v:Double):Offset {
                val y=if(max==min) .5f else ((max-v)/(max-min)).toFloat()
                return Offset((i+.5f)*step,size.height*(.16f+.68f*y))
            }
            degrees.forEachIndexed { idx,v -> if(v!=null){
                val c=xy(idx,v)
                degrees.getOrNull(idx-1)?.let { p -> val before=xy(idx-1,p)
                    drawLine(fg.copy(alpha=.75f*reveal),before,c,1.5.dp.toPx(),StrokeCap.Round) }
                drawCircle(fg.copy(alpha=reveal),2.6.dp.toPx(),c)
            } }
        }
        Row(Modifier.fillMaxWidth()){
            points.forEach { p -> Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally){
                WeatherVisualIcon(p.condition,p.isDay,Modifier.size(23.dp)); Hint(timeLabel(p.time,locale,use24))
            } }
        }
    }
}
