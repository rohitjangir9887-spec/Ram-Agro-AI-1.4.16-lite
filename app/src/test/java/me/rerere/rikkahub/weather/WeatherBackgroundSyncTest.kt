package me.rerere.rikkahub.weather

import android.app.Application
import android.content.Context
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WeatherBackgroundSyncTest {
    private lateinit var context: Context
    private val town = WeatherPlace(1269515, "Jaipur", "Rajasthan", "India", 26.91243, 75.78727)
    private val other = town.copy(id = 1256320, name = "Sikar", latitude = 27.61206)
    private fun repo() = WeatherAndroid.repository(context)
    private fun consent() = context.getSharedPreferences(WeatherBackgroundSync.PREFS, Context.MODE_PRIVATE)

    @Before fun clean() {
        context = RuntimeEnvironment.getApplication()
        repo().forget()
        runBlocking { WeatherBackgroundSync.setEnabled(context, false, repo().selection()) }
        consent().edit().clear().commit()
    }

    /** Seed a valid durable decision to test restart/revocation independent of WorkManager. */
    private fun seedGrant(): WeatherBackgroundGrant {
        repo().choose(town)
        val selection = repo().selection()
        val grant = WeatherBackgroundGrant(UUID.randomUUID().toString(), selection.revision, town.id)
        consent().edit().putString("generation", grant.generation)
            .putString("selection_revision", grant.selectionRevision)
            .putLong("public_place_id", grant.publicPlaceId).commit()
        assertEquals(grant, WeatherBackgroundSync.currentGrant(context))
        return grant
    }

    @Test fun defaultOffAndGpsCannotAuthorizePeriodicForecast() = runBlocking {
        assertEquals(WeatherBackgroundState.NoPublicTown, WeatherBackgroundSync.state(context))
        repo().choose(approximateWeatherPlace(26.91243, 75.78727, "Current area")!!)
        assertEquals(WeatherBackgroundState.NoPublicTown, WeatherBackgroundSync.setEnabled(context, true, repo().selection()))
        assertNull(WeatherBackgroundSync.currentGrant(context))
        repo().choose(town)
        assertEquals(WeatherBackgroundState.Off, WeatherBackgroundSync.state(context))
        assertNull(WeatherBackgroundSync.currentGrant(context))
        assertTrue(consent().all.isEmpty())
    }

    @Test fun malformedGrantAndStaleReviewedTownFailClosed() = runBlocking {
        repo().choose(town)
        val reviewed = repo().selection()
        consent().edit().putString("generation", "invalid").putInt("public_place_id", 1)
            .putString("selection_revision", reviewed.revision).commit()
        assertNull(WeatherBackgroundSync.currentGrant(context))
        repo().choose(other)
        repo().choose(town)
        assertEquals(WeatherBackgroundState.Off, WeatherBackgroundSync.setEnabled(context, true, reviewed))
        assertNull(WeatherBackgroundSync.currentGrant(context))
    }

    @Test fun townChangeAndForgetRevokeGrantAndRejectLateWrite() {
        val grant = seedGrant()
        repo().choose(other)
        repo().choose(town)
        assertNull(WeatherBackgroundSync.currentGrant(context))
        assertNull(WeatherBackgroundSync.withCurrentAuthorization(context, grant) { "unexpected" })
        val next = seedGrant()
        repo().forget()
        assertNull(WeatherBackgroundSync.currentGrant(context))
        assertNull(WeatherBackgroundSync.withCurrentAuthorization(context, next) { "unexpected" })
    }

    @Test fun explicitDisableRejectsOldSameSelectionStoreWriteAndFinalPost() = runBlocking {
        val grant = seedGrant()
        val selection = repo().selection()
        val guarded = WeatherBackgroundSync.authorizedStore(context, grant, object : WeatherStore {
            override fun selection() = selection
            override fun read(): StoredWeather? = null
            override fun write(value: StoredWeather) = error("late background write")
            override fun select(place: WeatherPlace) = Unit
            override fun clear() = Unit
            override fun writeIfCurrent(value: StoredWeather, selection: WeatherSelection): Boolean =
                error("late background write")
        })
        assertEquals(selection, guarded.selection())
        assertEquals(WeatherBackgroundState.Off, WeatherBackgroundSync.setEnabled(context, false, selection))
        assertEquals(selection, repo().selection()) // revoke did not erase town/cache
        assertNull(guarded.selection().place)
        assertFalse(guarded.writeIfCurrent(StoredWeather(town, 100L, "{}"), selection))
        assertNull(WeatherBackgroundSync.withCurrentAuthorization(context, grant) { error("late post") })
    }

    @Test fun initializedWorkManagerUsesOneUniquePeriodicRequestAndCancelsOnRevoke() = runBlocking {
        WorkManagerTestInitHelper.initializeTestWorkManager(context,
            Configuration.Builder().setExecutor(SynchronousExecutor()).build())
        val wm = WorkManager.getInstance(context)
        repo().choose(town)
        val reviewed = repo().selection()
        assertEquals(WeatherBackgroundState.Enabled, WeatherBackgroundSync.setEnabled(context, true, reviewed))
        val grant = requireNotNull(WeatherBackgroundSync.currentGrant(context))
        assertEquals(town.id, grant.publicPlaceId)
        // Only opaque consent metadata is queued. Inspect the real registered WorkInfo
        // through the public WorkManager API instead of internal WorkSpec accessors.
        assertEquals(setOf(WeatherBackgroundSync.GENERATION_INPUT), WeatherBackgroundSync.workInput(grant).keyValueMap.keys)
        WeatherBackgroundSync.reconcile(context, wm)
        val infos = wm.getWorkInfosForUniqueWork(WeatherBackgroundSync.WORK_NAME).get(10, TimeUnit.SECONDS)
        val active = infos.single { !it.state.isFinished }
        assertEquals(TimeUnit.HOURS.toMillis(3), requireNotNull(active.periodicityInfo).repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(3), active.initialDelayMillis)
        assertEquals(androidx.work.NetworkType.CONNECTED, active.constraints.requiredNetworkType)
        assertEquals(grant, WeatherBackgroundSync.currentGrant(context))
        assertEquals(WeatherBackgroundState.Off, WeatherBackgroundSync.setEnabled(context, false, reviewed))
        val after = wm.getWorkInfosForUniqueWork(WeatherBackgroundSync.WORK_NAME).get(10, TimeUnit.SECONDS)
        assertTrue(after.all { it.state == WorkInfo.State.CANCELLED || it.state.isFinished })
        assertNull(WeatherBackgroundSync.currentGrant(context))
    }
    @Test fun revokedGenerationCannotEnqueueNetworkCallEvenWhenUrlAlreadyBuilt() = runBlocking {
        val grant = seedGrant()
        WeatherBackgroundSync.setEnabled(context, false, repo().selection())
        val enqueued = java.util.concurrent.atomic.AtomicInteger(0)
        val client = okhttp3.OkHttpClient.Builder().eventListener(object : okhttp3.EventListener() {
            override fun callStart(call: okhttp3.Call) { enqueued.incrementAndGet() }
        }).build()
        val transport = OpenWeatherTransport(client, dispatch = { enqueue ->
            WeatherBackgroundSync.withCurrentAuthorization(context, grant) { enqueue(); true } ?: false
        })
        val failure = try {
            transport.read(WeatherEndpoints.forecast(town))
            throw AssertionError("Revoked consent dispatched a request")
        } catch (expected: WeatherFailure) { expected }
        assertEquals(WeatherIssue.InvalidData, failure.issue)
        assertEquals(0, enqueued.get())
    }

}
