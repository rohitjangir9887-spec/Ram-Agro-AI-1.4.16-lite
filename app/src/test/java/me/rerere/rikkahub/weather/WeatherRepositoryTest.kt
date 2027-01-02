package me.rerere.rikkahub.weather

import java.io.IOException
import java.net.URI
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

private fun assertEquals(expected: Any?, actual: Any?) = org.junit.Assert.assertEquals(expected, actual)
private inline fun <reified T : Throwable> assertFailsWith(noinline action: () -> Unit): T = assertThrows(T::class.java, action)
private suspend inline fun <reified T : Throwable> failsSuspending(crossinline action: suspend () -> Unit): T {
    try { action() } catch (t: Throwable) { if (t is T) return t; throw t }
    throw AssertionError("No expected exception")
}

class WeatherRepositoryTest {
    private val city = WeatherPlace(1,"Example City","Region","Country",34.0,72.0)
    private val other = city.copy(id=2, name="Elsewhere", latitude=5.0)
    private val sample = """{"timezone":"Asia/Kolkata","current":{"time":"2026-12-29T14:30","temperature_2m":13.2,"apparent_temperature":12.8,"is_day":1,"weather_code":2,"relative_humidity_2m":76,"wind_speed_10m":4.2,"precipitation":0.4,"interval":900},"daily":{"time":["2026-12-29","2026-12-30","2026-12-31","2027-01-01"],"temperature_2m_max":[16,null,18,19],"temperature_2m_min":[8,7,9,10],"sunrise":[null,"2026-12-30T07:12"],"sunset":["2026-12-29T18:03"],"weather_code":[2,3,48,999],"precipitation_probability_max":[22,101,null,35],"precipitation_sum":[0,6.0,null,2.3],"uv_index_max":[4,null,5.0,0]}}"""
    private val modelClock = java.time.Instant.parse("2026-12-29T09:00:00Z").toEpochMilli()
    private class Memory : WeatherStore {
        var pick: WeatherPlace? = null
        var cache: StoredWeather? = null
        private var revision = 0L
        override fun selection() = WeatherSelection(pick, revision.toString())
        override fun select(place: WeatherPlace) {
            if (pick != place) { cache=null; revision++ }
            pick=place
        }
        override fun read() = cache
        override fun write(value: StoredWeather) { if (pick == value.place) cache=value }
        override fun writeIfCurrent(value: StoredWeather, selection: WeatherSelection): Boolean {
            if (this.selection() != selection || pick != value.place) return false
            cache = value
            return true
        }
        override fun clear() { pick=null; cache=null; revision++ }
    }
    @Test fun offlineTownMatchNeverSendsSearchOrChangesSelection() = runBlocking<Unit> {
        val town = WeatherPlace(1256320, "सीकर", "Rajasthan", "India", 27.61, 75.14)
        var localCalls = 0
        val store = Memory()
        val repo = WeatherRepository(WeatherTransport { error("Offline catalog hit must not query the internet") }, store,
            localSearch = { query, language ->
                localCalls++
                assertEquals("सीकर", query)
                assertEquals("hi", language)
                listOf(town, town)
            })
        val found = repo.searchWithSource(" सीकर ", "hi")
        assertTrue(found.offlineDirectory)
        assertEquals(listOf(town), found.places)
        assertEquals(1, localCalls)
        assertNull(store.selected())
        assertTrue(repo.searchWithSource("a", "hi").places.isEmpty())
        assertEquals(1, localCalls)
    }

    @Test fun explicitUnmatchedPlaceUsesExistingGeocoderAndDoesNotClaimOffline() = runBlocking<Unit> {
        var calls = 0
        val remote = """{"results":[{"id":2,"name":"Test Public Town","latitude":27.5,"longitude":75.1,"admin1":"Rajasthan","country":"India"}]}"""
        val repo = WeatherRepository(WeatherTransport {
            calls++
            assertTrue(it.startsWith("https://geocoding-api.open-meteo.com/v1/search?name="))
            remote
        }, Memory(), localSearch = { _, _ -> emptyList() })
        val found = repo.searchWithSource("Test Town", "en")
        assertFalse(found.offlineDirectory)
        assertEquals("Test Public Town", found.places.single().name)
        assertEquals(1, calls)
        assertEquals(2L, repo.search("Test Town", "en").single().id)
        assertEquals(2, calls)
    }

    @Test fun homeCacheNeverCallsNetworkAndOnlyShowsRecentSelectedWeather() {
        val now = modelClock
        val store = Memory()
        val repo = WeatherRepository(WeatherTransport { error("Home must not use network") }, store) { now }
        assertNull(repo.recentHomeSnapshot())
        repo.choose(city)
        assertNull(repo.recentHomeSnapshot())
        store.write(StoredWeather(city, now - 60_000, sample))
        assertEquals(WeatherOrigin.RecentCache, repo.recentHomeSnapshot()?.origin)
        assertEquals(13.2, repo.recentHomeSnapshot()?.report?.now?.temperatureC)
        for (ts in listOf(now + 1, now - 16 * 60_000)) {
            store.write(StoredWeather(city, ts, sample))
            assertNull(repo.recentHomeSnapshot())
        }
        store.write(StoredWeather(city, now, "{}"))
        assertNull(repo.recentHomeSnapshot())
        store.cache = StoredWeather(other, now, sample)
        assertNull(repo.recentHomeSnapshot())
        repo.forget()
        assertNull(repo.recentHomeSnapshot())
    }
    @Test fun searchIsExplicitEncodedNoCredentials() {
        assertNull(WeatherEndpoints.search(" ","hi"))
        assertNull(WeatherEndpoints.search("a","hi"))
        assertNull(WeatherEndpoints.search("A\nB","hi"))
        val address = URI(WeatherEndpoints.search("  New Delhi & count=99  ","HI")!!)
        assertEquals("geocoding-api.open-meteo.com",address.host)
        assertTrue(address.rawQuery.contains("Delhi+%26+count%3D99&count=6&language=hi"))
        assertFalse(address.rawQuery.contains("key")); assertFalse(address.rawQuery.contains("latitude"))
        assertTrue(WeatherEndpoints.search("Berlin","x&y")!!.contains("language=en"))
    }
    @Test fun searchSkipsInvalidPlacesAndKeepsCityRegionCountry() {
        val places=WeatherJson.places("""{"results":[{"id":1,"name":"Example City","admin1":"Region","country":"Country","latitude":34,"longitude":72},{"id":1,"name":"Duplicate","latitude":34,"longitude":72},{"id":2,"name":"Invalid","latitude":94,"longitude":1}]}""")
        assertEquals(listOf(city),places); assertEquals("Example City, Region, Country",places.first().label)
        assertEquals(city,WeatherJson.decodePlace(WeatherJson.encodePlace(city)))
        assertTrue(WeatherJson.places("""{"generationtime_ms":0.1}""").isEmpty())
        assertFailsWith<WeatherFailure> { WeatherJson.places("""{"error":true}""") }
    }
    @Test fun localizedTimesAndDailyNullsNeverShiftOrBecomeZero() {
        val result=WeatherJson.forecast(sample)
        assertEquals("Asia/Kolkata",result.zone.id); assertEquals(WeatherKind.PartlyCloudy,result.now.condition)
        assertEquals(13.2,result.now.temperatureC); assertEquals(0.4,result.now.precipitationMm)
        assertEquals(900,result.now.intervalSeconds); assertEquals(76,result.now.humidityPercent); assertEquals(true,result.now.isDay)
        assertEquals(4,result.days.size); assertEquals(LocalDate.parse("2027-01-01"),result.days.last().date)
        assertNull(result.days[0].sunrise); assertEquals(12,result.days[1].sunrise?.minute)
        assertNull(result.days[1].maxC); assertNull(result.days[1].precipitationChancePercent)
        assertEquals(18.0,result.days[2].maxC); assertEquals(WeatherKind.Unknown,result.days.last().condition)
        assertEquals(4.0,result.days[0].maxUv); assertNull(result.days[1].maxUv)
        assertEquals(0.0,result.days[0].precipitationSumMm)
        assertEquals(6.0,result.days[1].precipitationSumMm); assertNull(result.days[2].precipitationSumMm)
        assertEquals(2.3,result.days[3].precipitationSumMm)
    }
    @Test fun surfaceSoilMoistureIsOptionalBoundedAndNeverFabricated() {
        assertNull(WeatherJson.forecast(sample).now.surfaceSoilMoisture)
        fun payload(value: String) = sample.replace("\"interval\":900", "\"interval\":900,\"soil_moisture_0_to_1cm\":$value")
        assertEquals(0.27, WeatherJson.forecast(payload("0.27")).now.surfaceSoilMoisture)
        assertEquals(0.0, WeatherJson.forecast(payload("0")).now.surfaceSoilMoisture)
        for (bad in listOf("null", "-1", "1.1")) assertNull(WeatherJson.forecast(payload(bad)).now.surfaceSoilMoisture)
    }
    @Test fun forecastRefusesBrokenData() {
        listOf("{}",sample.replace("13.2","null"),sample.replace("Asia/Kolkata","Not/AZone"),"x".repeat(65537)).forEach {
            assertEquals(WeatherIssue.InvalidData,assertFailsWith<WeatherFailure> { WeatherJson.forecast(it) }.issue)
        }
        assertFailsWith<IllegalArgumentException> { city.copy(latitude=Double.NaN) }
    }
    @Test fun noImplicitDefaultCityAndNoRequestForShortQuery() = runBlocking {
        var calls=0; val repo=WeatherRepository(WeatherTransport { calls++; sample },Memory())
        assertNull(repo.selectedPlace()); assertTrue(repo.search("x","hi").isEmpty()); assertEquals(0,calls)
    }
    @Test fun hostHomeAndWorkerShareOneForecastRequestAndCache() = runBlocking {
        val store=Memory().apply { select(city) }
        val start=CompletableDeferred<Unit>()
        val release=CompletableDeferred<Unit>()
        var calls=0
        val coordinator=WeatherRequestCoordinator()
        val wire=WeatherTransport { calls++; start.complete(Unit); release.await(); sample }
        val first=WeatherRepository(wire, store, coordinator) { modelClock }
        val second=WeatherRepository(wire, store, coordinator) { modelClock }
        val a=async { first.load(city) }
        start.await()
        val b=async { second.load(city) }
        yield()
        assertEquals(1,calls)
        release.complete(Unit)
        assertEquals(WeatherOrigin.Network,a.await().origin)
        assertEquals(WeatherOrigin.RecentCache,b.await().origin)
        assertEquals(1,calls)
    }
    @Test fun rateLimitPreventsImmediateRetriesAndNoNewLocationBypass() = runBlocking {
        val store=Memory().apply { select(city) }
        val coordinator=WeatherRequestCoordinator()
        var calls=0
        var now=modelClock
        val wire=WeatherTransport { calls++; throw WeatherFailure(WeatherIssue.RateLimited) }
        val first=WeatherRepository(wire,store,coordinator) { now }
        val second=WeatherRepository(wire,store,coordinator) { now }
        assertEquals(WeatherIssue.RateLimited, failsSuspending<WeatherFailure> { first.load(city) }.issue)
        assertEquals(WeatherIssue.RateLimited, failsSuspending<WeatherFailure> { second.load(city,true) }.issue)
        second.choose(other)
        assertEquals(WeatherIssue.RateLimited, failsSuspending<WeatherFailure> { second.load(other,true) }.issue)
        assertEquals(1,calls)
        now+=15*60_000L
        assertEquals(WeatherIssue.RateLimited, failsSuspending<WeatherFailure> { second.load(other,true) }.issue)
        assertEquals(2,calls)
    }
    @Test fun failuresBackOffAcrossSameRevisionWithoutReplayingStaleData() = runBlocking {
        var now=modelClock
        var calls=0
        val store=Memory().apply { select(city) }
        val repo=WeatherRepository(WeatherTransport { calls++; throw IOException() },store) { now }
        failsSuspending<WeatherFailure> { repo.load(city) }
        now+=29_000
        failsSuspending<WeatherFailure> { repo.load(city,true) }
        assertEquals(1,calls)
        now+=1_000
        failsSuspending<WeatherFailure> { repo.load(city) }
        now+=30_000
        failsSuspending<WeatherFailure> { repo.load(city) }
        assertEquals(2,calls)
        now+=30_000
        failsSuspending<WeatherFailure> { repo.load(city) }
        assertEquals(3,calls)
        assertNull(store.read())
    }
    @Test fun cacheDedupRefreshAndClear() = runBlocking {
        var calls=0; var now=modelClock; val store=Memory()
        val repo=WeatherRepository(WeatherTransport { calls++; sample },store) { now }
        repo.choose(city); assertEquals(WeatherOrigin.Network,repo.load(city).origin)
        assertEquals(WeatherOrigin.RecentCache,repo.load(city).origin)
        assertEquals(WeatherOrigin.RecentCache,repo.load(city,true).origin)
        now+=31_000; assertEquals(WeatherOrigin.Network,repo.load(city,true).origin); assertEquals(2,calls)
        repo.forget(); assertNull(repo.selectedPlace()); assertNull(store.read())
    }
    @Test fun cachedFallbackPreservesTimestampAndFailureReasonNotWrongCity() = runBlocking {
        val then=modelClock; val store=Memory()
        store.select(city); store.write(StoredWeather(city,then,sample))
        val repo=WeatherRepository(WeatherTransport { throw WeatherFailure(WeatherIssue.RateLimited) },store) { then+3_600_000 }
        val got=repo.load(city); assertEquals(WeatherOrigin.OfflineCache,got.origin)
        assertEquals(then,got.fetchedAtMs); assertEquals(WeatherIssue.RateLimited,got.refreshIssue)
        assertEquals(WeatherIssue.InvalidData, failsSuspending<WeatherFailure> { repo.load(other) }.issue)
    }
    @Test fun expiredOrFutureCacheNotShownAndNoFakeReportOnNetworkFailure() = runBlocking {
        val now=modelClock
        for (ts in listOf(now+1,now-49*3_600_000L)) {
            val store=Memory().apply { select(city); write(StoredWeather(city,ts,sample)) }
            val repo=WeatherRepository(WeatherTransport { throw IOException() },store) { now }
            assertEquals(WeatherIssue.Network,failsSuspending<WeatherFailure> { repo.load(city) }.issue)
        }
    }
    @Test fun cancellingNeverShowsFailureOrRepopulatesForgottenPlace() = runBlocking {
        val store=Memory().apply { select(city) }
        val cancelled=WeatherRepository(WeatherTransport { throw CancellationException("screen closed") },store)
        failsSuspending<CancellationException> { cancelled.load(city) }
        val changed=WeatherRepository(WeatherTransport { store.clear(); sample },store) { modelClock }
        assertEquals(WeatherIssue.InvalidData, failsSuspending<WeatherFailure> { changed.load(city) }.issue)
        assertNull(store.selected()); assertNull(store.read())
    }
    @Test fun contradictoryRequestedTownIsRejectedBeforeNetwork() = runBlocking<Unit> {
        var calls = 0
        val store = Memory().apply { select(city) }
        val repo = WeatherRepository(WeatherTransport { calls++; sample }, store) { modelClock }
        assertEquals(WeatherIssue.InvalidData, failsSuspending<WeatherFailure> { repo.load(other) }.issue)
        assertEquals(0, calls)
        assertNull(store.read())
    }
    @Test fun sameTownReselectionNeverAcceptsObsoleteForecastOrAqi() = runBlocking<Unit> {
        for (reselect in listOf<(Memory) -> Unit>(
            { it.select(other); it.select(city) }, { it.clear(); it.select(city) },
        )) {
            val store = Memory().apply { select(city) }
            val before = store.selection()
            val repo = WeatherRepository(WeatherTransport { reselect(store); sample }, store) { modelClock }
            assertEquals(WeatherIssue.InvalidData, failsSuspending<WeatherFailure> { repo.load(city) }.issue)
            assertEquals(city, store.selected())
            assertNotEquals(before, store.selection())
            assertNull(store.read())
            val aqi = """{"timezone":"Asia/Kolkata","current":{"time":"2026-12-29T14:30","us_aqi":96}}"""
            val air = WeatherRepository(WeatherTransport { reselect(store); aqi }, store) { modelClock }
            assertEquals(WeatherIssue.InvalidData, failsSuspending<WeatherFailure> { air.loadAirQuality(city) }.issue)
            assertNull(store.read())
        }
    }
    @Test fun supersededRequestNeverReturnsObsoleteOfflineFallback() = runBlocking<Unit> {
        val store = Memory().apply { select(city); write(StoredWeather(city, modelClock - 30 * 60_000L, sample)) }
        val repo = WeatherRepository(WeatherTransport { store.clear(); store.select(city); throw IOException() }, store) { modelClock }
        assertEquals(WeatherIssue.InvalidData, failsSuspending<WeatherFailure> { repo.load(city) }.issue)
        assertNull(store.read())
    }
    @Test fun requestUsesOnlyPlaceCoordinatesExplicitUnitsAndSevenDays() {
        val uri=URI(WeatherEndpoints.forecast(city)); assertEquals("api.open-meteo.com",uri.host)
        assertEquals("/v1/forecast",uri.path); assertFalse(uri.rawQuery.contains("Country")); assertFalse(uri.rawQuery.contains("key"))
        listOf("forecast_days=7","timezone=auto","wind_speed_unit=kmh","precipitation_unit=mm","temperature_unit=celsius","sunrise,sunset","latitude=34.0","hourly=temperature_2m","precipitation_probability","precipitation_sum,uv_index_max","soil_moisture_0_to_1cm").forEach { assertTrue(it in uri.rawQuery) }
    }
    @Test fun hourlyDataPreservesIndicesMissingValuesAndNightCodes() {
        val withHours=sample.dropLast(1)+""","hourly":{"time":["2026-12-29T13:00","2026-12-29T14:00","invalid","2026-12-29T16:00"],"temperature_2m":[12.0,null,2.0,10.0],"relative_humidity_2m":[76,77,200,80],"precipitation":[0,null,2,0.4],"precipitation_probability":[0,55,21,72],"wind_speed_10m":[5,-1,16,7],"is_day":[1,1,1,0],"weather_code":[0,2,3,45],"uv_index":[2,null,3,0]}}"""
        val report=WeatherJson.forecast(withHours)
        assertEquals(3,report.hours.size)
        val future=report.upcomingHours()
        assertEquals(2,future.size); assertEquals(LocalDateTime.parse("2026-12-29T14:00"),future[0].time)
        assertNull(future[0].temperatureC); assertNull(future[0].precipitationMm); assertNull(future[0].windKmh)
        assertEquals(55,future[0].precipitationChancePercent); assertEquals(77,future[0].humidityPercent)
        assertEquals(0.4,future[1].precipitationMm); assertEquals(WeatherKind.Fog,future[1].condition)
        assertEquals(false,future[1].isDay); assertEquals(0.0,future[1].uvIndex)
    }
    @Test fun twelveAndTwentyFourHourWindowsCrossMidnightAndNeverInventRows() {
        val times=(0..48).map { LocalDateTime.parse("2026-12-29T00:00").plusHours(it.toLong()) }
        val quoted=times.joinToString(","){ "\"$it\"" }
        val temperatures=times.joinToString(","){"12"}
        val report=WeatherJson.forecast(sample.dropLast(1)+""","hourly":{"time":[$quoted],"temperature_2m":[$temperatures]}}""")
        val a=report.upcomingHours(12); val b=report.upcomingHours(24)
        assertEquals(12,a.size); assertEquals(24,b.size)
        assertEquals(14,a.first().time.hour); assertEquals(LocalDate.parse("2026-12-30"),a.last().time.toLocalDate())
        assertEquals(13,b.last().time.hour); assertEquals(35,report.upcomingHours(999).size)
        assertTrue(report.upcomingHours(0).isEmpty())
        assertTrue(WeatherJson.forecast(sample).upcomingHours().isEmpty())
    }
    @Test fun homeRefreshOnlyUsesSelectedPlaceAndFreshCache() = runBlocking {
        var calls = 0; var now = modelClock; val store = Memory()
        val repo = WeatherRepository(WeatherTransport { calls++; sample }, store) { now }
        assertNull(repo.refreshSelectedHome()); assertEquals(0, calls)
        repo.choose(city)
        assertEquals(WeatherOrigin.Network, repo.refreshSelectedHome()?.origin)
        assertEquals(WeatherOrigin.RecentCache, repo.refreshSelectedHome()?.origin)
        assertEquals(1, calls)
        now += 16 * 60_000
        assertEquals(WeatherOrigin.Network, repo.refreshSelectedHome()?.origin)
        assertEquals(2, calls)
        repo.forget(); assertNull(repo.refreshSelectedHome()); assertEquals(2, calls)
    }
    @Test fun explicitHomeRefreshRespectsMinimumIntervalAndReturnsHonestOfflineStatus() = runBlocking {
        var calls = 0; var now = modelClock; var fail = false; val store = Memory()
        val repo = WeatherRepository(WeatherTransport { calls++; if (fail) throw IOException(); sample }, store) { now }
        assertNull(repo.refreshSelectedHome(forceRefresh = true)); assertEquals(0, calls)
        repo.choose(city)
        assertEquals(WeatherOrigin.Network, repo.refreshSelectedHome(forceRefresh = true)?.origin)
        assertEquals(WeatherOrigin.RecentCache, repo.refreshSelectedHome(forceRefresh = true)?.origin)
        assertEquals(1, calls)
        now += 31_000L
        assertEquals(WeatherOrigin.Network, repo.refreshSelectedHome(forceRefresh = true)?.origin)
        now += 31_000L; fail = true
        val stale = repo.refreshSelectedHome(forceRefresh = true)
        assertEquals(WeatherOrigin.OfflineCache, stale?.origin)
        assertEquals(WeatherIssue.Network, stale?.refreshIssue)
        assertEquals(3, calls)
    }
    @Test fun homeRefreshNeverShowsExpiredOrSupersededForecast() = runBlocking {
        val now = modelClock
        val store = Memory().apply { select(city); write(StoredWeather(city, now - 16 * 60_000, sample)) }
        val failing = WeatherRepository(WeatherTransport { throw IOException() }, store) { now }
        assertNull(failing.refreshSelectedHome())
        val changed = WeatherRepository(WeatherTransport { store.select(other); sample }, store) { now }
        assertNull(changed.refreshSelectedHome())
        assertEquals(other, store.selected()); assertNull(store.read())
    }

    @Test fun outdatedProviderCurrentTimeDoesNotExtendFreshness() = runBlocking {
        val store = Memory().apply { select(city) }
        val oldPayload = WeatherRepository(WeatherTransport { sample }, store) { modelClock + 3 * 60 * 60 * 1000L }
        assertEquals(WeatherIssue.InvalidData, failsSuspending<WeatherFailure> { oldPayload.load(city) }.issue)
        assertNull(store.read())
        val fresh = WeatherSnapshot(city, WeatherJson.forecast(sample), modelClock, WeatherOrigin.Network)
        assertEquals(WeatherOrigin.Network, fresh.ageAt(modelClock)?.origin)
        assertEquals(WeatherOrigin.OfflineCache, fresh.ageAt(modelClock + 15 * 60_000L)?.origin)
        assertNull(fresh.ageAt(modelClock + 49 * 60 * 60 * 1000L))
    }

    @Test fun sevenDayDepthAndEt0FieldsKeepMissingValuesAndRealZero() {
        val raw = """{"timezone":"Asia/Kolkata","current":{"time":"2026-12-29T14:30","temperature_2m":20,"soil_moisture_0_to_1cm":0.0,"soil_moisture_1_to_3cm":0.11,"soil_moisture_3_to_9cm":0.20,"soil_moisture_9_to_27cm":null,"soil_moisture_27_to_81cm":1.5,"soil_temperature_0cm":18.3,"wind_gusts_10m":24.1,"wind_direction_10m":90},"daily":{"time":["2026-12-29","2026-12-30","2026-12-31","2027-01-01","2027-01-02","2027-01-03","2027-01-04"],"et0_fao_evapotranspiration":[2.0,null,0,-1,2.3,1.9,3.0]}}"""
        val data = WeatherJson.forecast(raw)
        assertEquals(7,data.days.size); assertEquals(0.0,data.now.surfaceSoilMoisture)
        assertEquals(0.20,data.now.soilMoisture3To9cm); assertNull(data.now.soilMoisture9To27cm)
        assertNull(data.now.soilMoisture27To81cm); assertEquals(18.3,data.now.soilTemperature0cm)
        assertEquals(24.1,data.now.windGustKmh); assertEquals(90,data.now.windDirectionDegrees)
        assertNull(data.days[1].referenceEt0Mm); assertEquals(0.0,data.days[2].referenceEt0Mm)
        assertNull(data.days[3].referenceEt0Mm); assertEquals(3.0,data.days[6].referenceEt0Mm)
    }

    @Test fun explicitAirQualityEndpointAndParserKeepRealZeroAndScale() = runBlocking<Unit> {
        val raw = """{"timezone":"Asia/Kolkata","current":{"time":"2026-12-29T14:30","us_aqi":96,"pm2_5":54.6,"pm10":0.0}}"""
        val address = URI(WeatherEndpoints.airQuality(city))
        assertEquals("air-quality-api.open-meteo.com",address.host)
        assertEquals("/v1/air-quality",address.path)
        assertTrue("current=us_aqi,pm2_5,pm10" in address.rawQuery)
        assertFalse(address.rawQuery.contains("apikey"))
        var calls = 0
        val store = Memory().apply { select(city) }
        val repo = WeatherRepository(WeatherTransport { calls++; raw },store) { modelClock }
        assertNull(repo.cachedHomeSnapshot())
        assertEquals(0,calls)
        val got = repo.loadAirQuality(city)
        assertEquals(96,got.usAqi); assertEquals(54.6,got.pm25); assertEquals(0.0,got.pm10)
        assertEquals(1,calls); assertNull(store.read())
        assertEquals(WeatherIssue.InvalidData,failsSuspending<WeatherFailure> { repo.loadAirQuality(other) }.issue)
        assertEquals(1,calls)
        assertFailsWith<WeatherFailure> { WeatherJson.airQuality(raw.replace("96","-1").replace("54.6","null").replace("0.0","-2")) }
    }

}
