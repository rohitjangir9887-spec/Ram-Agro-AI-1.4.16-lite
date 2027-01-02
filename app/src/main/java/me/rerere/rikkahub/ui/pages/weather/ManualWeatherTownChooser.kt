package me.rerere.rikkahub.ui.pages.weather

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.utils.currentAppLocale
import me.rerere.rikkahub.weather.WeatherAndroid
import me.rerere.rikkahub.weather.WeatherFailure
import me.rerere.rikkahub.weather.WeatherIssue
import me.rerere.rikkahub.weather.WeatherPlace

/** Onboarding fallback: local public directory first, only explicitly submitted unmatched public town/village names are sent.
 * No device location, implicit search, forecast fetch or location permission required. */
@Composable internal fun ManualWeatherTownChooser(
    onDismiss: () -> Unit,
    onChoose: (WeatherPlace) -> Unit,
) {
    val context = LocalContext.current
    val locale = currentAppLocale()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val repo = remember(context) { WeatherAndroid.repository(context) }
    var result by remember { mutableStateOf(PlaceSearchUi()) }
    var lookup by remember { mutableStateOf<Job?>(null) }
    fun reset() {
        lookup?.cancel(); lookup = null
        result = PlaceSearchUi()
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) reset()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); lookup?.cancel() }
    }
    WeatherPlacePicker(
        results = result,
        language = locale.language,
        search = { query, language ->
            reset()
            if (query.trim().length >= 2 && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                result = PlaceSearchUi(searching = true)
                lookup = scope.launch {
                    try {
                        val places = withContext(Dispatchers.IO) { repo.searchWithSource(query, language) }
                        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                            result = PlaceSearchUi(places = places.places, searched = true, offlineDirectory = places.offlineDirectory)
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: WeatherFailure) {
                        result = PlaceSearchUi(searched = true, issue = failure.issue)
                    } catch (_: Exception) {
                        result = PlaceSearchUi(searched = true, issue = WeatherIssue.Network)
                    }
                }
            }
        },
        reset = { reset() },
        onDismiss = { reset(); onDismiss() },
        onChoose = { place ->
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                reset(); onChoose(place)
            }
        },
        allowDeviceLocation = false,
    )
}
