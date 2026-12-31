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
}
