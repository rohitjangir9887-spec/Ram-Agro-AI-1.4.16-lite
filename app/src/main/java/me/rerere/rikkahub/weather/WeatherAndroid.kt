package me.rerere.rikkahub.weather

import android.content.Context
import android.content.SharedPreferences
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Deliberately not the AI client: it has no provider/auth/interceptor, cookies, or query logging. */
internal object WeatherAndroid {
    private const val WEATHER_PREFS = "lastchat_weather_v1"
    internal const val SELECTION_REVISION = "selection_revision_v1"
    internal fun newRevision(): String = java.util.UUID.randomUUID().toString()
    private const val INITIAL_CONSENT = "initial_weather_consent_at"
    private const val INITIAL_ATTEMPT_LIMIT = "initial_weather_attempt_limit_v2"
    private const val INITIAL_ATTEMPT_COUNT = "initial_weather_attempt_count_v2"
    private const val INITIAL_LAST_ATTEMPT = "initial_weather_last_attempt_v2"
    private const val ACTIVE_CLAIM = "initial_weather_active_claim_v3"
    internal val lock = Any()
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(WEATHER_PREFS, Context.MODE_PRIVATE)

    /** Only called after the disclosed onboarding button AND actual coarse permission grant. */
    fun allowInitialLocation(context: Context, now: Long = System.currentTimeMillis()): Unit = synchronized(lock) {
        val store = prefs(context)
        if (store.getString("selected", null) == null) {
            store.edit().putLong(INITIAL_CONSENT, now)
                .putInt(INITIAL_ATTEMPT_LIMIT, 3).remove(INITIAL_ATTEMPT_COUNT)
                .remove(INITIAL_LAST_ATTEMPT).remove(ACTIVE_CLAIM).commit()
        }
        Unit
    }

    private fun clearInitial(editor: SharedPreferences.Editor): SharedPreferences.Editor = editor
        .remove(INITIAL_CONSENT).remove(INITIAL_ATTEMPT_LIMIT).remove(INITIAL_ATTEMPT_COUNT)
        .remove(INITIAL_LAST_ATTEMPT).remove(ACTIVE_CLAIM)

    /** Explicit Skip/Cancel revokes only pending initial-weather location consent. */
    fun cancelInitialLocation(context: Context): Unit = synchronized(lock) {
        clearInitial(prefs(context).edit()).commit()
        Unit
    }

    /** Reserve a bounded attempt and return an opaque one-use claim. A revoked, replaced or
     * late callback cannot recreate a forgotten selection. Legacy consent still permits one attempt. */
    fun claimInitialLocation(context: Context, hasPermission: Boolean, now: Long = System.currentTimeMillis()): String? = synchronized(lock) {
        val store = prefs(context)
        val timestamp = store.getLong(INITIAL_CONSENT, -1L)
        if (timestamp < 0L) return@synchronized null
        if (!isInitialWeatherLocationAllowed(timestamp, now, hasPermission, store.getString("selected", null) != null)) {
            clearInitial(store.edit()).commit()
            return@synchronized null
        }
        val limit = store.getInt(INITIAL_ATTEMPT_LIMIT, 1).coerceIn(1, 3)
        val count = store.getInt(INITIAL_ATTEMPT_COUNT, 0)
        val last = store.getLong(INITIAL_LAST_ATTEMPT, -1L)
        if (count >= limit || last > now) {
            clearInitial(store.edit()).commit()
            return@synchronized null
        }
        if (last >= 0 && now - last < 60_000L) return@synchronized null
        val token = java.util.UUID.randomUUID().toString()
        val editor = store.edit()
        if (count + 1 >= limit) clearInitial(editor)
        else editor.putInt(INITIAL_ATTEMPT_COUNT, count + 1).putLong(INITIAL_LAST_ATTEMPT, now)
        if (editor.putString(ACTIVE_CLAIM, token).commit()) token else null
    }

    /** Release only the caller's claim. A newer foreground attempt is never cancelled by it. */
    fun releaseInitialLocation(context: Context, claim: String): Unit = synchronized(lock) {
        val store = prefs(context)
        if (store.getString(ACTIVE_CLAIM, null) == claim) store.edit().remove(ACTIVE_CLAIM).commit()
        Unit
    }

    /** Do not overwrite a manual selection or accept an old callback after forget/skip. */
    fun chooseInitialLocation(context: Context, place: WeatherPlace, claim: String): Boolean = synchronized(lock) {
        val store = prefs(context)
        if (store.getString(ACTIVE_CLAIM, null) != claim || store.getString("selected", null) != null ||
            !place.isApproximateWeatherArea()) return@synchronized false
        store.edit().clear().putString("selected", WeatherJson.encodePlace(place))
            .putString(SELECTION_REVISION, newRevision()).commit()
    }

    private val http by lazy {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .connectTimeout(6, TimeUnit.SECONDS).readTimeout(9, TimeUnit.SECONDS).callTimeout(15, TimeUnit.SECONDS).build()
    }
    fun repository(context: Context): WeatherRepository = WeatherRepository(
        OpenWeatherTransport(http),
        DeviceWeatherStore(prefs(context)),
    )
}

private class DeviceWeatherStore(private val prefs: SharedPreferences) : WeatherStore {
    override fun selection(): WeatherSelection = synchronized(WeatherAndroid.lock) {
        WeatherSelection(
            runCatching { prefs.getString("selected", null)?.let(WeatherJson::decodePlace) }.getOrNull(),
            runCatching { prefs.getString(WeatherAndroid.SELECTION_REVISION, null) }.getOrNull() ?: "legacy",
        )
    }
    override fun select(place: WeatherPlace) = synchronized(WeatherAndroid.lock) {
        val prior = selected()
        if (prior != place) {
            val writer = prefs.edit()
            if (!sameWeatherArea(prior, place)) writer.clear()
            writer.putString("selected", WeatherJson.encodePlace(place))
                .putString(WeatherAndroid.SELECTION_REVISION, WeatherAndroid.newRevision()).apply()
        }
    }
    override fun read(): StoredWeather? = synchronized(WeatherAndroid.lock) {
        val p = selected() ?: return@synchronized null
        val raw = prefs.getString("forecast", null) ?: return@synchronized null
        StoredWeather(p, prefs.getLong("received", 0), raw)
    }
    override fun write(value: StoredWeather) = synchronized(WeatherAndroid.lock) {
        if (selected() == value.place) prefs.edit().putString("forecast", value.body).putLong("received", value.receivedAt).apply()
    }
    override fun writeIfCurrent(value: StoredWeather, selection: WeatherSelection): Boolean = synchronized(WeatherAndroid.lock) {
        if (selection != this.selection() || selection.place != value.place) return@synchronized false
        prefs.edit().putString("forecast", value.body).putLong("received", value.receivedAt).apply()
        true
    }
    override fun clear() = synchronized(WeatherAndroid.lock) {
        prefs.edit().clear().putString(WeatherAndroid.SELECTION_REVISION, WeatherAndroid.newRevision()).apply()
    }
}
