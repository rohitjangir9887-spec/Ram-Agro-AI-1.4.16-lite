package me.rerere.rikkahub.weather

import android.content.Context
import com.ramagro.ai.FarmHostSetup
import com.ramagro.ai.ScheduledWeatherAlertGateway
import com.ramagro.ai.ScheduledWeatherModel
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Uses the host sync response once. Separate alert consent is checked inside the public gateway. */
internal object WeatherScheduledAlertBridge {
    suspend fun dispatch(context: Context, grant: WeatherBackgroundGrant, snapshot: WeatherSnapshot) {
        val now = System.currentTimeMillis()
        if (snapshot.place.id != grant.publicPlaceId || snapshot.place.isApproximateWeatherArea() ||
            snapshot.origin != WeatherOrigin.Network || snapshot.ageAt(now)?.origin != WeatherOrigin.Network ||
            snapshot.report.zone != ZoneId.of("Asia/Kolkata")) return
        val report = snapshot.report
        val localNow = Instant.ofEpochMilli(now).atZone(report.zone).toLocalDateTime()
        // Hourly precipitation is for the preceding hour. Require all six future hourly slots before summing.
        val first = localNow.truncatedTo(ChronoUnit.HOURS).plusHours(1)
        val times = (0L..5L).map(first::plusHours)
        val hours = times.map { time -> report.hours.singleOrNull { it.time == time } }
        val complete = hours.filterNotNull().takeIf { it.size == 6 }
        val rain = complete?.mapNotNull { it.precipitationMm }?.takeIf { it.size == 6 }?.sum()
        val chance = complete?.mapNotNull { it.precipitationChancePercent }?.takeIf { it.size == 6 }?.maxOrNull()
        val temperatures = hours.filterNotNull().mapNotNull { it.temperatureC }
        val gust = (listOfNotNull(report.now.windGustKmh) + hours.filterNotNull().mapNotNull { it.windGustKmh }).maxOrNull()
        val model = ScheduledWeatherModel(snapshot.fetchedAtMs, report.now.time.atZone(report.zone).toInstant().toEpochMilli(),
            localNow.toLocalDate(), report.now.temperatureC, gust, rain, chance,
            report.days.singleOrNull { it.date == localNow.toLocalDate() }?.referenceEt0Mm, temperatures.minOrNull(), temperatures.maxOrNull())
        ScheduledWeatherAlertGateway.dispatch(context, grant.publicPlaceId.toString(), grant.generation, model,
            FarmHostSetup.language(context) ?: "hi",
            authorized = { WeatherBackgroundSync.withCurrentAuthorization(context, grant) { true } == true },
            postIfAuthorized = { post -> WeatherBackgroundSync.withCurrentAuthorization(context, grant, post) })
    }
}
