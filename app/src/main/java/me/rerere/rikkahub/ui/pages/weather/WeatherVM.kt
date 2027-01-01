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
    private var lookupGeneration = 0L
    private var fetchGeneration = 0L
    private var visibleSelection: WeatherSelection? = null

    init {
        visibleSelection = repository.selection()
        visibleSelection?.place?.let { forecast.value = ForecastUi(place = it) }
    }

    /** Called by the visible page on pause/exit: no socket or search continues in background. */
    fun stopVisibleWork() {
        fetchGeneration++
        fetch?.cancel(); fetch = null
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
                visibleSelection = selected
                forecast.value = ForecastUi()
            }
        } else if (selected != visibleSelection || !forecast.value.loading) {
            load(selected, false)
        }
    }
    /** Age visible content without issuing another request. */
    fun markForecastAge(nowMs: Long = System.currentTimeMillis()) {
        forecast.update { state ->
            val aged = state.snapshot?.ageAt(nowMs)
            state.copy(
                snapshot = aged,
                issue = if (state.snapshot != null && aged == null && !state.loading)
                    state.issue ?: WeatherIssue.InvalidData else state.issue,
            )
        }
    }
    fun refresh() { if (!state.value.loading) load(repository.selection(), true) }
    fun forget() {
        fetchGeneration++
        fetch?.cancel(); fetch = null
        resetSearch()
        repository.forget()
        visibleSelection = repository.selection()
        forecast.value = ForecastUi()
    }
    private fun load(selected: WeatherSelection, force: Boolean) {
        val place = selected.place ?: return
        val generation = ++fetchGeneration
        fetch?.cancel()
        val prior = forecast.value.snapshot?.takeIf { it.place == place && visibleSelection == selected }
        visibleSelection = selected
        forecast.value = ForecastUi(place, prior, loading = true)
        fun current() = generation == fetchGeneration && repository.selection() == selected
        fetch = viewModelScope.launch {
            try {
                val cached = withContext(Dispatchers.IO) { repository.cachedHomeSnapshot() }
                if (!current()) return@launch
                if (cached?.place == place) forecast.value = ForecastUi(place, cached, loading = true)
                val actual = withContext(Dispatchers.IO) { repository.load(place, forceRefresh = force, selected = selected) }
                if (current()) forecast.value = ForecastUi(place, actual)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (current()) {
                    val fallback = withContext(Dispatchers.IO) {
                        runCatching { repository.cachedHomeSnapshot()?.takeIf { it.place == place } }.getOrNull()
                    }
                    if (current()) forecast.value = ForecastUi(place, fallback, issue = (e as? WeatherFailure)?.issue ?: WeatherIssue.InvalidData)
                }
            } finally {
                if (generation == fetchGeneration && forecast.value.loading) {
                    val currentSelection = repository.selection()
                    if (currentSelection != selected) {
                        visibleSelection = currentSelection
                        forecast.value = ForecastUi(place = currentSelection.place)
                    } else forecast.update { it.copy(loading = false) }
                }
            }
        }
    }
}
