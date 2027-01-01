package com.ramagro.ai

import android.content.Context

/** Separate explicit opt-in, not inferred from weather consent or OS location grants. */
object FarmPublicMapConsent {
    private const val PREFS = "ramagro_public_map"
    private const val ENABLED = "osm_public_viewport_enabled_v1"
    // A failed write must not enable requests in this process. Retrying an
    // explicit choice is required to clear the transient fail-closed state.
    @Volatile private var writeFailed = false
    private fun store(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    // A restored malformed value or inaccessible preference store must never
    // crash the farmer's home/setup or silently enable public tile requests.
    fun enabled(context: Context): Boolean = try {
        !writeFailed && store(context).getBoolean(ENABLED, false)
    } catch (_: RuntimeException) {
        false
    }
    @Synchronized fun setEnabled(context: Context, enabled: Boolean): Boolean {
        val saved = try {
            store(context).edit().putBoolean(ENABLED, enabled).commit()
        } catch (_: RuntimeException) { false }
        writeFailed = !saved
        return saved
    }
}
