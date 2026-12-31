package me.rerere.rikkahub.weather

import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import kotlinx.coroutines.CancellationException

/** No account, precise device coordinates, trackers, API secret, or chat content. Public open-access plan is non-commercial and rate-limited. */
internal object WeatherEndpoints {
    const val SOURCE = "https://open-meteo.com/"
    const val PLACES_SOURCE = "https://www.geonames.org/"
    const val LICENSE = "https://creativecommons.org/licenses/by/4.0/"
    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")
    fun search(query: String, language: String): String? {
        val term = query.trim().take(100)
        if (term.length < 2 || term.any { it.isISOControl() }) return null
        val lang = language.lowercase(Locale.ROOT).takeIf { Regex("[a-z]{2,3}").matches(it) } ?: "en"
        return "https://geocoding-api.open-meteo.com/v1/search?name=${enc(term)}&count=6&language=$lang&format=json"
    }
    fun airQuality(p: WeatherPlace) =
        "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${p.latitude}&longitude=${p.longitude}" +
            "&current=us_aqi,pm2_5,pm10&timezone=auto&forecast_days=1"
    fun forecast(p: WeatherPlace) =
        "https://api.open-meteo.com/v1/forecast?latitude=${p.latitude}&longitude=${p.longitude}" +
        "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,wind_speed_10m,soil_moisture_0_to_1cm,soil_moisture_1_to_3cm,soil_moisture_3_to_9cm,soil_moisture_9_to_27cm,soil_moisture_27_to_81cm,soil_temperature_0cm,soil_temperature_6cm,soil_temperature_18cm,soil_temperature_54cm,wind_gusts_10m,wind_direction_10m" +
        "&hourly=temperature_2m,relative_humidity_2m,precipitation,precipitation_probability,weather_code,wind_speed_10m,is_day,uv_index" +
        "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,precipitation_probability_max,precipitation_sum,uv_index_max,et0_fao_evapotranspiration" +
        "&temperature_unit=celsius&wind_speed_unit=kmh&precipitation_unit=mm&timezone=auto&forecast_days=7"
}

internal fun interface WeatherTransport { suspend fun read(url: String): String }
internal data class StoredWeather(val place: WeatherPlace, val receivedAt: Long, val body: String)
internal interface WeatherStore {
    fun selected(): WeatherPlace?
    fun select(place: WeatherPlace)
    fun read(): StoredWeather?
    fun write(value: StoredWeather)
    fun clear()
}
enum class WeatherOrigin { Network, RecentCache, OfflineCache }
data class WeatherSnapshot(
    val place: WeatherPlace, val report: WeatherReport, val fetchedAtMs: Long, val origin: WeatherOrigin, val refreshIssue: WeatherIssue? = null,
)

/** Model time and download time are distinct. An old provider payload must not extend freshness. */
internal fun WeatherReport.hasCurrentModelTime(nowMs: Long): Boolean {
    val modelMs = now.time.atZone(zone).toInstant().toEpochMilli()
    return modelMs in (nowMs - 2 * 60 * 60 * 1000L)..(nowMs + 30 * 60 * 1000L)
}

internal fun WeatherSnapshot.ageAt(nowMs: Long): WeatherSnapshot? {
    if (fetchedAtMs !in (nowMs - 48 * 60 * 60 * 1000L)..nowMs) return null
    return if (origin == WeatherOrigin.OfflineCache || nowMs - fetchedAtMs >= 15 * 60 * 1000L ||
        !report.hasCurrentModelTime(nowMs)) copy(origin = WeatherOrigin.OfflineCache) else this
}

internal class WeatherRepository(private val wire: WeatherTransport, private val store: WeatherStore, private val clock: () -> Long = System::currentTimeMillis) {
    companion object {
        private const val FRESH_MS = 15 * 60 * 1000L
        private const val MAX_OFFLINE_MS = 48 * 60 * 60 * 1000L
        private const val MIN_REFRESH_MS = 30 * 1000L
    }
    fun selectedPlace() = store.selected()
    /** Home reads a recent, explicitly selected city's cache only. No transport call. */
    fun recentHomeSnapshot(): WeatherSnapshot? {
        val now = clock()
        val place = store.selected() ?: return null
        val entry = store.read()?.takeIf { it.place == place && it.receivedAt in (now - FRESH_MS)..now } ?: return null
        return try { WeatherSnapshot(place, WeatherJson.forecast(entry.body), entry.receivedAt, WeatherOrigin.RecentCache).ageAt(now)?.takeIf { it.origin == WeatherOrigin.RecentCache } }
        catch (_: WeatherFailure) { null }
    }

    /** Display an honestly labelled stored report immediately while the network refreshes. */
    fun cachedHomeSnapshot(): WeatherSnapshot? {
        val now = clock()
        val place = store.selected() ?: return null
        val entry = store.read()?.takeIf { it.place == place && it.receivedAt in (now - MAX_OFFLINE_MS)..now } ?: return null
        val origin = if (now - entry.receivedAt <= FRESH_MS) WeatherOrigin.RecentCache else WeatherOrigin.OfflineCache
        return try { WeatherSnapshot(place, WeatherJson.forecast(entry.body), entry.receivedAt, origin).ageAt(now) }
        catch (_: WeatherFailure) { null }
    }

    /** Refresh only a previously selected public/coarse place, while the caller is in the foreground. */
    suspend fun refreshSelectedHome(forceRefresh: Boolean = false): WeatherSnapshot? {
        val place = store.selected() ?: return null
        if (!forceRefresh) recentHomeSnapshot()?.let { return it }
        return try {
            val snapshot = load(place, forceRefresh)
            snapshot.takeIf { store.selected() == place && (forceRefresh || it.origin != WeatherOrigin.OfflineCache) }
        } catch (_: WeatherFailure) { null }
    }

    fun choose(place: WeatherPlace) = store.select(place)
    fun forget() = store.clear()

    suspend fun search(query: String, language: String): List<WeatherPlace> {
        val url = WeatherEndpoints.search(query, language) ?: return emptyList()
        return try { WeatherJson.places(wire.read(url)) } catch (e: WeatherFailure) { throw e }
        catch (e: IOException) { throw WeatherFailure(WeatherIssue.Network) }
    }

    /** Separate explicit user gesture only, using the already selected public/coarse area.
     * No stored air-quality history, exact GPS, tracking or automatic request. */
    suspend fun loadAirQuality(place: WeatherPlace): AirQualityReport {
        if (store.selected() != place) throw WeatherFailure(WeatherIssue.InvalidData)
        val result = try { WeatherJson.airQuality(wire.read(WeatherEndpoints.airQuality(place))) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: WeatherFailure) { throw failure }
            catch (_: IOException) { throw WeatherFailure(WeatherIssue.Network) }
        if (store.selected() != place || !result.hasCurrentModelTime(clock()))
            throw WeatherFailure(WeatherIssue.InvalidData)
        return result
    }

    suspend fun load(place: WeatherPlace, forceRefresh: Boolean = false): WeatherSnapshot {
        val now = clock()
        val old = store.read()?.takeIf {
            it.place == place && it.receivedAt in (now - MAX_OFFLINE_MS)..now
        }?.let { entry ->
            try { WeatherSnapshot(place, WeatherJson.forecast(entry.body), entry.receivedAt, WeatherOrigin.RecentCache).ageAt(now) }
            catch (_: WeatherFailure) { null }
        }
        if (old != null && old.origin == WeatherOrigin.RecentCache && now - old.fetchedAtMs < (if (forceRefresh) MIN_REFRESH_MS else FRESH_MS)) return old
        try {
            val raw = wire.read(WeatherEndpoints.forecast(place))
            val report = WeatherJson.forecast(raw)
            val received = clock()
            if (!report.hasCurrentModelTime(received)) throw WeatherFailure(WeatherIssue.InvalidData)
            // A superseded or cleared city must not silently reappear on disk.
            if (store.selected() == place) store.write(StoredWeather(place, received, raw))
            return WeatherSnapshot(place, report, received, WeatherOrigin.Network)
        } catch (e: CancellationException) { throw e }
        catch (e: IOException) {
            val issue = (e as? WeatherFailure)?.issue ?: WeatherIssue.Network
            return old?.ageAt(clock())?.copy(origin = WeatherOrigin.OfflineCache, refreshIssue = issue) ?: throw WeatherFailure(issue)
        }
    }
}
