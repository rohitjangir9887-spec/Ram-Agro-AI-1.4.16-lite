package com.ramagro.ai.ui

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ramagro.ai.FarmServices
import com.ramagro.ai.FarmPhotoGrants
import com.ramagro.ai.data.local.*
import com.ramagro.ai.data.model.*
import com.ramagro.ai.FarmForecastCatalog
import com.ramagro.ai.FarmPublicArea
import com.ramagro.ai.FarmPublicAreaMode
import com.ramagro.ai.FarmPublicAreaLookup
import com.ramagro.ai.FarmHostSetup
import com.ramagro.ai.data.repository.AgriRepository
import com.ramagro.ai.data.seed.AgriData
import com.ramagro.ai.ui.screens.normalizedSowingDateForSave
import com.ramagro.ai.ui.screens.normalizedFarmCropForSave
import com.ramagro.ai.ui.screens.normalizedMapCropForSave
import com.ramagro.ai.util.AlertNotifier
import com.ramagro.ai.util.GeoMath
import com.ramagro.ai.util.TtsHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.max
import kotlin.math.roundToInt

class MainViewModel(application: Application, private val saved: androidx.lifecycle.SavedStateHandle) : AndroidViewModel(application) {
    val repo: AgriRepository = FarmServices.get(application)
    val tts = TtsHelper(application)
    private val json = Json { ignoreUnknownKeys = true }

    val prefs: StateFlow<UserPrefs> = repo.prefs.prefsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPrefs())

    val farms: StateFlow<List<FarmEntity>> = repo.farmsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val diary: StateFlow<List<DiaryEntity>> = repo.diaryFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val reports: StateFlow<List<ScanReport>> = repo.reportsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val userPestReports: StateFlow<List<PestRadarReport>> = repo.pestReportsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val plots: StateFlow<List<PlotEntity>> = repo.plotsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val tokens: StateFlow<List<TokenEntity>> = repo.tokensFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val calculations: StateFlow<List<CalculationEntity>> = repo.calculationsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val grainLogs: StateFlow<List<GrainLogEntity>> = repo.grainLogsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notifications: StateFlow<List<NotificationEntity>> = repo.notificationsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val unreadCount: StateFlow<Int> = repo.unreadCountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val _publicArea = MutableStateFlow(FarmPublicArea.empty())
    internal val publicArea: StateFlow<FarmPublicArea> = _publicArea.asStateFlow()

    private val hasPlace: Boolean get() = _publicArea.value.townIndex != null
    private var consentForce = false
    private var authorizedHostWeatherTown: String? = null
    private var weatherBeforeRequest: WeatherData? = null
    private var pendingWeather: kotlinx.coroutines.Job? = null
    private var cachedWeatherJob: kotlinx.coroutines.Job? = null
    private var townPersistenceJob: kotlinx.coroutines.Job? = null
    private var townSelectionRevision = 0L
    private val _weather = MutableStateFlow(WeatherData(status = WeatherLoadStatus.EMPTY))
    val weather: StateFlow<WeatherData> = _weather.asStateFlow()

    private val _isOnline = MutableStateFlow(checkOnline(application))
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private val _forecastConsent = MutableStateFlow<Int?>(null)
    val forecastConsent: StateFlow<Int?> = _forecastConsent.asStateFlow()
    fun dismissForecast() { _forecastConsent.value = null; consentForce = false }
    fun markForecastAge() {
        val data = _weather.value
        if (data.status == WeatherLoadStatus.READY && data.cacheExpiresAtMillis > 0 && System.currentTimeMillis() >= data.cacheExpiresAtMillis) {
            _weather.value = com.ramagro.ai.data.remote.FarmWeatherResponseParser.stale(data, prefs.value.lang)
        }
    }
    fun stopForecastScreen() {
        dismissForecast()
        pendingWeather?.cancel()
        pendingWeather = null
        if (_weather.value.status == WeatherLoadStatus.LOADING) {
            _weather.value = weatherBeforeRequest ?: WeatherData(status = WeatherLoadStatus.EMPTY)
        }
        weatherBeforeRequest = null
        markForecastAge()
    }
    private fun invalidatePlace() {
        cachedWeatherJob?.cancel()
        cachedWeatherJob = null
        stopForecastScreen()
        _weather.value = WeatherData(status = WeatherLoadStatus.EMPTY)
    }

    val savedLocations: StateFlow<List<SavedLocation>> = prefs.map { p ->
        runCatching {
            if (p.savedLocationsJson.isBlank()) emptyList()
            else json.decodeFromString<List<SavedLocation>>(p.savedLocationsJson)
        }.getOrDefault(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val posts = repo.prefs.postsFlow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _activeReport = MutableStateFlow<ScanReport?>(null)
    val selectedReportId = saved.getStateFlow<String?>("selectedReport", null)
    val activeReport = combine(_activeReport, reports, selectedReportId) { recent, items, id ->
        recent?.takeIf { it.id == id } ?: items.firstOrNull { it.id == id }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _toast = MutableStateFlow("")
    val toast: StateFlow<String> = _toast.asStateFlow()




    private val _speakingId = MutableStateFlow<String?>(null)
    val speakingId: StateFlow<String?> = _speakingId.asStateFlow()

    val schemes: List<GovtScheme> = AgriData.OFFLINE_SCHEMES
    val articles: List<AgriArticle> = AgriData.OFFLINE_ARTICLES

    // Screen parameter holders
    var scanMode: String = "disease"
    var scanInitialImage: String = ""
    var scanInitialOfflineReview: Boolean = false
    var mapStartMeasure: Boolean = false
    var calcInitialArea: Double = 1.0
    var tokenPrefill: TokenPrefill? = null
    var initialArticleId: String? = null

    private val cm = application.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { _isOnline.value = checkOnline(application) }
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            _isOnline.value = checkOnline(application)
        }
        override fun onLost(network: Network) { _isOnline.value = checkOnline(application) }
    }

    init {
        viewModelScope.launch {
            try {
                repo.ensureSeeded()
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                showToast(if (prefs.value.lang == "en") "Could not load local references." else "स्थानीय जानकारी नहीं खुली।")
            }
            val stored = repo.prefs.prefsFlow.first()
            if (_publicArea.value.townIndex == null && townSelectionRevision == 0L) FarmForecastCatalog.indexOfPublicId(stored.selectedForecastTownId)?.let {
                selectPublicTown(it, persist = false, language = stored.lang, mode = FarmPublicAreaMode.restored(
                    stored.selectedForecastMode, stored.selectedForecastTownId, FarmHostSetup.lastSharedWeatherTown(getApplication())))
            }
        }
        runCatching { cm?.registerDefaultNetworkCallback(networkCallback) }
    }

    private fun checkOnline(ctx: Context): Boolean = try {
        networkValidated(ctx)
    } catch (_: RuntimeException) { false }

    private fun networkValidated(ctx: Context): Boolean {
        val mgr = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = mgr.activeNetwork ?: return false
        val caps = mgr.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun showToast(msg: String) {
        viewModelScope.launch {
            _toast.value = msg
            delay(2600)
            if (_toast.value == msg) _toast.value = ""
        }
    }

    // A real embedded activity and its host use the same saved language.
    // Standalone Farm Tools test builds retain their own language preference.
    internal var hostManagesLanguage = false
    fun setLang(lang: String) {
        val code = FarmHostSetup.validLanguage(lang) ?: return
        viewModelScope.launch {
            if (hostManagesLanguage && !withContext(Dispatchers.IO) {
                runCatching { FarmHostSetup.saveLanguage(getApplication(), code) }.getOrDefault(false)
            }) {
                showToast(if (prefs.value.lang == "en") "Could not save language" else "भाषा नहीं सहेजी गई")
                return@launch
            }
            repo.prefs.setLang(code)
            _publicArea.value = _publicArea.value.forLanguage(code)
        }
    }

    fun toggleLang() {
        val current = if (hostManagesLanguage) FarmHostSetup.language(getApplication()) ?: prefs.value.lang
            else prefs.value.lang
        setLang(if (current == "en") "hi" else "en")
    }
    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { repo.prefs.setThemeMode(mode) }
    fun saveFarmerName(name: String) = viewModelScope.launch { repo.prefs.setFarmerName(name.trim()) }
    fun completeOnboarding() = viewModelScope.launch { repo.prefs.setOnboarded(true) }
    suspend fun completeEmbeddedSetup(hostLanguage: String?) {
        repo.prefs.completeEmbeddedSetup(hostLanguage)
        FarmHostSetup.validLanguage(hostLanguage)?.let { lang ->
            _publicArea.value = _publicArea.value.forLanguage(lang)
        }
    }

    fun setBighaConfig(type: String, customSqm: Double = prefs.value.customBighaSqm) {
        viewModelScope.launch { repo.prefs.setBighaConfig(type, customSqm) }
    }

    fun toggleWeatherAlert() = viewModelScope.launch {
        val next = !prefs.value.weatherAlert
        repo.prefs.setWeatherAlert(next)
        showToast(if (prefs.value.lang == "en") {
            if (next) "Weather alert preference enabled" else "Weather alert disabled"
        } else {
            if (next) "मौसम चेतावनी सूचना चालू की गई" else "मौसम चेतावनी सूचना बंद"
        })
    }

    fun saveCurrentLocationAsFavorite() {
        if (!hasPlace) { showToast(if (prefs.value.lang == "en") "Choose a district first" else "पहले ज़िला चुनें"); return }
        viewModelScope.launch {
            val list = savedLocations.value.toMutableList()
            val cur = _publicArea.value.center
            val nm = _publicArea.value.label
            if (list.any { it.name.equals(nm, true) }) {
                showToast(if (prefs.value.lang == "en") "Location already saved" else "यह स्थान पहले से सेव है")
                return@launch
            }
            list.add(SavedLocation("loc_${System.currentTimeMillis()}", nm, cur.lat, cur.lng))
            repo.prefs.setSavedLocationsJson(json.encodeToString(list.takeLast(8)))
            showToast(if (prefs.value.lang == "en") "Saved $nm" else "$nm पसंदीदा स्थानों में जुड़ा")
        }
    }

    fun selectSavedLocation(loc: SavedLocation) {
        val index = FarmForecastCatalog.nearest(GeoPoint(loc.lat, loc.lng))
        if (index != null) selectPublicTown(index)
        else showToast(if (prefs.value.lang == "en") "Saved area is outside the public directory. Choose a town." else "सहेजा क्षेत्र सूची में नहीं है। नगर चुनें।")
    }

    fun removeSavedLocation(id: String) {
        viewModelScope.launch {
            val next = savedLocations.value.filterNot { it.id == id }
            repo.prefs.setSavedLocationsJson(json.encodeToString(next))
        }
    }

    fun selectRegionPreset(preset: RegionPreset) {
        FarmForecastCatalog.indexOf(preset)?.let { selectPublicTown(it) }
    }

    internal fun selectSavedFieldPublicTown(index: Int): Boolean {
        if (FarmForecastCatalog.at(index) == null) return false
        selectPublicTown(index, mode = FarmPublicAreaMode.SAVED_FIELD)
        return _publicArea.value.townIndex == index && _publicArea.value.mode == FarmPublicAreaMode.SAVED_FIELD
    }

    private fun selectPublicTown(index: Int, persist: Boolean = true, language: String = prefs.value.lang,
        mode: FarmPublicAreaMode = FarmPublicAreaMode.CHOSEN_TOWN) {
        val preset = FarmForecastCatalog.at(index) ?: return
        val next = FarmPublicArea.select(index, language, mode) ?: return
        // Choosing a new public area cannot leave a different town's alerts armed.
        // Hydrating a stored area doesn't change the user's alert decision.
        if (persist && !disableScheduledAlertForChangedArea(next.publicId)) return
        townSelectionRevision++
        if (_publicArea.value.townIndex != index) invalidatePlace()
        _publicArea.value = next
        if (persist) {
            // Legacy marker retained for old installations; new origin+ID stored atomically.
            FarmHostSetup.recordSharedWeatherTown(getApplication(), preset.publicId.takeIf { mode == FarmPublicAreaMode.SHARED_WEATHER })
            townPersistenceJob?.cancel()
            townPersistenceJob = viewModelScope.launch {
                try { repo.prefs.setSelectedForecastTown(preset.publicId, mode.name) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) {
                    showToast(if (language == "en") "Could not save this town. Check storage and retry." else "नगर सेव नहीं हुआ। स्टोरेज जाँचें और फिर कोशिश करें।")
                }
            }
        }
        // Restore dated local forecast on restart/selection without network or new location consent.
        cachedWeatherJob?.cancel()
        cachedWeatherJob = viewModelScope.launch {
            try {
                val cached = repo.api.cachedCityForecast(index, language)
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (_publicArea.value.townIndex == index && _weather.value.status == WeatherLoadStatus.EMPTY && cached != null)
                    _weather.value = cached.copy(publicTownId = preset.publicId)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
              catch (_: Exception) { /* Missing/corrupt local cache is an honest empty state. */ }
        }
    }

    /** Restore only the already-saved local Home area; no GPS or service request.
     * When the host explicitly has no saved weather place, forget only a matching
     * previously inherited native town. An independent map choice remains local.
     * The caller supplies null only after reading actual host preferences, never
     * just because a screen stopped or an attempted read has not completed. */
    suspend fun hydrateSavedHostTown(publicId: String?): Boolean {
        val before = _publicArea.value.townIndex
        val previousRevision = townSelectionRevision
        val stored = repo.prefs.prefsFlow.first()
        // Do not race an explicit choice while initial preferences are hydrating, including
        // a user reselecting the same town (which clears host provenance).
        if (townSelectionRevision != previousRevision &&
            (_publicArea.value.townIndex == before || _publicArea.value.townIndex !=
                FarmForecastCatalog.indexOfPublicId(stored.selectedForecastTownId))) return false
        val nativeId = _publicArea.value.townIndex?.let(FarmForecastCatalog::at)?.publicId
            ?: FarmForecastCatalog.indexOfPublicId(stored.selectedForecastTownId)?.let(FarmForecastCatalog::at)?.publicId
        val currentMode = _publicArea.value.mode.takeIf { _publicArea.value.publicId == nativeId }
            ?: FarmPublicAreaMode.restored(stored.selectedForecastMode, nativeId, FarmHostSetup.lastSharedWeatherTown(getApplication()))
        val inheritedId = nativeId.takeIf { currentMode == FarmPublicAreaMode.SHARED_WEATHER }
        if (publicId == null) {
            if (!com.ramagro.ai.FarmSharedWeatherPolicy.shouldClearInheritedTown(null, nativeId, inheritedId)) return false
            // A forgotten inherited area must revoke its schedule before hiding it.
            disableScheduledAlertForChangedArea(null)
            townSelectionRevision++
            val revision = townSelectionRevision
            invalidatePlace()
            _publicArea.value = FarmPublicArea.empty()
            townPersistenceJob?.cancel()
            townPersistenceJob = viewModelScope.launch {
                try {
                    repo.prefs.setSelectedForecastTown("", FarmPublicAreaMode.NONE.name)
                    if (townSelectionRevision == revision)
                        com.ramagro.ai.FarmHostSetup.recordSharedWeatherTown(getApplication(), null)
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) {
                    showToast(if (stored.lang == "en") "Could not forget the shared area. Retry." else "साझा क्षेत्र हटाया नहीं गया। फिर कोशिश करें।")
                }
            }
            return true
        }
        val index = FarmForecastCatalog.indexOfPublicId(publicId) ?: return false
        if (!com.ramagro.ai.FarmSharedWeatherPolicy.canInheritHostTown(publicId, nativeId, inheritedId)) return false
        if (_publicArea.value.townIndex != index) selectPublicTown(index, language = stored.lang, mode = FarmPublicAreaMode.SHARED_WEATHER)
        else if (_publicArea.value.mode == FarmPublicAreaMode.SHARED_WEATHER)
            FarmHostSetup.recordSharedWeatherTown(getApplication(), publicId)
        return _publicArea.value.publicId == publicId
    }

    /** Explicit local reuse from the saved Home weather selection, never a new location acquisition. */
    fun selectSavedHostTown(publicId: String): Boolean {
        val index = FarmForecastCatalog.indexOfPublicId(publicId) ?: return false
        selectPublicTown(index, mode = FarmPublicAreaMode.SHARED_WEATHER)
        return _publicArea.value.publicId == publicId && _publicArea.value.mode == FarmPublicAreaMode.SHARED_WEATHER
    }

    fun toggleFavorite(key: String) = viewModelScope.launch { repo.prefs.toggleFavorite(key) }
    fun toggleSavedScheme(id: String) = viewModelScope.launch {
        val added = repo.prefs.toggleSavedScheme(id)
        val en = prefs.value.lang == "en"
        showToast(if (added) (if (en) "Scheme saved" else "योजना सेव हुई") else (if (en) "Removed" else "सेव से हटाई गई"))
    }
    fun togglePostLike(id: String) = viewModelScope.launch { repo.prefs.togglePostLike(id) }

    fun refreshWeather(showFeedback: Boolean, force: Boolean = true) {
        val city = _publicArea.value.townIndex
        if (city == null) {
            if (showFeedback) showToast(if (prefs.value.lang == "en") "Choose a town or use approximate GPS first" else "पहले नगर चुनें या अनुमानित GPS लें")
            return
        }
        if (pendingWeather?.isActive == true) return
        if (canAutoLoadForecast(city)) {
            dismissForecast()
            loadCityForecast(city, force)
        } else {
            stopForecastScreen()
            consentForce = force
            _forecastConsent.value = city
        }
    }

    /** Only the affirmative button in the visible consent dialog calls this. */
    fun confirmCityForecast(city: Int) {
        if (city != _forecastConsent.value || city != _publicArea.value.townIndex) return
        val force = consentForce
        val publicId = FarmForecastCatalog.at(city)?.publicId ?: return
        com.ramagro.ai.FarmHostSetup.recordWeatherDecision(getApplication(), publicId, com.ramagro.ai.FarmForecastDecision.Allowed)
        dismissForecast()
        loadCityForecast(city, force)
    }

    private fun canAutoLoadForecast(city: Int): Boolean {
        val publicId = FarmForecastCatalog.at(city)?.publicId ?: return false
        return com.ramagro.ai.FarmSharedWeatherPolicy.canAutoLoad(
            authorizedHostWeatherTown, publicId, com.ramagro.ai.FarmHostSetup.weatherDecision(getApplication(), publicId))
    }

    private fun disableScheduledAlertForChangedArea(nextPublicId: String?): Boolean {
        val context = getApplication<Application>()
        val bound = com.ramagro.ai.ScheduledWeatherAlertSettings.read(context).publicTownId
        if (bound == null || bound == nextPublicId) return true
        val saved = com.ramagro.ai.ScheduledWeatherAlertSettings.setEnabled(context, false, null, null)
        if (!saved) showToast(if (prefs.value.lang == "en") "Could not disable the previous town's alerts. Try again." else "पिछले नगर की चेतावनी बंद नहीं हुई। फिर कोशिश करें।")
        return saved
    }

    /** Explicit Keep offline blocks automatic requests, including a matching host selection.
     * Cached local data can remain visible but never be mislabeled as live. */
    fun keepTownOffline(city: Int? = _publicArea.value.townIndex) {
        if (city == null || city != _publicArea.value.townIndex) return
        val id = FarmForecastCatalog.at(city)?.publicId ?: return
        // Offline always wins; persist it even if separate schedule cancellation fails.
        com.ramagro.ai.FarmHostSetup.recordWeatherDecision(getApplication(), id, com.ramagro.ai.FarmForecastDecision.Offline)
        if (com.ramagro.ai.ScheduledWeatherAlertSettings.read(getApplication()).publicTownId == id)
            disableScheduledAlertForChangedArea(null)
        stopForecastScreen()
        if (_weather.value.status == WeatherLoadStatus.READY) _weather.value = _weather.value.copy(live = false)
    }

    fun updateSharedHostWeatherTown(publicId: String?) {
        val changed = authorizedHostWeatherTown != publicId
        authorizedHostWeatherTown = publicId
        if (changed && _publicArea.value.townIndex?.let { !canAutoLoadForecast(it) } == true) {
            stopForecastScreen()
            if (_weather.value.status == WeatherLoadStatus.READY) _weather.value = _weather.value.copy(live = false)
        }
    }

    /** Called only from a visible Home/Weather screen. No new GPS or permission prompt. */
    fun refreshPreviouslyAuthorizedForecast() {
        val city = _publicArea.value.townIndex ?: return
        if (!canAutoLoadForecast(city) || pendingWeather?.isActive == true || _forecastConsent.value != null) return
        loadCityForecast(city, force = false, showFeedback = false)
    }

    fun refreshSharedHostForecast(hostPublicId: String) {
        updateSharedHostWeatherTown(hostPublicId)
        refreshPreviouslyAuthorizedForecast()
    }

    private fun loadCityForecast(city: Int, force: Boolean, showFeedback: Boolean = true) {
        val publicId = FarmForecastCatalog.at(city)?.publicId ?: return
        pendingWeather?.cancel()
        val previous = _weather.value.takeIf { it.status == WeatherLoadStatus.READY }
        weatherBeforeRequest = previous
        _weather.value = previous?.copy(status = WeatherLoadStatus.LOADING)
            ?: WeatherData(status = WeatherLoadStatus.LOADING, publicTownId = publicId)
        pendingWeather = viewModelScope.launch {
            val lang = prefs.value.lang
            try {
                val cached = repo.api.cachedCityForecast(city, lang)
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (city != _publicArea.value.townIndex) return@launch
                if (cached != null) {
                    weatherBeforeRequest = cached.copy(publicTownId = publicId)
                    _weather.value = cached.copy(status = WeatherLoadStatus.LOADING, publicTownId = publicId)
                }
                val result = repo.api.fetchCityForecast(city, lang, forceRefresh = force, networkValidated = checkOnline(getApplication()))
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (city != _publicArea.value.townIndex) return@launch
                _weather.value = result.copy(publicTownId = publicId)
                weatherBeforeRequest = null
                if (showFeedback) showToast(when {
                    result.status == WeatherLoadStatus.ERROR -> result.errorMessage
                    result.isStale -> if (lang == "en") "Showing dated cached forecast" else "सहेजा पुराना पूर्वानुमान दिख रहा है"
                    !result.live -> if (lang == "en") "Showing recent cached forecast" else "हाल का सहेजा पूर्वानुमान"
                    else -> if (lang == "en") "Open-Meteo forecast updated" else "Open-Meteo पूर्वानुमान अपडेट हुआ"
                })
                val warnings = com.ramagro.ai.FarmWeatherNoticePolicy.eligibleWarnings(result, prefs.value.weatherAlert, System.currentTimeMillis())
                val today = GeoMath.todayIstDate()
                for (w in warnings) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    if (!prefs.value.weatherAlert || city != _publicArea.value.townIndex || !canAutoLoadForecast(city)) break
                    val id = FarmForecastCatalog.at(city)?.publicId ?: break
                    val key = "wx_pub_${id}_${w.id}_$today"
                    val legacy = "wx_${city}_${w.id}_$today"
                    // Save an honest local inbox entry even when Android notifications are disabled.
                    // The database deduplication transaction prevents duplicate concurrent refreshes.
                    if (repo.insertDedupedNotification("weather", w.title, w.detail, key, legacy)) {
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        if (prefs.value.weatherAlert && city == _publicArea.value.townIndex && canAutoLoadForecast(city))
                            AlertNotifier.showLocalAlert(getApplication(), key.hashCode(), w.title, w.detail)
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
              catch (_: Exception) {
                if (city == _publicArea.value.townIndex) _weather.value = (weatherBeforeRequest ?: previous)?.let { com.ramagro.ai.data.remote.FarmWeatherResponseParser.stale(it, lang) }
                    ?: WeatherData(status = WeatherLoadStatus.ERROR, publicTownId = publicId, errorMessage = if (lang == "en") "Forecast unavailable. Retry or choose another town." else "पूर्वानुमान उपलब्ध नहीं। दोबारा कोशिश करें या नगर चुनें।")
                weatherBeforeRequest = null
            }
        }
    }

    /** Approximate GPS stays local; it only proposes a public town, never a request with device coordinates. */
    fun updateCoords(lat: Double, lng: Double, accuracyM: Float? = null, notify: Boolean = true): Boolean {
        if (!GeoMath.isValidCoordinate(lat, lng) || (lat == 0.0 && lng == 0.0)) {
            if (notify) showToast(if (prefs.value.lang == "en") "No valid location fix. Choose a town manually." else "सही GPS नहीं मिला। नगर चुनें।")
            return false
        }
        val (coarseLat, coarseLng) = GeoMath.fuzzCoordinateForPrivacy(lat, lng)
        val index = FarmForecastCatalog.nearest(GeoPoint(coarseLat, coarseLng))
        if (index == null) {
            if (notify) showToast(if (prefs.value.lang == "en") "No listed town within 75 km. Choose a town manually." else "75 किमी में सूचीबद्ध नगर नहीं मिला। नगर चुनें।")
            return false
        }
        selectPublicTown(index, mode = FarmPublicAreaMode.NEARBY_DEVICE)
        if (_publicArea.value.townIndex != index) return false
        if (notify) showToast(if (prefs.value.lang == "en") "Nearby public town selected. Approve an optional forecast." else "पास का सार्वजनिक नगर चुना। पूर्वानुमान के लिए अनुमति दें।")
        return true
    }

    fun searchLocation(query: String): Boolean {
        val index = FarmForecastCatalog.search(query)
        if (index != null) { selectPublicTown(index); return _publicArea.value.townIndex == index }
        showToast(if (prefs.value.lang == "en") "Choose a matching town from the offline directory." else "ऑफ़लाइन सूची से सही नगर चुनें।")
        return false
    }

    fun deleteFarmerPestReport(id: String) {
        viewModelScope.launch {
            repo.deletePestReport(id)
            showToast(if (prefs.value.lang == "en") "Report deleted & consent withdrawn" else "रिपोर्ट हटाई गई व सहमति वापस ली गई")
        }
    }

    // Speaking helper
    fun toggleSpeak(id: String, text: String) {
        if (_speakingId.value == id) {
            tts.stop()
            _speakingId.value = null
            return
        }
        _speakingId.value = id
        tts.speak(text, prefs.value.lang, unavailable = {
            showToast(if (prefs.value.lang == "en") "Voice is unavailable in Ram Agro AI." else "Ram Agro AI में आवाज़ उपलब्ध नहीं है।")
        }) {
            _speakingId.value = null
        }
    }

    fun stopSpeaking() {
        tts.stop()
        _speakingId.value = null
    }

    fun openReport(report: ScanReport) { _activeReport.value = report; saved["selectedReport"] = report.id }

    suspend fun analyzeAndSaveScan(mode: String, crop: String, part: String, imagePath: String, publicAreaLabel: String = ""): ScanReport {
        val cleanCrop = if (crop == "अन्य / पक्का नहीं") "" else crop
        val report = com.ramagro.ai.withOwnedReportPhoto(getApplication(), imagePath, repo::isReportPhotoReferenced) { retained ->
            repo.analyzePlantOffline(mode, cleanCrop, part, retained, publicAreaLabel).also { repo.saveReport(it) }
        }
        openReport(report)
        return report
    }

    fun saveReport(report: ScanReport) = viewModelScope.launch {
        repo.saveReport(report)
        showToast(if (prefs.value.lang == "en") "Report saved offline" else "रिपोर्ट सेव हो गई")
    }

    fun deleteReport(id: String) = viewModelScope.launch {
        repo.deleteReport(id)
        if (saved.get<String>("selectedReport") == id) { saved.set<String?>("selectedReport", null); _activeReport.value = null }
        showToast(if (prefs.value.lang == "en") "Report deleted" else "रिपोर्ट हटाई गई")
    }

    // Farms & Diary
    suspend fun addFarm(name: String, crop: String, bigha: Double, sowingDate: String, notes: String = "", source: String = "manual", plotCode: String = ""): Boolean {
        return try {
            val normalizedCrop = normalizedFarmCropForSave(crop)
            val normalizedDate = normalizedSowingDateForSave(sowingDate)
            if (normalizedCrop == null || normalizedDate == null) {
                showToast(if (prefs.value.lang == "en") "Enter a valid crop and sowing date, or leave the date blank."
                    else "सही फ़सल और बुवाई तिथि दें, या तिथि खाली छोड़ें।")
                return false
            }
            val factor = GeoMath.sqmPerBigha(prefs.value.bighaType, prefs.value.customBighaSqm)
            val squareMetres = bigha * factor
            if (!squareMetres.isFinite() || squareMetres < 1.0 || squareMetres > Int.MAX_VALUE) {
                showToast(if (prefs.value.lang == "en") "Enter a valid positive field area." else "खेत का मान्य धनात्मक क्षेत्रफल दर्ज करें।")
                return false
            }
            check(repo.saveFarm(
                FarmEntity(
                    name = name.ifBlank { "मेरा खेत ${farms.value.size + 1}" },
                    crop = normalizedCrop,
                    areaBigha = bigha,
                    areaAcre = squareMetres / 4046.8564,
                    areaHectare = squareMetres / 10000.0,
                    areaSqm = squareMetres.roundToInt(),
                    plotCode = plotCode,
                    sowingDate = normalizedDate,
                    notes = notes.trim(),
                    source = source,
                    createdAt = repo.nowIso()
                )
            ) > 0)
            showToast(if (prefs.value.lang == "en") "Farm saved offline" else "खेत सेव हो गया")
            true
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            showToast(if (prefs.value.lang == "en") "Farm not saved. Your entries are still here; try again." else "खेत सेव नहीं हुआ। विवरण यहीं हैं, फिर कोशिश करें।")
            false
        }
    }

    suspend fun updateFarmCrop(id: Long, crop: String, sowing: String): Boolean = try {
        val value = requireNotNull(normalizedFarmCropForSave(crop))
        val date = requireNotNull(normalizedSowingDateForSave(sowing))
        check(repo.updateFarmCrop(id, value, date))
        showToast(if (prefs.value.lang == "en") "Crop saved offline" else "फसल सेव हो गई")
        true
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) {
        showToast(if (prefs.value.lang == "en") "Crop not saved. Check the name and date." else "फसल सेव नहीं हुई। नाम और तारीख जाँचें।")
        false
    }

    fun deleteFarm(id: Long) = viewModelScope.launch {
        repo.deleteFarm(id)
        showToast(if (prefs.value.lang == "en") "Farm deleted" else "खेत हटाया गया")
    }

    suspend fun addDiaryEntry(farmId: Long?, activity: String, note: String): Boolean = try {
        check(repo.saveDiaryForFarm(farmId, activity, note.trim().ifBlank { activity },
            GeoMath.todayIstDate(), repo.nowIso()) > 0)
        showToast(if (prefs.value.lang == "en") "Diary entry saved" else "डायरी में दर्ज हो गया")
        true
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) {
        showToast(if (prefs.value.lang == "en") "Diary not saved. Your note is still here; try again." else "डायरी सेव नहीं हुई। नोट यहीं है, फिर कोशिश करें।")
        false
    }

    fun deleteDiaryEntry(id: Long) = viewModelScope.launch { repo.deleteDiary(id) }

    // Map Plot Save (preserves polygon JSON & perimeter)
    suspend fun savePlotAndFarm(name: String, crop: String, sowingDate: String, notes: String, points: List<GeoPoint>, area: FieldAreaResult): String? {
        if (!GeoMath.validatePolygon(points, prefs.value.lang).isValid || area.sqm <= 0) {
            showToast(if (prefs.value.lang == "en") "A valid field outline is required." else "खेत की सही सीमा बनाएं।")
            return null
        }
        val normalizedCrop = normalizedMapCropForSave(crop)
        val normalizedDate = normalizedSowingDateForSave(sowingDate)
        if (normalizedCrop == null || normalizedDate == null) {
            showToast(if (prefs.value.lang == "en") "Enter a valid crop name and sowing date, or leave either blank."
                else "सही फ़सल और बुवाई तिथि दें, या इनमें से कोई भी खाली छोड़ें।")
            return null
        }
        val code = "PLOT-${(10000..89999).random()}"
        val finalName = name.ifBlank { "खेत $code" }
        val polyJson = if (points.size >= 3) GeoMath.exportGeoJson(finalName, normalizedCrop, points) else ""
        return try {
            repo.savePlotAndFarm(
                PlotEntity(
                    plotCode = code, name = finalName, crop = normalizedCrop,
                    areaBigha = area.bigha, areaAcre = area.acre, createdAt = repo.nowIso()
                ),
                FarmEntity(
                    name = finalName, crop = normalizedCrop,
                    areaBigha = area.sqm / GeoMath.sqmPerBigha(prefs.value.bighaType, prefs.value.customBighaSqm),
                    areaAcre = area.acre, areaHectare = area.hectare, areaSqm = area.sqm,
                    plotCode = code, sowingDate = normalizedDate, notes = notes.trim(),
                    polygonJson = polyJson, perimeterM = area.perimeterM,
                    source = "gps", createdAt = repo.nowIso()
                )
            )
            showToast(if (prefs.value.lang == "en") "Farm & Plot saved offline" else "खेत व Plot ऑफ़लाइन सेव हुआ")
            code
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            showToast(if (prefs.value.lang == "en") "Plot not saved. Your details are still here; try again." else "खेत का नक्शा सेव नहीं हुआ। विवरण यहीं हैं, फिर कोशिश करें।")
            null
        }
    }

    // Calculators
    fun saveFertilizerCalc(res: FertilizerResult, cropHi: String) = viewModelScope.launch {
        repo.saveCalculation(
            CalculationEntity(
                type = "npk", crop = cropHi, area = res.area, unitLabel = res.unitLabel,
                ureaKg = res.ureaKg, dapKg = res.dapKg, mopKg = res.mopKg, createdAt = repo.nowIso()
            )
        )
        showToast(if (prefs.value.lang == "en") "Calculation saved offline" else "खाद गणना सेव हो गई")
    }

    fun saveGrainLog(crop: String, bigha: Double, seedKg: Double, totalSeeds: Int) = viewModelScope.launch {
        try {
            check(repo.saveGrainLog(
                GrainLogEntity(crop = crop, areaBigha = bigha, seedKg = seedKg, totalSeeds = totalSeeds, createdAt = repo.nowIso())
            ) > 0)
            showToast(if (prefs.value.lang == "en") "Seed calculation saved offline" else "दाना हिसाब ऑफ़लाइन सेव हुआ")
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            showToast(if (prefs.value.lang == "en") "Seed calculation not saved. Retry." else "बीज हिसाब सेव नहीं हुआ। फिर कोशिश करें।")
        }
    }

    // Token
    suspend fun createLocalToken(
        crop: String, landArea: Double, unit: String, fertilizerName: String, bags: Int, dealerName: String, dealerAddress: String
    ): TokenEntity? {
        if (crop.isBlank() || fertilizerName.isBlank() || !landArea.isFinite() || landArea <= 0 || landArea > 100_000 || bags !in 1..100_000) return null
        val entry = TokenEntity(
            tokenCode = "LOCAL-${java.util.UUID.randomUUID().toString().take(8).uppercase(java.util.Locale.ROOT)}",
            farmerName = prefs.value.farmerName.ifBlank { if (prefs.value.lang == "en") "Farmer" else "किसान" },
            crop = crop.trim().take(80), landArea = landArea, unit = unit, fertilizerName = fertilizerName.trim().take(100),
            bags = bags, dealerName = dealerName.trim().take(120), dealerAddress = dealerAddress.trim().take(160),
            status = "स्थानीय पर्ची (बुकिंग नहीं)", createdAt = repo.nowIso()
        )
        return try {
            val id = repo.saveToken(entry)
            showToast(if (prefs.value.lang == "en") "Local QR slip saved" else "स्थानीय QR पर्ची सहेजी गई")
            entry.copy(id = id)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
          catch (_: Exception) { showToast(if (prefs.value.lang == "en") "Could not save slip. Retry." else "पर्ची सेव नहीं हुई। दोबारा प्रयास करें।"); null }
    }

    // Community
    fun addCommunityPost(crop: String, title: String, body: String, photoPath: String, publicAreaLabel: String = "") {
        if (title.isBlank()) return
        val newPost = CommunityPost(
            id = "c_${System.currentTimeMillis()}",
            author = prefs.value.farmerName.ifBlank { if (prefs.value.lang == "en") "Farmer" else "किसान" },
            village = publicAreaLabel, crop = crop,
            title = title.trim().take(160), body = body.trim().take(4_000), photoPath = photoPath,
            createdAt = repo.nowIso()
        )
        viewModelScope.launch {
            FarmPhotoGrants.retain(getApplication(), photoPath)
            repo.prefs.editPosts { listOf(newPost) + it }
            showToast(if (prefs.value.lang == "en") "Saved to this device" else "इस फ़ोन पर सेव हो गया")
        }
    }

    fun addCommunityReply(postId: String, text: String) {
        val clean = text.trim()
        if (clean.isBlank()) return
        val author = prefs.value.farmerName.ifBlank { if (prefs.value.lang == "en") "Farmer" else "किसान" }
        viewModelScope.launch {
            repo.prefs.editPosts { posts -> posts.map { p ->
                if (p.id == postId) p.copy(replies = p.replies + CommunityReply("r_${System.currentTimeMillis()}", author, clean.take(2_000)))
                else p
            } }
        }
    }

    fun markAllNotificationsRead() = viewModelScope.launch { repo.markAllNotificationsRead() }

    override fun onCleared() {
        super.onCleared()
        runCatching { cm?.unregisterNetworkCallback(networkCallback) }
        tts.shutdown()
    }
}
