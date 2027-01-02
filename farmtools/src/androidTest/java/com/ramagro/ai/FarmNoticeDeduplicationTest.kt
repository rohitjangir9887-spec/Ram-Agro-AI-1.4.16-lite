package com.ramagro.ai

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.ramagro.ai.data.local.RamAgroDatabase
import com.ramagro.ai.data.local.UserPrefsStore
import com.ramagro.ai.data.remote.ZeroCostApiService
import com.ramagro.ai.data.repository.AgriRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class FarmNoticeDeduplicationTest {
    @Test fun sameWarningInsertedOnlyOnceUnderConcurrentRefreshes() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, RamAgroDatabase::class.java).build()
        try {
            val repo = AgriRepository(db, UserPrefsStore(context), ZeroCostApiService(db.weatherCacheDao()))
            val results = coroutineScope { (1..8).map { async(Dispatchers.IO) {
                repo.insertDedupedNotification("weather", "Rain", "Regional model", "wx_public_rain_today")
            } }.awaitAll() }
            assertEquals(1, results.count { it })
            assertEquals(1, db.notificationDao().countByDedupeKey("wx_public_rain_today"))
            assertFalse(repo.insertDedupedNotification("weather", "Rain", "Regional model", "wx_public_rain_today"))
        } finally { db.close() }
    }

    @Test fun scheduledNoticeChecksLegacyKeyAndRecordsHonestPostStatus() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, RamAgroDatabase::class.java).build()
        try {
            val repo = AgriRepository(db, UserPrefsStore(context), ZeroCostApiService(db.weatherCacheDao()))
            assertTrue(repo.insertDedupedNotification("weather", "Previous refresh", "Model", "wx_5_rain_today"))
            assertFalse(repo.insertDedupedNotification("weather_pending", "Scheduled", "Model", "wx_pub_town_rain_today", "wx_5_rain_today"))
            val key = "wx_pub_town_wind_today"
            val wins = coroutineScope { (1..8).map { async(Dispatchers.IO) {
                repo.insertDedupedNotification("weather_pending", "Wind", "Model", key, "wx_5_wind_today")
            } }.awaitAll() }
            assertEquals(1, wins.count { it })
            repo.resolveScheduledWeatherNotice(key, "weather_requested")
            assertEquals("weather_requested", repo.notificationsFlow.first().single { it.dedupeKey == key }.type)
            assertFalse(repo.insertDedupedNotification("weather", "Refresh", "Model", key, "wx_5_wind_today"))
            val revoked = "wx_pub_town_frost_today"
            assertTrue(repo.insertDedupedNotification("weather_pending", "Frost", "Model", revoked))
            repo.resolveScheduledWeatherNotice(revoked, "weather_revoked")
            assertEquals(0, db.notificationDao().countByDedupeKey(revoked))
        } finally { db.close() }
    }
}
