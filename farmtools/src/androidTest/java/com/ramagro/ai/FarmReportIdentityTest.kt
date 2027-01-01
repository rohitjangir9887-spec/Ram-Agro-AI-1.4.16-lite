package com.ramagro.ai

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.ramagro.ai.data.local.RamAgroDatabase
import com.ramagro.ai.data.local.UserPrefsStore
import com.ramagro.ai.data.model.PestRadarReport
import com.ramagro.ai.data.model.PestReportCategory
import com.ramagro.ai.data.remote.ZeroCostApiService
import com.ramagro.ai.data.repository.AgriRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

/** Isolated local DB only; no actual farmer records or remote services. */
class FarmReportIdentityTest {
    private fun pest(issue: String) = PestRadarReport(
        id = "", category = PestReportCategory.values().first(), crop = "QA crop",
        pestOrDisease = issue, symptoms = "QA observation", cropStage = "unknown",
        severity = "unknown", observationDate = "2027-01-01", lastUpdatedDate = "2027-01-01",
        locationLabel = "", source = "local observation", isUserOwned = true
    )

    @Test fun concurrentDuplicatePestSubmissionHasOnlyOneWinner() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, RamAgroDatabase::class.java).build()
        try {
            val repo = AgriRepository(db, UserPrefsStore(context), ZeroCostApiService(db.weatherCacheDao()))
            val results = coroutineScope { (1..16).map { async(Dispatchers.IO) {
                repo.addPestReport(pest("same issue"))
            } }.awaitAll() }
            assertEquals(1, results.count { it })
            assertEquals(1, repo.pestReportsFlow.first().size)
            assertFalse(repo.addPestReport(pest("same issue")))
        } finally { db.close() }
    }

    @Test fun rapidDistinctPestReportsHaveIndependentIdsAndRetainContents() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, RamAgroDatabase::class.java).build()
        try {
            val repo = AgriRepository(db, UserPrefsStore(context), ZeroCostApiService(db.weatherCacheDao()))
            val results = coroutineScope { (1..32).map { index -> async(Dispatchers.IO) {
                repo.addPestReport(pest("issue $index"))
            } }.awaitAll() }
            assertTrue(results.all { it })
            val rows = repo.pestReportsFlow.first()
            assertEquals(32, rows.size)
            assertEquals((1..32).map { "issue $it" }.toSet(), rows.map { it.pestOrDisease }.toSet())
            rows.forEach { assertEquals(it.id.removePrefix("pr_"), UUID.fromString(it.id.removePrefix("pr_")).toString()) }
        } finally { db.close() }
    }

    @Test fun blankScanIdsAreUniqueButExplicitIdsStillUpdateExistingRecord() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, RamAgroDatabase::class.java).build()
        try {
            val repo = AgriRepository(db, UserPrefsStore(context), ZeroCostApiService(db.weatherCacheDao()))
            val template = repo.analyzePlantOffline(category = "observation", crop = "QA crop", affectedPart = "", imagePath = "", location = "").copy(id = "")
            coroutineScope { (1..32).map { index -> async(Dispatchers.IO) {
                repo.saveReport(template.copy(subtitle = "observation $index"))
            } }.awaitAll() }
            val rows = repo.reportsFlow.first()
            assertEquals(32, rows.size)
            assertEquals((1..32).map { "observation $it" }.toSet(), rows.map { it.subtitle }.toSet())
            rows.forEach { assertEquals(it.id.removePrefix("rep_"), UUID.fromString(it.id.removePrefix("rep_")).toString()) }
            val chosen = rows.first()
            repo.saveReport(chosen.copy(subtitle = "updated observation"))
            assertEquals(32, repo.reportsFlow.first().size)
            assertEquals("updated observation", repo.reportsFlow.first().single { it.id == chosen.id }.subtitle)
        } finally { db.close() }
    }
}
