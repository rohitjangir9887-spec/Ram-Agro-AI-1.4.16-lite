package me.rerere.rikkahub.ui.pages.onboarding

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.location.LocationManager
import android.net.Uri
import android.provider.Settings
import androidx.core.location.LocationManagerCompat
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import me.rerere.rikkahub.utils.getActivity
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Remembers which optional runtime permissions have already been requested so the app
 * never nags the user repeatedly. Never stores credentials or implies a grant.
 */
internal object DevicePermissionPrefs {
    private const val PREFS = "ram_agro_permission_ledger"
    private const val KEY_SETUP_REVIEWED = "setup_reviewed"
    private const val KEY_OPEN_STEP = "wizard_open_step_v1"
    private const val KEY_NVIDIA_REVIEWED = "nvidia_reviewed"
    private const val KEY_ATTEMPTED_PREFIX = "attempted_"
    private const val KEY_SKIPPED_PREFIX = "skipped_"
    private const val KEY_OBSERVED_PREFIX = "observed_grant_"

    const val KEY_NOTIFICATIONS = "notifications"
    const val KEY_CAMERA = "camera"
    const val KEY_LOCATION = "location"
    const val KEY_BATTERY = "battery"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun editLedger(context: Context, update: SharedPreferences.Editor.() -> Unit) {
        try { prefs(context).edit().apply(update).apply() } catch (_: RuntimeException) {
            // The optional ledger must never turn a storage failure into a grant or crash.
        }
    }

    // Checkpoint the displayed step only. Never replay a request or restore a granted state.
    fun openStep(context: Context): String? = try {
        prefs(context).getString(KEY_OPEN_STEP, null)
    } catch (_: RuntimeException) { null }

    fun rememberStep(context: Context, step: String?) {
        editLedger(context) { putString(KEY_OPEN_STEP, step) }
    }

    // A stale value of the wrong type must not abort the entire permission review.
    private fun flag(context: Context, key: String): Boolean = try {
        prefs(context).getBoolean(key, false)
    } catch (_: RuntimeException) { false }

    fun hasAttempted(context: Context, key: String): Boolean =
        flag(context, KEY_ATTEMPTED_PREFIX + key)

    fun markAttempted(context: Context, key: String) {
        editLedger(context) { putBoolean(KEY_ATTEMPTED_PREFIX + key, true).remove(KEY_SKIPPED_PREFIX + key) }
    }

    fun markSkipped(context: Context, key: String) {
        editLedger(context) { putBoolean(KEY_SKIPPED_PREFIX + key, true) }
    }
    fun skipped(context: Context, key: String): Boolean = flag(context, KEY_SKIPPED_PREFIX + key)
    fun rationale(context: Context, permission: String): Boolean =
        runCatching {
            context.getActivity()?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, permission) } == true
        }.getOrDefault(false)

    fun status(context: Context, key: String, granted: Boolean, permission: String,
        runtimeSupported: Boolean = true, serviceEnabled: Boolean = true): OptionalPermissionStatus {
        val observed = flag(context, KEY_OBSERVED_PREFIX + key)
        if (granted && runtimeSupported && !observed) {
            editLedger(context) { putBoolean(KEY_OBSERVED_PREFIX + key, true) }
        }
        return optionalPermissionStatus(granted, hasAttempted(context, key), skipped(context, key),
            runtimeSupported && !granted && rationale(context, permission), runtimeSupported,
            previouslyGranted = observed, serviceEnabled = serviceEnabled)
    }

    fun isNvidiaReviewed(context: Context): Boolean = flag(context, KEY_NVIDIA_REVIEWED)
    fun markNvidiaReviewed(context: Context) {
        try { prefs(context).edit().putBoolean(KEY_NVIDIA_REVIEWED, true).commit() } catch (_: RuntimeException) { /* optional review ledger */ }
    }

    fun isSetupReviewed(context: Context): Boolean =
        flag(context, KEY_SETUP_REVIEWED)

    fun markSetupReviewed(context: Context) {
        editLedger(context) { remove(KEY_OPEN_STEP).putBoolean(KEY_SETUP_REVIEWED, true) }
    }

    fun isPermissionGranted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun isNotificationsEnabled(context: Context): Boolean {
        val runtimeOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            isPermissionGranted(context, Manifest.permission.POST_NOTIFICATIONS)
        return runtimeOk && runCatching { NotificationManagerCompat.from(context).areNotificationsEnabled() }.getOrDefault(false)
    }

    enum class ChannelStatus(val label: Int) {
        AVAILABLE(me.rerere.rikkahub.R.string.farmer_channel_enabled),
        BLOCKED(me.rerere.rikkahub.R.string.farmer_channel_blocked),
        NOT_CREATED(me.rerere.rikkahub.R.string.farmer_channel_not_created),
        UNAVAILABLE(me.rerere.rikkahub.R.string.farmer_channel_unavailable),
    }
    // Read actual existing channel state only. Do not create/enable a channel in Settings.
    fun channelStatus(context: Context, id: String): ChannelStatus = runCatching {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return ChannelStatus.UNAVAILABLE
        val channel = manager.getNotificationChannel(id) ?: return ChannelStatus.NOT_CREATED
        val groupBlocked = channel.group?.let { manager.getNotificationChannelGroup(it)?.isBlocked } == true
        if (channel.importance == NotificationManager.IMPORTANCE_NONE || groupBlocked) ChannelStatus.BLOCKED
        else ChannelStatus.AVAILABLE
    }.getOrDefault(ChannelStatus.UNAVAILABLE)

    fun isCameraGranted(context: Context): Boolean =
        isPermissionGranted(context, Manifest.permission.CAMERA)

    fun isLocationGranted(context: Context): Boolean =
        isPermissionGranted(context, Manifest.permission.ACCESS_COARSE_LOCATION) ||
            isPermissionGranted(context, Manifest.permission.ACCESS_FINE_LOCATION)

    /** Master device location is separate from the app's runtime grant. */
    fun isLocationServiceEnabled(context: Context): Boolean = runCatching {
        context.getSystemService(LocationManager::class.java)?.let {
            LocationManagerCompat.isLocationEnabled(it)
        } == true
    }.getOrDefault(false)

    fun isFineLocationGranted(context: Context): Boolean =
        isPermissionGranted(context, Manifest.permission.ACCESS_FINE_LOCATION)

    // Weather is approximate. Fine location remains a separate explicit farm measurement action.
    fun locationRequestPermissions(): Array<String> = arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION)

    /**
     * Android 10+ uses the privacy-safe Photo Picker & SAF (no broad storage popup required).
     */
    fun isPhotoPickerAvailable(context: Context): Boolean = runCatching {
        ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(context) ||
            ActivityResultContracts.PickVisualMedia().createIntent(context,
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                .resolveActivity(context.packageManager) != null
    }.getOrDefault(false)

    fun isFileChooserAvailable(context: Context): Boolean = runCatching {
        ActivityResultContracts.OpenDocument().createIntent(context, arrayOf("*/*"))
            .resolveActivity(context.packageManager) != null
    }.getOrDefault(false)

    // Capability, not a permission grant. No URI access is inferred until a chooser is used.
    fun isStorageReady(context: Context): Boolean =
        isPhotoPickerAvailable(context) || isFileChooserAvailable(context)

    fun isBatteryUnrestricted(context: Context): Boolean =
        runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        }.getOrDefault(false)

    // OEMs may silently ignore the direct exemption popup. Open review screens instead;
    // no return code claims an exemption, and callers re-read the actual state on resume.
    fun batteryAppInfoIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

    fun batteryReviewIntents(context: Context): List<Intent> = listOf(
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        batteryAppInfoIntent(context),
    )

    // An OEM can report startActivity success without showing the battery list.
    // Offer this package-specific alternate route independently, not an exemption request.
    fun openBatteryAppInfo(context: Context): Boolean =
        openFirstSettings(context, listOf(batteryAppInfoIntent(context)))

    fun openBatteryReview(context: Context): Boolean =
        openFirstSettings(context, batteryReviewIntents(context))

    fun openLocationReview(context: Context): Boolean = openFirstSettings(context, listOf(
        Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    ))

    private fun openFirstSettings(context: Context, intents: List<Intent>): Boolean = intents.any { intent ->
        try {
            val activity = context.getActivity()
            if (activity != null) activity.startActivity(intent)
            else context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: RuntimeException) { false }
    }

    /** Returns only core runtime permissions that are not yet granted (and optionally not yet asked). */
    fun pendingCoreRuntimePermissions(
        context: Context,
        includeAlreadyAttempted: Boolean = false,
    ): List<String> = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !isPermissionGranted(context, Manifest.permission.POST_NOTIFICATIONS) &&
            (includeAlreadyAttempted || !hasAttempted(context, KEY_NOTIFICATIONS))
        ) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (!isLocationGranted(context) &&
            (includeAlreadyAttempted || !hasAttempted(context, KEY_LOCATION))
        ) {
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (!isCameraGranted(context) &&
            (includeAlreadyAttempted || !hasAttempted(context, KEY_CAMERA))
        ) {
            add(Manifest.permission.CAMERA)
        }
    }

    fun permissionKeyFor(permission: String): String? = when (permission) {
        Manifest.permission.POST_NOTIFICATIONS -> KEY_NOTIFICATIONS
        Manifest.permission.CAMERA -> KEY_CAMERA
        Manifest.permission.ACCESS_COARSE_LOCATION,
        Manifest.permission.ACCESS_FINE_LOCATION -> KEY_LOCATION
        else -> null
    }

    /** Actual optional permission grants; pickers and optional map/battery are separate. */
    fun coreReadyCount(context: Context): Pair<Int, Int> {
        val states = listOf(
            isNotificationsEnabled(context),
            isLocationGranted(context) && isLocationServiceEnabled(context),
            isCameraGranted(context),
        )
        return states.count { it } to states.size
    }
}
