package me.rerere.rikkahub.ui.pages.weather

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.R
import me.rerere.rikkahub.weather.*
import java.util.Locale

/** No fetch until an explicit tap under the source/coordinate disclosure.
 * UI-scoped model estimate is discarded when location changes; no tracking/storage. */
@Composable internal fun AirQualityDetail(place: WeatherPlace?, choose: () -> Unit, locale: Locale, use24: Boolean) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val repo = remember(context) { WeatherAndroid.repository(context) }
    val uri = LocalUriHandler.current
    var selectedRevision by remember(place) { mutableStateOf(repo.selection()) }
    var generation by remember(place) { mutableLongStateOf(0L) }
    var result by remember(place, selectedRevision) { mutableStateOf<AirQualityReport?>(null) }
    var issue by remember(place, selectedRevision) { mutableStateOf<WeatherIssue?>(null) }
    var busy by remember(place, selectedRevision) { mutableStateOf(false) }
    var job by remember(place, selectedRevision) { mutableStateOf<Job?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    DisposableEffect(lifecycle,place,selectedRevision) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) { generation++; job?.cancel(); job=null; busy=false }
            if (event == Lifecycle.Event.ON_RESUME) selectedRevision=repo.selection()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); generation++; job?.cancel() }
    }
    LaunchedEffect(lifecycle, place) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                now = System.currentTimeMillis()
                selectedRevision = repo.selection()
                delay(60_000L)
            }
        }
    }
    Heading(stringResource(R.string.wx_air_quality))
    Text(stringResource(R.string.wx_aqi_disclosure),style=MaterialTheme.typography.bodySmall,color=muted)
    if (place == null) {
        Button(onClick=choose,modifier=Modifier.fillMaxWidth()) { Text(stringResource(R.string.wx_choose)) }
        return
    }
    Text(displayWeatherPlace(place,locale.language),color=ink)
    Button(enabled=!busy,onClick={
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@Button
        val selected = repo.selection()
        if (selected != selectedRevision || selected.place != place) {
            selectedRevision = selected
            return@Button
        }
        val request = ++generation
        job?.cancel(); busy=true; issue=null
        job=scope.launch {
            try {
                val actual=withContext(Dispatchers.IO) { repo.loadAirQuality(place, selected) }
                if (request == generation && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && repo.selection() == selected) {
                    result=actual; now=System.currentTimeMillis()
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (request == generation && repo.selection() == selected)
                    issue=(failure as? WeatherFailure)?.issue ?: WeatherIssue.InvalidData
            }
            finally { if (request == generation) busy=false }
        }
    },modifier=Modifier.fillMaxWidth()) { Text(stringResource(R.string.wx_aqi_load)) }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    issue?.let { Hint(stringResource(it.label())) }
    result?.let { report ->
        WxCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                Heading(stringResource(R.string.wx_aqi_us) + " · " + number(report.usAqi?.toDouble(),locale,0))
                Text("PM2.5 · " + measure(report.pm25," µg/m³",locale),color=ink)
                Text("PM10 · " + measure(report.pm10," µg/m³",locale),color=ink)
                Hint(stringResource(R.string.wx_data_time,timeLabel(report.time,locale,use24))+" · "+report.zone.id)
                if (!report.hasCurrentModelTime(now)) Hint(stringResource(R.string.wx_aqi_old))
                Hint(stringResource(R.string.wx_aqi_model_source))
            }
        }
    }
    TextButton(onClick={runCatching { uri.openUri("https://open-meteo.com/en/docs/air-quality-api") }}) {
        Text(stringResource(R.string.wx_aqi_source_link))
    }
}
