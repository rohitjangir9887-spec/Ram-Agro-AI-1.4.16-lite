package me.rerere.rikkahub.weather

import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.ui.pages.weather.WeatherVM
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

/** A simulated worker write enters the real host ViewModel through the cache-only observer. */
class WeatherBackgroundCacheObserverTest {
    private val now = Instant.parse("2026-12-29T09:00:00Z").toEpochMilli()
    private val cityA = WeatherPlace(1, "Fixture A", "Test", "Test", 25.0, 74.0)
    private val cityB = WeatherPlace(2, "Fixture B", "Test", "Test", 26.0, 75.0)
    private fun body(temp: Int) = """{"timezone":"Asia/Kolkata","current":{"time":"2026-12-29T14:30","temperature_2m":$temp,"weather_code":2,"is_day":1,"relative_humidity_2m":55},"daily":{"time":["2026-12-29","2026-12-30"],"temperature_2m_max":[22,23],"temperature_2m_min":[9,10],"weather_code":[2,3]}}"""
    private class Memory : WeatherStore {
        private var revision = 0
        private var place: WeatherPlace? = null
        private var stored: StoredWeather? = null
        override fun selection() = WeatherSelection(place, revision.toString())
        override fun select(place: WeatherPlace) { this.place = place; stored = null; revision++ }
        override fun read() = stored
        override fun write(value: StoredWeather) { if (value.place == place) stored = value }
        override fun writeIfCurrent(value: StoredWeather, selection: WeatherSelection): Boolean {
            if (selection != this.selection()) return false
            write(value); return value.place == place
        }
        override fun clear() { place = null; stored = null; revision++ }
    }

    @Test fun cacheOnlyWorkerWriteBecomesVisibleAndOlderCacheCannotReplaceIt() = runBlocking {
        val store = Memory().apply { select(cityA) }
        val repo = WeatherRepository(WeatherTransport { error("Observer must never use network") }, store, clock = { now })
        val vm = WeatherVM(repo)
        assertTrue(vm.state.value.awaitingSavedForecast)
        store.write(StoredWeather(cityA, now - 5_000, body(20)))
        vm.observeSavedForecast()
        assertEquals(20.0, requireNotNull(vm.state.value.snapshot).report.now.temperatureC, 0.001)
        assertFalse(vm.state.value.isForecastPending)
        store.write(StoredWeather(cityA, now - 1_000, body(22)))
        vm.observeSavedForecast()
        assertEquals(22.0, requireNotNull(vm.state.value.snapshot).report.now.temperatureC, 0.001)
        store.write(StoredWeather(cityA, now - 4_000, body(12)))
        vm.observeSavedForecast()
        assertEquals(22.0, requireNotNull(vm.state.value.snapshot).report.now.temperatureC, 0.001)
    }

    @Test fun changingOrForgettingLocationNeverRestoresOldWeatherFromWorkerCache() = runBlocking {
        val store = Memory().apply { select(cityA); write(StoredWeather(cityA, now, body(20))) }
        val repo = WeatherRepository(WeatherTransport { error("Observer must never use network") }, store, clock = { now })
        val vm = WeatherVM(repo)
        vm.observeSavedForecast()
        store.select(cityB)
        store.write(StoredWeather(cityA, now, body(30))) // stale former-town callback; rejected by store
        vm.observeSavedForecast()
        assertEquals(cityB, vm.state.value.place)
        assertNull(vm.state.value.snapshot)
        store.write(StoredWeather(cityB, now, body(11)))
        vm.observeSavedForecast()
        assertEquals(11.0, requireNotNull(vm.state.value.snapshot).report.now.temperatureC, 0.001)
        store.clear()
        vm.observeSavedForecast()
        assertNull(vm.state.value.place)
        assertNull(vm.state.value.snapshot)
    }
}
