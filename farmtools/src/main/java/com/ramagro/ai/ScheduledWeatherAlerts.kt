package com.ramagro.ai

import android.content.Context
import com.ramagro.ai.util.AlertNotifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.Instant

/** Separate explicit alert opt-in; never read the existing refresh-only weatherAlert flag. */
object ScheduledWeatherAlertSettings {
    internal val lock = Any()
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("ram_agro_scheduled_alerts_v1", Context.MODE_PRIVATE)
    fun publicTownLabel(id: String?, language: String): String? = id?.let(FarmForecastCatalog::indexOfPublicId)?.let(FarmForecastCatalog::at)?.let { FarmForecastCatalog.label(it, language) }
    fun read(context: Context): ScheduledWeatherAlertState = synchronized(lock) {
        val values = prefs(context).all
        val rawCategories = values["categories"]
        val all = FarmWeatherAlertCategory.entries.toSet()
        val categories = if (rawCategories == null) all else (rawCategories as? Set<*>)?.let { set -> all.filter { it.key in set }.toSet() }.orEmpty()
        ScheduledWeatherAlertState(values["town"] as? String, values["generation"] as? String, categories, values["quiet"] as? Boolean ?: true)
    }
    fun setEnabled(context: Context, enabled: Boolean, town: String?, generation: String?): Boolean = synchronized(lock) {
        val editor = prefs(context).edit().remove("town").remove("generation")
        if (enabled) {
            if (town == null || generation.isNullOrBlank() || publicTownLabel(town, "en") == null) return@synchronized false
            if (runCatching { FarmHostSetup.weatherDecision(context, town) }.getOrNull() !in setOf(FarmForecastDecision.Allowed, FarmForecastDecision.Unspecified)) return@synchronized false
            editor.putString("town", town).putString("generation", generation)
        }
        editor.commit()
    }
    fun setCategory(context: Context, category: FarmWeatherAlertCategory, enabled: Boolean): Boolean = synchronized(lock) {
        val set = read(context).categories.toMutableSet()
        if (enabled) set.add(category) else set.remove(category)
        prefs(context).edit().putStringSet("categories", set.map { it.key }.toSet()).commit()
    }
    fun setQuiet(context: Context, enabled: Boolean): Boolean = synchronized(lock) { prefs(context).edit().putBoolean("quiet", enabled).commit() }
    internal fun current(context: Context, town: String, generation: String): ScheduledWeatherAlertState? {
        val state = read(context)
        val decision = runCatching { FarmHostSetup.weatherDecision(context, town) }.getOrNull()
        return state.takeIf { it.active(town, generation) && decision in setOf(FarmForecastDecision.Allowed, FarmForecastDecision.Unspecified) }
    }
}

/** Called only by the authorized host sync result. Never performs a network request. */
object ScheduledWeatherAlertGateway {
    suspend fun dispatch(context: Context, publicTownId: String, generation: String, model: ScheduledWeatherModel,
        language: String, authorized: () -> Boolean, postIfAuthorized: (() -> Boolean) -> Boolean?): Unit {
        val index = FarmForecastCatalog.indexOfPublicId(publicTownId) ?: return
        val label = ScheduledWeatherAlertSettings.publicTownLabel(publicTownId, language) ?: return
        val state = ScheduledWeatherAlertSettings.current(context, publicTownId, generation) ?: return
        if (!authorized() || AlertNotifier.deliveryStatus(context) != FarmAlertDelivery.Ready) return
        val repo = FarmServices.get(context)
        val en = language == "en"
        val notices = ScheduledWeatherAlertPolicy.notices(model, System.currentTimeMillis(), state.categories)
        for (notice in notices) {
            currentCoroutineContext().ensureActive()
            if (!authorized() || !ScheduledWeatherAlertPolicy.current(model, System.currentTimeMillis())) return
            val current = ScheduledWeatherAlertSettings.current(context, publicTownId, generation) ?: return
            if (notice.category !in current.categories) continue
            val key = ScheduledWeatherAlertPolicy.key(publicTownId, notice.category.key, model.date)
            val legacy = ScheduledWeatherAlertPolicy.legacy(index, notice.category.key, model.date)
            val title = if (en) "${notice.category.en} · $label" else "${notice.category.hi} · $label"
            val modelTime = Instant.ofEpochMilli(model.modelAtMs).atZone(ScheduledWeatherAlertPolicy.ist)
                .format(java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm", java.util.Locale.ROOT))
            val detail = if (en) "${notice.detailEn} Open-Meteo regional model ($modelTime IST); not an official warning." else "${notice.detailHi} Open-Meteo क्षेत्रीय मॉडल ($modelTime IST); सरकारी चेतावनी नहीं।"
            if (!repo.insertDedupedNotification("weather_pending", title, detail, key, legacy)) continue
            var status = "weather_suppressed"
            try {
                currentCoroutineContext().ensureActive()
                val posted = postIfAuthorized {
                    synchronized(ScheduledWeatherAlertSettings.lock) {
                        val settings = ScheduledWeatherAlertSettings.current(context, publicTownId, generation)
                        if (settings == null || notice.category !in settings.categories || !ScheduledWeatherAlertPolicy.current(model, System.currentTimeMillis())) {
                            status = "weather_revoked"
                            false
                        } else if (ScheduledWeatherAlertPolicy.quiet(System.currentTimeMillis(), settings.quiet)) {
                            status = "weather_quiet"
                            false
                        } else if (AlertNotifier.deliveryStatus(context) != FarmAlertDelivery.Ready) false
                        else {
                            status = "weather_post_unknown"
                            AlertNotifier.showLocalAlert(context, key.hashCode(), title, detail).also { sent -> status = if (sent) "weather_requested" else "weather_failed" }
                        }
                    }
                }
                if (posted == null) status = "weather_revoked"
            } catch (cancelled: CancellationException) {
                if (status == "weather_suppressed") status = "weather_revoked"
                throw cancelled
            } finally {
                withContext(NonCancellable) { repo.resolveScheduledWeatherNotice(key, status) }
            }
        }
    }
}
