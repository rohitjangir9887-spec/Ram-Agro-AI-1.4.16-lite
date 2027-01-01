package com.ramagro.ai

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.core.app.ActivityCompat

/** Explicit feature taps can request an unasked permission even after optional setup was skipped. */
internal enum class FarmPermissionAction { USE_GRANTED, REQUEST_RUNTIME, OPEN_SETTINGS }

@Suppress("UNUSED_PARAMETER") // Embedded launch does not mean Android granted or previously asked.
internal fun farmPermissionAction(
    androidGranted: Boolean,
    embeddedHost: Boolean,
    attemptedThisVisit: Boolean = false,
    canRequestAgain: Boolean = false,
): FarmPermissionAction = when {
    androidGranted -> FarmPermissionAction.USE_GRANTED
    !attemptedThisVisit || canRequestAgain -> FarmPermissionAction.REQUEST_RUNTIME
    else -> FarmPermissionAction.OPEN_SETTINGS
}

// Same private permission ledger as the host DevicePermissionPrefs; no user content.
internal fun farmPermissionAttempted(context: Context, key: String): Boolean = try {
    context.applicationContext.getSharedPreferences("ram_agro_permission_ledger", Context.MODE_PRIVATE)
        .getBoolean("attempted_" + key, false)
} catch (_: ClassCastException) { false }

internal fun markFarmPermissionAttempted(context: Context, key: String) {
    context.applicationContext.getSharedPreferences("ram_agro_permission_ledger", Context.MODE_PRIVATE)
        .edit().putBoolean("attempted_" + key, true).remove("skipped_" + key).apply()
}

internal fun farmPermissionRationale(context: Context, permission: String): Boolean {
    var current = context
    while (current is ContextWrapper) {
        if (current is Activity) return try {
            ActivityCompat.shouldShowRequestPermissionRationale(current, permission)
        } catch (_: RuntimeException) { false }
        val base = current.baseContext
        if (base === current) break
        current = base
    }
    return false
}

/** Approximate weather permission is not a precise field-measurement grant.
 * This distinct ledger leaves a first explicit precise request available after coarse-only setup. */
internal const val PRECISE_FIELD_LOCATION_LEDGER_KEY = "precise_location"
internal fun preciseFieldPermissionAction(
    preciseGranted: Boolean, attempted: Boolean, rationale: Boolean,
): FarmPermissionAction = farmPermissionAction(preciseGranted, embeddedHost = true,
    attemptedThisVisit = attempted, canRequestAgain = rationale)
