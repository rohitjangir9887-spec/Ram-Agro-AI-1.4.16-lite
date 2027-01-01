package me.rerere.rikkahub.weather

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class UnifiedWeatherDataTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val date = LocalDate.parse("2026-12-29")
    private val modelClock = Instant.parse("2026-12-29T09:00:00Z").toEpochMilli()
    private val place = WeatherPlace(1, "Test town", "Region", "India", 27.0, 75.0)
    private val body = """
        {"timezone":"Asia/Kolkata",
        "current":{"time":"2026-12-29T14:30","temperature_2m":15,"soil_temperature_6cm":15},
        "daily":{"time":["2026-12-29","2026-12-30"],"temperature_2m_min":[5,6],
        "sunshine_duration":[0,86401],"wind_speed_10m_max":[20,-1],"wind_direction_10m_dominant":[0,361]},
        "hourly":{"time":["2026-12-29T09:00","invalid","2026-12-29T15:00","2026-12-29T19:00"],
        "temperature_2m":[10,100,12,9],"wind_direction_10m":[0,88,360,361],"wind_gusts_10m":[0,99,15,-1],
        "cloud_cover":[0,99,25,101],"soil_temperature_6cm":[10,20,15,null],
        "soil_moisture_3_to_9cm":[0.15,0.1,0.25,1.1]}}
    """.trimIndent()

    @Test fun extendedForecastFieldsHavePhysicalBoundsAndKeepArrayIndex() {
        val report = WeatherJson.forecast(body)
        assertEquals(3,report.hours.size)
        assertEquals(0,report.hours[0].windDirectionDegrees)
        assertEquals(360,report.hours[1].windDirectionDegrees)
        assertEquals(15.0,report.hours[1].windGustKmh)
        assertEquals(25,report.hours[1].cloudCoverPercent)
        assertEquals(15.0,report.hours[1].soilTemperature6cm)
        assertEquals(0.25,report.hours[1].soilMoisture3To9cm)
        assertNull(report.hours.last().cloudCoverPercent)
        assertNull(report.hours.last().windDirectionDegrees)
        assertNull(report.hours.last().windGustKmh)
        assertNull(report.hours.last().soilMoisture3To9cm)
        assertEquals(0.0,report.days[0].sunshineDurationSeconds)
        assertEquals(20.0,report.days[0].windMaxKmh)
        assertEquals(0,report.days[0].windDirectionDegrees)
        assertNull(report.days[1].sunshineDurationSeconds)
        assertNull(report.days[1].windMaxKmh)
        assertNull(report.days[1].windDirectionDegrees)
        assertEquals(date.atTime(9,0),report.daypartSample(date,Daypart.Morning)?.time)
        assertEquals(date.atTime(15,0),report.daypartSample(date,Daypart.Afternoon)?.time)
        assertEquals(date.atTime(19,0),report.daypartSample(date,Daypart.Evening)?.time)
        assertNull(report.daypartSample(date,Daypart.Night))
        assertNull(report.daypartSample(date.plusDays(1),Daypart.Morning))
    }

    @Test fun aqiIsExactModelHourAndRequiresFullUniqueDayForMax() {
        val times = (0..23).joinToString(",") { "\""+date.atTime(it,0)+"\"" }
        val values = (0..23).joinToString(",") { it.toString() }
        val report = WeatherJson.airQuality("""
            {"timezone":"Asia/Kolkata","current":{"time":"2026-12-29T14:00","us_aqi":0},
             "hourly":{"time":[$times],"us_aqi":[$values]}}
        """.trimIndent())
        assertEquals(0,report.usAqi)
        assertEquals(0,report.usAqiAt(date.atStartOfDay(),zone))
        assertEquals(14,report.usAqiAt(date.atTime(14,0),zone))
        assertNull(report.usAqiAt(date.atTime(14,30),zone))
        assertNull(report.usAqiAt(date.atTime(14,0),ZoneId.of("UTC")))
        assertEquals(23,report.dayMaxUsAqi(date,zone))
        assertNull(report.dayMaxUsAqi(date.plusDays(1),zone))
        assertNull(report.copy(hours = report.hours.dropLast(1)).dayMaxUsAqi(date,zone))
        assertNull(report.copy(hours = report.hours + report.hours.first()).dayMaxUsAqi(date,zone))
        assertNull(report.copy(hours = report.hours.map { if(it.time.hour == 10) it.copy(usAqi = null) else it }).dayMaxUsAqi(date,zone))
        assertTrue(report.hasCurrentModelTime(modelClock))
        assertFalse(report.hasCurrentModelTime(modelClock + 3 * 60 * 60 * 1000L))
    }

    private fun snapshot(): WeatherSnapshot {
        val report = WeatherJson.forecast(body)
        val days = (0L..6L).map { report.days.first().copy(date = date.plusDays(it),minC = 8.0) }
        val hours = (1L..6L).map { report.hours.first().copy(time = date.plusDays(it).atTime(10,0),soilTemperature6cm = 25.0) }
        return WeatherSnapshot(place,report.copy(days=days,hours=hours),modelClock,WeatherOrigin.Network)
    }

    @Test fun plantingOnlySuggestsCheckFieldOrRecheckNotGuaranteedDates() {
        val snapshot = snapshot()
        val result = snapshot.plantingReadiness(PlantingGroup.Vegetables,modelClock).associateBy { it.crop }
        assertEquals(PlantingStatus.CheckSeason,result.getValue(PlantingCrop.Garlic).status)
        assertEquals(PlantingStatus.CheckField,result.getValue(PlantingCrop.Peas).status)
        assertEquals(PlantingStatus.CoolSoil,result.getValue(PlantingCrop.Tomato).status)
        assertEquals(date.plusDays(3),result.getValue(PlantingCrop.Tomato).nextReviewDate)
        val brokenHours = snapshot.copy(report = snapshot.report.copy(hours = snapshot.report.hours.filter { it.time.dayOfMonth % 2 == 0 }))
        assertNull(brokenHours.plantingReadiness(PlantingGroup.Vegetables,modelClock).first { it.crop == PlantingCrop.Tomato }.nextReviewDate)
        assertTrue(snapshot.plantingReadiness(PlantingGroup.Flowers,modelClock).all { it.status == PlantingStatus.CheckSeason })
    }

    @Test fun plantingCannotCertifyMissingStaleOrFrostRiskData() {
        val snapshot = snapshot()
        fun peas(value: WeatherSnapshot?,clock: Long = modelClock) = value.plantingReadiness(PlantingGroup.Vegetables,clock).first { it.crop == PlantingCrop.Peas }.status
        assertEquals(PlantingStatus.MissingData,peas(null))
        assertEquals(PlantingStatus.StaleForecast,peas(snapshot,modelClock + 15 * 60 * 1000L))
        assertEquals(PlantingStatus.MissingData,peas(snapshot.copy(report = snapshot.report.copy(days = snapshot.report.days.drop(1)))))
        assertEquals(PlantingStatus.FrostRisk,peas(snapshot.copy(report = snapshot.report.copy(days = snapshot.report.days.map { it.copy(minC = -1.0) }))))
        assertEquals(PlantingStatus.MissingData,peas(snapshot.copy(report = snapshot.report.copy(now = snapshot.report.now.copy(soilTemperature6cm = null)))))
    }

    @Test fun endpointsRequestOnlySupportedLayersAndSeparateUsAqi() {
        val forecast = WeatherEndpoints.forecast(place)
        assertTrue(forecast.contains("soil_moisture_27_to_81cm"))
        assertTrue(forecast.contains("sunshine_duration"))
        assertFalse(forecast.contains("us_aqi"))
        assertFalse(forecast.contains("soil_moisture_100_to_200cm"))
        val aq = WeatherEndpoints.airQuality(place)
        assertTrue(aq.contains("hourly=us_aqi"))
        assertTrue(aq.contains("forecast_days=5"))
    }
}
