package me.rerere.rikkahub.weather

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import androidx.work.workDataOf
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.rerere.rikkahub.service.workManagerOrNull

internal enum class WeatherBackgroundState {
    Off, NoPublicTown, Pending, Enabled, SchedulerUnavailable, ConsentSaveFailed,
}

/** This non-secret capability identifies a reviewed town and selection revision, not its coordinates. */
internal data class WeatherBackgroundGrant(
    val generation: String,
    val selectionRevision: String,
    val publicPlaceId: Long,
)

internal fun WeatherSelection.hasPublicBackgroundTown(): Boolean =
    place?.let { !it.isApproximateWeatherArea() && it.id > 0 && it.name.isNotBlank() &&
        it.country.isNotBlank() && it.label.none(Char::isISOControl) } == true

/**
 * Explicit periodic forecast refresh consent, independent of GPS and notification grants.
 * Every state transition and final cache/post check shares WeatherAndroid's selection lock.
 * No Worker reads a location provider or accepts a location from its work input.
 */
internal object WeatherBackgroundSync {
    internal const val WORK_NAME = "ram_agro_weather_background_v1"
    internal const val GENERATION_INPUT = "consent_generation"
    internal const val INTERVAL_HOURS = 3L
    // Separate private preferences: the app never infers this choice from the old refresh-alert flag.
    internal const val PREFS = "ram_agro_weather_background_v1"
    private const val GENERATION = "generation"
    private const val REVISION = "selection_revision"
    private const val PLACE_ID = "public_place_id"
    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private var schedulerStatus: Pair<String, WeatherBackgroundState>? = null
    private var saveFailed = false
    private var blockedGeneration: String? = null

    private fun selected(context: Context): WeatherSelection = try {
        WeatherAndroid.repository(context).selection()
    } catch (_: RuntimeException) { WeatherSelection(null, "unavailable") }

    private fun durableGrant(context: Context): WeatherBackgroundGrant? = try {
        val values = prefs(context).all
        val generation = values[GENERATION] as? String
        val revision = values[REVISION] as? String
        val id = values[PLACE_ID] as? Long
        if (generation == null || generation.length != 36 ||
            runCatching { UUID.fromString(generation).toString() != generation }.getOrDefault(true) ||
            revision.isNullOrBlank() || id == null || id <= 0L || id == Long.MAX_VALUE) null
        else WeatherBackgroundGrant(generation, revision, id)
    } catch (_: RuntimeException) { null }

    fun currentGrant(context: Context): WeatherBackgroundGrant? = synchronized(WeatherAndroid.lock) {
        val grant = durableGrant(context) ?: return@synchronized null
        val place = selected(context)
        grant.takeIf {
            !saveFailed && blockedGeneration != it.generation &&
                place.hasPublicBackgroundTown() && it.selectionRevision == place.revision &&
                place.place?.id == it.publicPlaceId
        }
    }

    fun state(context: Context): WeatherBackgroundState = synchronized(WeatherAndroid.lock) {
        if (saveFailed) return@synchronized WeatherBackgroundState.ConsentSaveFailed
        val grant = currentGrant(context) ?: return@synchronized (
            if (selected(context).hasPublicBackgroundTown()) WeatherBackgroundState.Off
            else WeatherBackgroundState.NoPublicTown
        )
        schedulerStatus?.takeIf { it.first == grant.generation }?.second ?: WeatherBackgroundState.Pending
    }

    /**
     * Only a reviewed public GeoNames town can be enabled. GPS nearest towns are suggestions,
     * never automatic authorization. A stale UI cannot authorize a newer revision.
     * Disable ignores the UI selection, and synchronously revokes before attempting cancellation.
     */
    suspend fun setEnabled(
        context: Context, enabled: Boolean, expectedSelection: WeatherSelection,
    ): WeatherBackgroundState = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        if (!enabled) {
            synchronized(WeatherAndroid.lock) { revoke(app, cancel = true) }
            return@withContext state(app)
        }
        val grant = synchronized(WeatherAndroid.lock) {
            val chosen = selected(app)
            if (chosen != expectedSelection || !chosen.hasPublicBackgroundTown())
                return@synchronized null
            currentGrant(app)?.let { return@synchronized it }
            val newGrant = WeatherBackgroundGrant(
                UUID.randomUUID().toString(), chosen.revision, requireNotNull(chosen.place).id,
            )
            val saved = try {
                prefs(app).edit().clear().putString(GENERATION, newGrant.generation)
                    .putString(REVISION, newGrant.selectionRevision)
                    .putLong(PLACE_ID, newGrant.publicPlaceId).commit()
            } catch (_: RuntimeException) { false }
            saveFailed = !saved
            if (!saved) {
                blockedGeneration = newGrant.generation
                cancelWork(app)
                return@synchronized null
            }
            blockedGeneration = null
            schedulerStatus = newGrant.generation to WeatherBackgroundState.Pending
            newGrant
        }
        if (grant == null) return@withContext state(app)
        reconcile(app)
        state(app)
    }

    /** Called before durable selection changes. No work is created for default-off users. */
    fun selectionWillChange(context: Context) = synchronized(WeatherAndroid.lock) {
        val hasRecord = try { prefs(context).all.isNotEmpty() } catch (_: RuntimeException) { true }
        if (hasRecord || schedulerStatus != null || saveFailed) revoke(context.applicationContext, cancel = true)
    }

    private fun revoke(context: Context, cancel: Boolean) {
        blockedGeneration = durableGrant(context)?.generation ?: blockedGeneration
        val saved = try { prefs(context).edit().clear().commit() } catch (_: RuntimeException) { false }
        saveFailed = !saved
        schedulerStatus = null
        if (cancel) cancelWork(context)
    }

    private fun cancelWork(context: Context) {
        // No second WorkManager initialization for tests or an unavailable platform.
        // Production startup initializes it once. A stale queued worker fails the grant check.
        try {
            if (WorkManager.isInitialized()) WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        } catch (_: RuntimeException) { /* Durable revoke still guards every request/write. */ }
          catch (_: LinkageError) { /* Unsupported/OEM WorkManager. */ }
    }

    internal fun workInput(grant: WeatherBackgroundGrant) = workDataOf(GENERATION_INPUT to grant.generation)

    internal fun request(grant: WeatherBackgroundGrant) =
        PeriodicWorkRequestBuilder<WeatherBackgroundRefreshWorker>(INTERVAL_HOURS, TimeUnit.HOURS)
            .setInitialDelay(INTERVAL_HOURS, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(workInput(grant))
            .build()

    /** Reconcile durable choice after startup, or after explicit consent; no GPS or network call. */
    suspend fun reconcile(
        context: Context, manager: WorkManager? = null, allowInitialize: Boolean = true,
    ): Unit = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val grant = synchronized(WeatherAndroid.lock) {
            val active = currentGrant(app)
            if (active == null) {
                // Clean malformed/stale authorization and cancel obsolete work. Default off needs no initialization.
                val hasRecord = try { prefs(app).all.isNotEmpty() } catch (_: RuntimeException) { true }
                if (hasRecord) revoke(app, cancel = true) else cancelWork(app)
            }
            active
        } ?: return@withContext
        val wm = manager ?: if (allowInitialize) app.workManagerOrNull() else null
        val operation = synchronized(WeatherAndroid.lock) {
            if (currentGrant(app) != grant) return@synchronized null
            schedulerStatus = grant.generation to WeatherBackgroundState.Pending
            try { wm?.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request(grant)) }
            catch (_: RuntimeException) { null }
            catch (_: LinkageError) { null }
        }
        val registered = if (operation == null) false else try {
            withTimeoutOrNull(10_000L) { operation.await(); true } ?: false
        } catch (cancelled: CancellationException) { throw cancelled }
          catch (_: Exception) { false }
        synchronized(WeatherAndroid.lock) {
            if (currentGrant(app) == grant) schedulerStatus = grant.generation to
                if (registered) WeatherBackgroundState.Enabled else WeatherBackgroundState.SchedulerUnavailable
        }
    }

    /** The callback is for a short synchronous final DB/cache reservation or OS post, not transport. */
    fun <T> withCurrentAuthorization(
        context: Context, grant: WeatherBackgroundGrant, block: () -> T,
    ): T? = synchronized(WeatherAndroid.lock) {
        if (currentGrant(context) != grant) null else block()
    }

    internal fun authorizedStore(
        context: Context, grant: WeatherBackgroundGrant, store: WeatherStore,
    ): WeatherStore = object : WeatherStore {
        override fun selection(): WeatherSelection =
            withCurrentAuthorization(context, grant) { store.selection() } ?: WeatherSelection(null, "revoked")
        override fun read(): StoredWeather? = withCurrentAuthorization(context, grant) { store.read() }
        override fun write(value: StoredWeather) {
            withCurrentAuthorization(context, grant) {
                store.writeIfCurrent(value, store.selection())
            }
        }
        override fun writeIfCurrent(value: StoredWeather, selection: WeatherSelection): Boolean =
            withCurrentAuthorization(context, grant) { store.writeIfCurrent(value, selection) } ?: false
        override fun select(place: WeatherPlace): Unit = throw UnsupportedOperationException("Background selection is read-only")
        override fun clear(): Unit = throw UnsupportedOperationException("Background selection is read-only")
    }
}

/** WorkManager reconstructs this worker from the primary app. Only the authorization UUID is input. */
class WeatherBackgroundRefreshWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val grant = WeatherBackgroundSync.currentGrant(applicationContext)
            ?.takeIf { it.generation == inputData.getString(WeatherBackgroundSync.GENERATION_INPUT) }
            ?: return@withContext Result.success()
        try {
            val repository = WeatherAndroid.backgroundRepository(applicationContext, grant)
            val selection = repository.selection()
            if (!selection.hasPublicBackgroundTown() || selection.revision != grant.selectionRevision)
                return@withContext Result.success()
            // Cache-first, serialized with foreground requests; the store's write is atomically guarded.
            val snapshot = repository.refreshSelectedHome(selected = selection)
            val current = snapshot?.ageAt(System.currentTimeMillis())
            if (current != null && current.origin != WeatherOrigin.OfflineCache &&
                WeatherBackgroundSync.currentGrant(applicationContext) == grant) {
                WeatherScheduledAlertBridge.dispatch(applicationContext, grant, current)
            }
            // No aggressive retries on rate-limit, offline, stale provider data or unavailable service.
            // The next inexact periodic window (or explicit foreground refresh) may try again.
            Result.success()
        } catch (cancelled: CancellationException) { throw cancelled }
          catch (_: Exception) { Result.success() }
    }
}
