package com.ramagro.ai

import android.content.Context
import android.content.ComponentName
import android.content.pm.PackageManager
import android.content.Intent
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.Dispatchers
import android.net.Uri
import android.provider.Settings
import android.content.res.Configuration
import java.util.Locale

/** Non-sensitive shared language selection; no permission grant or network consent is inferred. */
object FarmHostSetup {
    const val EMBEDDED_EXTRA = "com.ramagro.ai.extra.EMBEDDED_HOST_SETUP"
    private const val PREFS = "lastchat_first_launch"
    private const val LANGUAGE = "language"

    fun validLanguage(value: String?): String? = value?.takeIf { it == "hi" || it == "en" }
    /** A full host APK always owns onboarding, even if a private launch omitted its extra.
     * MATCH_DISABLED_COMPONENTS identifies the host's declared activity, not its live UI state.
     * Standalone instrumentation has no host activity and can still exercise its own setup. */
    fun hasInstalledHost(context: Context): Boolean = runCatching {
        context.packageManager.getActivityInfo(ComponentName(context.packageName,
            "me.rerere.rikkahub.RouteActivity"), PackageManager.MATCH_DISABLED_COMPONENTS)
        true
    }.getOrDefault(false)

    fun embeddedLaunch(requested: Boolean, hostInstalled: Boolean): Boolean = requested || hostInstalled

    fun shouldShowFarmOnboarding(embedded: Boolean, onboarded: Boolean): Boolean = !embedded && !onboarded
    @Suppress("UNUSED_PARAMETER")
    fun initialFarmLanguage(embedded: Boolean, onboarded: Boolean, selected: String?, saved: String): String =
        if (embedded) validLanguage(selected) ?: saved else saved

    fun language(context: Context): String? =
        try {
            validLanguage(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(LANGUAGE, null))
        } catch (_: ClassCastException) { null }

    /** Observe the one shared language only while a host screen is active; initial emission on resume. */
    fun observeLanguage(context: Context): Flow<String?> = callbackFlow {
        val preferences = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == LANGUAGE) trySend(language(context))
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        trySend(language(context))
        awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate().distinctUntilChanged()

    fun saveLanguage(context: Context, code: String): Boolean {
        require(validLanguage(code) != null)
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(LANGUAGE, code).commit()
    }

    /** Reuse an already-selected local Home weather area in the foreground Farm Weather feature.
     * Resolve to a public catalogue town only. Never read GPS, send data or store the source coordinates in Farm.
     * A selected Home area is required; OS location permission alone never invokes GPS.
     */
    internal data class SavedWeatherSelection(val publicId: String, val namedArea: String?)

    internal fun savedWeatherTownIdOnRequest(context: Context): String? =
        savedWeatherSelectionOnRequest(context)?.publicId

    internal fun savedWeatherSelectionOnRequest(context: Context): SavedWeatherSelection? = runCatching {
        val raw = context.getSharedPreferences("lastchat_weather_v1", Context.MODE_PRIVATE)
            .getString("selected", null) ?: return null
        val item = org.json.JSONObject(raw)
        // Only a valid app-selected weather place represents prior weather-purpose consent.
        val id = item.optLong("id", -1L)
        val name = item.optString("name").trim()
        if (id <= 0L || name.isBlank() || name.any { it.isISOControl() }) return null
        val lat = item.getDouble("latitude")
        val lng = item.getDouble("longitude")
        if (!com.ramagro.ai.util.GeoMath.isValidCoordinate(lat, lng) ||
            (id == Long.MAX_VALUE && !FarmPublicAreaLookup.alreadyRoundedWeatherPoint(lat, lng))) return null
        // Prefer the exact public GeoNames ID when present; otherwise use the existing nearby catalogue lookup.
        val point = com.ramagro.ai.data.model.GeoPoint(lat, lng)
        val exact = FarmForecastCatalog.indexOfPublicId(id.toString())
            ?.takeIf { index -> FarmForecastCatalog.at(index)?.let { town ->
                com.ramagro.ai.util.GeoMath.distanceMeters(point, com.ramagro.ai.data.model.GeoPoint(town.lat, town.lng)) <= 25_000.0
            } == true }
        // Unknown or approximate host locations may only resolve to a nearby town,
        // not the nearest distant catalogue city. This is a local lookup.
        val index = exact ?: FarmPublicAreaLookup.nearPublicTown(point) ?: return null
        val town = FarmForecastCatalog.at(index) ?: return null
        // A user-selected/named village is a label, not a claim that its forecast is exact.
        val namedArea = name.take(80).takeIf { exact == null &&
            it !in setOf("Current location", "मौजूदा लोकेशन", "Approximate area", "अनुमानित इलाका") &&
            !it.equals(town.nameEn, ignoreCase = true) && it != town.village }
        SavedWeatherSelection(town.publicId, namedArea)
    }.getOrNull()

    /** While an embedded farm page is visible, observe the one persisted host selection.
     * Register before the initial read to avoid missing a concurrent clear or replacement.
     * Only the public mapping/label returns, never device coordinates. */
    internal fun observeSavedWeatherSelection(context: Context): Flow<SavedWeatherSelection?> = callbackFlow {
        val preferences = context.applicationContext.getSharedPreferences("lastchat_weather_v1", Context.MODE_PRIVATE)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == "selected" || key == "selection_revision_v1") trySend(Unit)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        trySend(Unit)
        awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate().map { savedWeatherSelectionOnRequest(context) }
        .distinctUntilChanged().flowOn(Dispatchers.IO)

    private fun weatherDecisions(context: Context) =
        context.getSharedPreferences("ram_agro_weather_consent_v1", Context.MODE_PRIVATE)

    internal fun weatherDecision(context: Context, publicId: String): FarmForecastDecision {
        if (FarmForecastCatalog.indexOfPublicId(publicId) == null) return FarmForecastDecision.Unspecified
        val raw = weatherDecisions(context).getString(publicId, null)
        return FarmForecastDecision.entries.firstOrNull { it.name == raw } ?: FarmForecastDecision.Unspecified
    }

    /** Store only a catalogue ID and the user's decision, never private GPS or a location history. */
    internal fun recordWeatherDecision(context: Context, publicId: String, decision: FarmForecastDecision) {
        if (FarmForecastCatalog.indexOfPublicId(publicId) != null) {
            weatherDecisions(context).edit().putString(publicId, decision.name).apply()
        }
    }

    // Track only the public catalogue ID used for a host-to-Farm handoff.
    // A manually selected native town is respected until the host weather area changes.
    internal fun lastSharedWeatherTown(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("shared_weather_public_town_v1", null)
    internal fun recordSharedWeatherTown(context: Context, id: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("shared_weather_public_town_v1", id).apply()
    }

    /** Explicit click opens the public Android app permission/status page. Never requests a grant. */
    internal fun openAppPermissionSettings(context: Context): Boolean = runCatching {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess

    // The host selects its own resource locale, not the phone's system language.
    fun localizedContext(base: Context): Context {
        val code = language(base) ?: return base
        val config = Configuration(base.resources.configuration)
        config.setLocale(Locale.forLanguageTag(code))
        return base.createConfigurationContext(config)
    }
}
