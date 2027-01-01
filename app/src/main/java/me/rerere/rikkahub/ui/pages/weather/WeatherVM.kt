package me.rerere.rikkahub.ui.pages.weather

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.weather.*

internal data class ForecastUi(
    val place: WeatherPlace? = null, val snapshot: WeatherSnapshot? = null,
    val loading: Boolean = false, val issue: WeatherIssue? = null,
    val airQuality: AirQualityReport? = null,
    val airQualityLoading: Boolean = false,
    val airQualityIssue: WeatherIssue? = null,
)
internal data class PlaceSearchUi(
    val places: List<WeatherPlace> = emptyList(), val searching: Boolean = false,
    val searched: Boolean = false, val issue: WeatherIssue? = null,
)

/** No implicit geocoding, GPS or account lookup. Search is explicit and independent of live chat. */
internal class WeatherVM(private val repository: WeatherRepository) : ViewModel() {
    private val forecast = MutableStateFlow(ForecastUi())
    val state: StateFlow<ForecastUi> = forecast.asStateFlow()
    private val placeSearch = MutableStateFlow(PlaceSearchUi())
    val searchState: StateFlow<PlaceSearchUi> = placeSearch.asStateFlow()
    private var lookup: Job? = null
    private var fetch: Job? = null
    private var airFetch: Job? = null
    private var lookupGeneration = 0L
    private var fetchGeneration = 0L
    private var airGeneration = 0L
    private var visibleSelection: WeatherSelection? = null

    init {
        visibleSelection = repository.selection()
        visibleSelection?.place?.let { forecast.value = ForecastUi(place = it) }
    }

    /** Called by the visible page on pause/exit: no socket or search continues in background. */
    fun stopVisibleWork() {
        fetchGeneration++
        fetch?.cancel(); fetch = null
        cancelAirFetch()
        resetSearch()
        forecast.update { it.copy(loading = false) }
    }
    fun resetSearch() {
        lookupGeneration++
        lookup?.cancel(); lookup = null
        placeSearch.value = PlaceSearchUi()
    }
    fun search(query: String, language: String) {
        resetSearch()
        if (query.trim().length < 2) return
        val generation = lookupGeneration
        placeSearch.value = PlaceSearchUi(searching = true)
        lookup = viewModelScope.launch {
            try {
                val found = withContext(Dispatchers.IO) { repository.search(query, language) }
                if (generation == lookupGeneration)
                    placeSearch.value = PlaceSearchUi(places = found, searched = true)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (generation == lookupGeneration)
                    placeSearch.value = PlaceSearchUi(searched = true, issue = (e as? WeatherFailure)?.issue ?: WeatherIssue.InvalidData)
            }
        }
    }

    fun choose(place: WeatherPlace) {
        resetSearch()
        repository.choose(place)
        load(repository.selection(), false)
    }
    /** Home/permission wizard can save an area before or while this page is open. */
    fun restoreSavedPlace() {
        val selected = repository.selection()
        if (selected.place == null) {
            if (forecast.value.place != null) {
                fetchGeneration++
                fetch?.cancel()
                cancelAirFetch()
                visibleSelection = selected
                forecast.value = ForecastUi()
            }
        } else if (selected != visibleSelection || !forecast.value.loading) {
            load(selected, false)
        }
    }
    /** Age visible content without issuing another request. */
    fun markForecastAge(nowMs: Long = System.currentTimeMillis()) {
        val selected = repository.selection()
        if (selected != visibleSelection) {
            // A shared selection may change while this screen remains visible. Old data,
            // especially the separate AQI response, must not follow it to the new place.
            restoreSavedPlace()
            return
        }
        forecast.update { state ->
            val aged = state.snapshot?.ageAt(nowMs)
            state.copy(
                snapshot = aged,
                airQuality = state.airQuality?.takeIf { it.hasCurrentModelTime(nowMs) },
                issue = if (state.snapshot != null && aged == null && !state.loading)
                    state.issue ?: WeatherIssue.InvalidData else state.issue,
            )
        }
    }
    fun refresh() { if (!state.value.loading) load(repository.selection(), true) }

    /** Optional air-quality model request is deliberately an explicit visible-page action,
     * separate from the weather refresh and from Home. Keeps only the selected public-area result
     * in memory, with no serialized AQI history or automatic re-fetch. */
    fun loadAirQuality() {
        val selected = repository.selection()
        val place = selected.place ?: return
        if (selected != visibleSelection || forecast.value.place != place || forecast.value.airQualityLoading) return
        val generation = ++airGeneration
        airFetch?.cancel()
        forecast.update { it.copy(airQualityLoading = true, airQualityIssue = null) }
        fun current() = generation == airGeneration && repository.selection() == selected && visibleSelection == selected
        airFetch = viewModelScope.launch {
            try {
                val actual = withContext(Dispatchers.IO) { repository.loadAirQuality(place, selected) }
                if (current()) forecast.update { it.copy(airQuality = actual, airQualityLoading = false) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (current()) forecast.update { it.copy(
                    airQuality = it.airQuality?.takeIf { aq -> aq.hasCurrentModelTime(System.currentTimeMillis()) },
                    airQualityLoading = false, airQualityIssue = (e as? WeatherFailure)?.issue ?: WeatherIssue.InvalidData,
                ) }
            } finally {
                if (generation == airGeneration && forecast.value.airQualityLoading) {
                    if (!current()) forecast.update { it.copy(airQuality = null, airQualityLoading = false, airQualityIssue = null) }
                    else forecast.update { it.copy(airQualityLoading = false) }
                }
            }
        }
    }

    private fun cancelAirFetch() {
        airGeneration++
        airFetch?.cancel()
        airFetch = null
        forecast.update { it.copy(airQualityLoading = false) }
    }
    fun forget() {
        fetchGeneration++
        fetch?.cancel(); fetch = null
        cancelAirFetch()
        resetSearch()
        repository.forget()
        visibleSelection = repository.selection()
        forecast.value = ForecastUi()
    }
    private fun load(selected: WeatherSelection, force: Boolean) {
        val place = selected.place ?: return
        val generation = ++fetchGeneration
        fetch?.cancel()
        val sameSelection = visibleSelection == selected
        val prior = forecast.value.snapshot?.takeIf { it.place == place && sameSelection }
        if (!sameSelection) cancelAirFetch()
        visibleSelection = selected
        forecast.update { state ->
            if (sameSelection) state.copy(place = place, snapshot = prior, loading = true, issue = null)
            else ForecastUi(place, prior, loading = true)
        }
        fun current() = generation == fetchGeneration && repository.selection() == selected
        fetch = viewModelScope.launch {
            try {
                val cached = withContext(Dispatchers.IO) { repository.cachedHomeSnapshot() }
                if (!current()) return@launch
                if (cached?.place == place) forecast.update { it.copy(place = place, snapshot = cached, loading = true, issue = null) }
                val actual = withContext(Dispatchers.IO) { repository.load(place, forceRefresh = force, selected = selected) }
                if (current()) forecast.update { it.copy(place = place, snapshot = actual, loading = false, issue = null) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (current()) {
                    val fallback = withContext(Dispatchers.IO) {
                        runCatching { repository.cachedHomeSnapshot()?.takeIf { it.place == place } }.getOrNull()
                    }
                    if (current()) forecast.update { it.copy(
                        place = place, snapshot = fallback, loading = false, issue = (e as? WeatherFailure)?.issue ?: WeatherIssue.InvalidData,
                    ) }
                }
            } finally {
                if (generation == fetchGeneration && forecast.value.loading) {
                    val currentSelection = repository.selection()
                    if (currentSelection != selected) {
                        cancelAirFetch()
                        visibleSelection = currentSelection
                        forecast.value = ForecastUi(place = currentSelection.place)
                    } else forecast.update { it.copy(loading = false) }
                }
            }
        }
    }
}
