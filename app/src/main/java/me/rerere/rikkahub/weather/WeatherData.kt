package me.rerere.rikkahub.weather

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Duration
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** A searched town, or a coarse area explicitly requested in the Weather location picker. */
data class WeatherPlace(val id: Long, val name: String, val region: String, val country: String, val latitude: Double, val longitude: Double) {
    val label: String get() = listOf(name, region, country).filter(String::isNotBlank).distinct().joinToString(", ")
    init {
        require(id > 0 && name.isNotBlank() && latitude in -90.0..90.0 && longitude in -180.0..180.0)
    }
}

enum class WeatherKind {
    Clear, MainlyClear, PartlyCloudy, Overcast, Fog, Drizzle, FreezingRain, Rain, Snow, Showers, SnowShowers, Thunderstorm, Unknown;
    companion object {
        fun fromWmo(code: Int?) = when (code) {
            0 -> Clear; 1 -> MainlyClear; 2 -> PartlyCloudy; 3 -> Overcast
            45, 48 -> Fog
            51, 53, 55 -> Drizzle
            56, 57, 66, 67 -> FreezingRain
            61, 63, 65 -> Rain
            71, 73, 75, 77 -> Snow
            80, 81, 82 -> Showers
            85, 86 -> SnowShowers
            95, 96, 99 -> Thunderstorm
            else -> Unknown
        }
    }
}

data class WeatherNow(
    val time: LocalDateTime, val temperatureC: Double, val feelsLikeC: Double?, val humidityPercent: Int?,
    val windKmh: Double?, val precipitationMm: Double?, val intervalSeconds: Int?, val isDay: Boolean?, val condition: WeatherKind,
    // Regional model volumetric water fraction, uppermost 0–1 cm, not a field sensor.
    val surfaceSoilMoisture: Double? = null,
    val soilMoisture1To3cm: Double? = null, val soilMoisture3To9cm: Double? = null,
    val soilMoisture9To27cm: Double? = null, val soilMoisture27To81cm: Double? = null,
    val soilTemperature0cm: Double? = null, val soilTemperature6cm: Double? = null,
    val soilTemperature18cm: Double? = null, val soilTemperature54cm: Double? = null,
    val windGustKmh: Double? = null, val windDirectionDegrees: Int? = null,
)
data class WeatherDay(
    val date: LocalDate, val condition: WeatherKind, val minC: Double?, val maxC: Double?,
    val sunrise: LocalDateTime?, val sunset: LocalDateTime?, val precipitationChancePercent: Int?, val maxUv: Double?,
    val precipitationSumMm: Double? = null,
    val referenceEt0Mm: Double? = null,
    // Provider's total sunshine duration (not daylight length) and dominant/max wind for this local date.
    val sunshineDurationSeconds: Double? = null,
    val windMaxKmh: Double? = null,
    val windDirectionDegrees: Int? = null,
)
/** Time in the report's local zone; precipitation is rain + showers + snow in preceding hour. UV is modeled instantaneous irradiance index. */
data class WeatherHour(
    val time: LocalDateTime, val temperatureC: Double?, val condition: WeatherKind, val isDay: Boolean?,
    val humidityPercent: Int?, val windKmh: Double?, val precipitationMm: Double?, val precipitationChancePercent: Int?,
    val uvIndex: Double?,
    val windDirectionDegrees: Int? = null,
    val windGustKmh: Double? = null,
    val cloudCoverPercent: Int? = null,
    // Actual provider depth variables; never substitute the depth of another model.
    val soilTemperature6cm: Double? = null,
    val soilMoisture3To9cm: Double? = null,
)
/** Day-card slots are local civil times on the selected forecast date. Night is its late evening,
 * not the previous day's early-morning hours. The representative hour is descriptive, not an average. */
enum class Daypart(val startHour: Int, val endHourExclusive: Int, val representativeHour: Int) {
    Morning(6, 12, 9), Afternoon(12, 18, 15), Evening(18, 21, 19), Night(21, 24, 23),
}
data class WeatherReport(val zone: ZoneId, val now: WeatherNow, val days: List<WeatherDay>, val hours: List<WeatherHour> = emptyList()) {
    /** Includes the hour containing this report's observation. Use its timestamp, not device-local time, for a cached report. */
    fun upcomingHours(count: Int = 12): List<WeatherHour> = hours.asSequence()
        .filter { !it.time.isBefore(now.time.truncatedTo(ChronoUnit.HOURS)) }
        .take(count.coerceIn(0, 48)).toList()

    fun daypartHours(date: LocalDate, part: Daypart): List<WeatherHour> = hours.filter {
        it.time.toLocalDate() == date && it.time.hour in part.startHour until part.endHourExclusive
    }

    /** Show the actual forecast hour (UI should label its time), never invent an hourly average.
     * Missing time slots stay absent, rather than quietly selecting another period. */
    fun daypartSample(date: LocalDate, part: Daypart): WeatherHour? {
        val wanted = date.atTime(part.representativeHour, 0)
        return daypartHours(date, part).minByOrNull { Duration.between(wanted, it.time).abs().toMinutes() }
    }
}

/** Open-Meteo/CAMS regional model, US AQI scale (not India's CPCB index). */
data class AirQualityHour(val time: LocalDateTime, val usAqi: Int?)
data class AirQualityReport(val zone: ZoneId, val time: LocalDateTime,
    val usAqi: Int?, val pm25: Double?, val pm10: Double?,
    val hours: List<AirQualityHour> = emptyList()) {
    fun hasCurrentModelTime(nowMs: Long): Boolean =
        time.atZone(zone).toInstant().toEpochMilli() in (nowMs - 2 * 60 * 60 * 1000L)..(nowMs + 30 * 60 * 1000L)

    /** Match exact hour and report timezone. No interpolation or guessing when a separate provider
     * omits values, uses another zone, or exposes ambiguous repeated local clock times. */
    fun usAqiAt(time: LocalDateTime, zone: ZoneId): Int? =
        if (this.zone == zone) hours.singleOrNull { it.time == time }?.usAqi else null

    /** Maximum among a complete set of 24 valid, uniquely timestamped local hourly US-AQI
     * forecasts. Not the local authority's daily AQI. DST/incomplete forecast days stay unknown. */
    fun dayMaxUsAqi(date: LocalDate, zone: ZoneId): Int? {
        if (this.zone != zone ||
            Duration.between(date.atStartOfDay(zone), date.plusDays(1).atStartOfDay(zone)).toHours() != 24L)
            return null
        return (0..23).map { usAqiAt(date.atTime(it, 0), zone) ?: return null }.maxOrNull()
    }
}

enum class WeatherIssue { Network, RateLimited, Service, InvalidData }
class WeatherFailure(val issue: WeatherIssue) : IOException(issue.name)

internal object WeatherJson {
    private fun obj(body: String): JsonObject {
        if (body.length !in 2..65536) throw WeatherFailure(WeatherIssue.InvalidData)
        return try {
            Json.parseToJsonElement(body) as? JsonObject ?: throw WeatherFailure(WeatherIssue.InvalidData)
        } catch (_: IllegalArgumentException) { throw WeatherFailure(WeatherIssue.InvalidData) }
    }
    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    private fun JsonPrimitive?.number() = this?.doubleOrNull?.takeIf(Double::isFinite)
    private fun JsonObject.num(key: String) = (this[key] as? JsonPrimitive).number()
    private fun JsonObject.int(key: String) = (this[key] as? JsonPrimitive)?.intOrNull
    private fun time(value: String?): LocalDateTime? = value?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
    private fun daylight(value: Int?) = when (value) { 0 -> false; 1 -> true; else -> null }
    private fun place(o: JsonObject): WeatherPlace? {
        return try {
            WeatherPlace(
                (o["id"] as? JsonPrimitive)?.longOrNull ?: return null,
                o.str("name")?.trim()?.take(180) ?: return null, o.str("admin1").orEmpty().take(180),
                (o.str("country") ?: o.str("country_code")).orEmpty().take(180), o.num("latitude") ?: return null,
                o.num("longitude") ?: return null,
            )
        } catch (_: IllegalArgumentException) { null }
    }
    fun places(body: String): List<WeatherPlace> {
        val o = obj(body)
        if ((o["error"] as? JsonPrimitive)?.contentOrNull == "true") throw WeatherFailure(WeatherIssue.Service)
        if ("results" !in o) return emptyList() // Provider returns only generationtime_ms for no matches.
        val results = o["results"] as? JsonArray ?: throw WeatherFailure(WeatherIssue.InvalidData)
        return results.mapNotNull { (it as? JsonObject)?.let(::place) }.distinctBy { it.id }.take(6)
    }
    fun encodePlace(p: WeatherPlace) = buildJsonObject {
        put("id", p.id); put("name", p.name); put("admin1", p.region); put("country", p.country)
        put("latitude", p.latitude); put("longitude", p.longitude)
    }.toString()
    fun decodePlace(body: String) = place(obj(body))
    private fun JsonObject.item(key: String, i: Int) = (this[key] as? JsonArray)?.getOrNull(i) as? JsonPrimitive
    private fun hours(hourly: JsonObject?, date: LocalDate): List<WeatherHour> {
        if (hourly == null) return emptyList()
        val times = hourly["time"] as? JsonArray ?: return emptyList()
        // Seven forecast days normally provide 168 timestamps; allow DST boundaries.
        return times.take(180).mapIndexedNotNull { index, raw ->
            val t = time((raw as? JsonPrimitive)?.contentOrNull) ?: return@mapIndexedNotNull null
            if (t.toLocalDate().isBefore(date) || t.toLocalDate().isAfter(date.plusDays(6))) return@mapIndexedNotNull null
            WeatherHour(t, hourly.item("temperature_2m",index).number(),
                WeatherKind.fromWmo(hourly.item("weather_code",index)?.intOrNull), daylight(hourly.item("is_day",index)?.intOrNull),
                hourly.item("relative_humidity_2m",index)?.intOrNull?.takeIf { it in 0..100 },
                hourly.item("wind_speed_10m",index).number()?.takeIf { it >= 0 },
                hourly.item("precipitation",index).number()?.takeIf { it >= 0 },
                hourly.item("precipitation_probability",index)?.intOrNull?.takeIf { it in 0..100 },
                hourly.item("uv_index",index).number()?.takeIf { it >= 0 },
                windDirectionDegrees = hourly.item("wind_direction_10m",index)?.intOrNull?.takeIf { it in 0..360 },
                windGustKmh = hourly.item("wind_gusts_10m",index).number()?.takeIf { it >= 0 },
                cloudCoverPercent = hourly.item("cloud_cover",index)?.intOrNull?.takeIf { it in 0..100 },
                soilTemperature6cm = hourly.item("soil_temperature_6cm",index).number()?.takeIf { it in -100.0..100.0 },
                soilMoisture3To9cm = hourly.item("soil_moisture_3_to_9cm",index).number()?.takeIf { it in 0.0..1.0 },
            )
        }.sortedBy { it.time }
    }
    private fun airHours(hourly: JsonObject?, date: LocalDate): List<AirQualityHour> {
        hourly ?: return emptyList()
        val times = hourly["time"] as? JsonArray ?: return emptyList()
        // CAMS forecasts normally cover five days; bound rows and retain indices with nulls.
        return times.take(130).mapIndexedNotNull { index, raw ->
            val t = time((raw as? JsonPrimitive)?.contentOrNull) ?: return@mapIndexedNotNull null
            if (t.toLocalDate().isBefore(date) || t.toLocalDate().isAfter(date.plusDays(4)) ||
                t.minute != 0 || t.second != 0 || t.nano != 0) return@mapIndexedNotNull null
            AirQualityHour(t, hourly.item("us_aqi", index)?.intOrNull?.takeIf { it >= 0 })
        }.sortedBy { it.time }
    }

    fun airQuality(body: String): AirQualityReport {
        val root = obj(body)
        val zone = root.str("timezone")?.let { runCatching { ZoneId.of(it) }.getOrNull() }
            ?: throw WeatherFailure(WeatherIssue.InvalidData)
        val current = root["current"] as? JsonObject ?: throw WeatherFailure(WeatherIssue.InvalidData)
        val time = time(current.str("time")) ?: throw WeatherFailure(WeatherIssue.InvalidData)
        val result = AirQualityReport(zone,time,
            current.int("us_aqi")?.takeIf { it >= 0 },
            current.num("pm2_5")?.takeIf { it >= 0 },
            current.num("pm10")?.takeIf { it >= 0 },
            airHours(root["hourly"] as? JsonObject, time.toLocalDate()))
        if (result.usAqi == null && result.pm25 == null && result.pm10 == null &&
            result.hours.none { it.usAqi != null }) throw WeatherFailure(WeatherIssue.InvalidData)
        return result
    }

    fun forecast(body: String): WeatherReport {
        val root = obj(body)
        val cur = root["current"] as? JsonObject ?: throw WeatherFailure(WeatherIssue.InvalidData)
        val zone = root.str("timezone")?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: throw WeatherFailure(WeatherIssue.InvalidData)
        val now = WeatherNow(
            time(cur.str("time")) ?: throw WeatherFailure(WeatherIssue.InvalidData),
            cur.num("temperature_2m") ?: throw WeatherFailure(WeatherIssue.InvalidData),
            cur.num("apparent_temperature"), cur.int("relative_humidity_2m")?.takeIf { it in 0..100 },
            cur.num("wind_speed_10m")?.takeIf { it >= 0 }, cur.num("precipitation")?.takeIf { it >= 0 },
            cur.int("interval")?.takeIf { it > 0 }, daylight(cur.int("is_day")),
            WeatherKind.fromWmo(cur.int("weather_code")),
            cur.num("soil_moisture_0_to_1cm")?.takeIf { it in 0.0..1.0 },
            cur.num("soil_moisture_1_to_3cm")?.takeIf { it in 0.0..1.0 },
            cur.num("soil_moisture_3_to_9cm")?.takeIf { it in 0.0..1.0 },
            cur.num("soil_moisture_9_to_27cm")?.takeIf { it in 0.0..1.0 },
            cur.num("soil_moisture_27_to_81cm")?.takeIf { it in 0.0..1.0 },
            cur.num("soil_temperature_0cm")?.takeIf { it in -100.0..100.0 },
            cur.num("soil_temperature_6cm")?.takeIf { it in -100.0..100.0 },
            cur.num("soil_temperature_18cm")?.takeIf { it in -100.0..100.0 },
            cur.num("soil_temperature_54cm")?.takeIf { it in -100.0..100.0 },
            cur.num("wind_gusts_10m")?.takeIf { it >= 0 },
            cur.int("wind_direction_10m")?.takeIf { it in 0..360 },
        )
        val daily = root["daily"] as? JsonObject ?: throw WeatherFailure(WeatherIssue.InvalidData)
        val dates = daily["time"] as? JsonArray ?: throw WeatherFailure(WeatherIssue.InvalidData)
        val days = dates.take(7).mapIndexedNotNull { index, raw ->
            val date = (raw as? JsonPrimitive)?.contentOrNull?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                ?: return@mapIndexedNotNull null
            // Always retain the original parallel-array index; a polar-night null sunrise must not shift another day's data.
            WeatherDay(date, WeatherKind.fromWmo(daily.item("weather_code",index)?.intOrNull),
                daily.item("temperature_2m_min",index).number(),
                daily.item("temperature_2m_max",index).number(), time(daily.item("sunrise",index)?.contentOrNull),
                time(daily.item("sunset",index)?.contentOrNull), daily.item("precipitation_probability_max",index)?.intOrNull?.takeIf { it in 0..100 },
                daily.item("uv_index_max",index).number()?.takeIf { it >= 0 },
                daily.item("precipitation_sum",index).number()?.takeIf { it >= 0 },
                daily.item("et0_fao_evapotranspiration",index).number()?.takeIf { it >= 0 },
                sunshineDurationSeconds = daily.item("sunshine_duration",index).number()?.takeIf { it in 0.0..86400.0 },
                windMaxKmh = daily.item("wind_speed_10m_max",index).number()?.takeIf { it >= 0 },
                windDirectionDegrees = daily.item("wind_direction_10m_dominant",index)?.intOrNull?.takeIf { it in 0..360 },
            )
        }
        if (days.isEmpty()) throw WeatherFailure(WeatherIssue.InvalidData)
        return WeatherReport(zone, now, days, hours(root["hourly"] as? JsonObject, now.time.toLocalDate()))
    }
}
