package me.rerere.rikkahub.service.scanner

import android.content.Context

/** Device-only limits for local analysis. No privilege, URL, provider key, or server config. */
internal object SmartScanAdminPrefs {
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("smart_scan_device_limits_v1", Context.MODE_PRIVATE)
    fun read(context: Context): SmartScanAdminLimits = runCatching {
        val values = prefs(context).all
        SmartScanAdminLimits(values["timeout_seconds"] as? Int ?: 90, values["retention_days"] as? Int ?: 0,
            values["reference_limit"] as? Int ?: 6).validated()
    }.getOrDefault(SmartScanAdminLimits())
    /** Internal call from the active device-credential-confirmed owner settings section only. */
    fun save(context: Context, limits: SmartScanAdminLimits): Boolean = runCatching {
        val value = limits.validated()
        prefs(context).edit().putInt("timeout_seconds", value.timeoutSeconds).putInt("retention_days", value.retentionDays)
            .putInt("reference_limit", value.referenceLimit).commit()
    }.getOrDefault(false)
}
