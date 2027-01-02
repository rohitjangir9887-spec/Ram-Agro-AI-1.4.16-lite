package me.rerere.rikkahub.service.scanner

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.ramagro.ai.FarmLocalVision
import com.ramagro.ai.FarmLocalVisionStatus
import com.ramagro.ai.FarmLocalVisionBusyException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/** No network constraint, provider, upload, notification or user-message write. Only local inference. */
class SmartScanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString("id")?.takeIf(SmartScanPolicy::validId) ?: return Result.failure()
        val revision = inputData.getLong("revision", -1L).takeIf { it >= 0L } ?: return Result.failure()
        val store = SmartScanJobs.get(applicationContext)
        if (!store.acquire(id)) return Result.retry()
        try {
            val job = store.claim(id, revision) ?: return Result.success()
            return try {
                val uri = store.photo(job) ?: run { store.failure(job, "photo_unavailable"); return Result.failure() }
                val result = withTimeout((job.timeoutSeconds.takeIf { it in SmartScanAdminLimits.timeouts } ?: 90) * 1000L) { FarmLocalVision.analyze(applicationContext, uri, job.language) }
                if (result.ocrStatus == FarmLocalVisionStatus.Failed && result.labelsStatus == FarmLocalVisionStatus.Failed) {
                    store.failure(job, "analysis_unavailable")
                    return Result.failure()
                }
                store.finish(job, result.summary, result.ocrText, result.labels.map { SmartScanLabel(it.name, it.score) }, result.ocrStatus.name, result.labelsStatus.name)
                Result.success()
            } catch (_: FarmLocalVisionBusyException) {
                if (runAttemptCount < 3) { store.busy(job); Result.retry() }
                else { store.failure(job, "analysis_busy"); Result.failure() }
            } catch (_: TimeoutCancellationException) { store.failure(job, "analysis_timeout"); Result.failure() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { store.failure(job, "analysis_unavailable"); Result.failure() }
        } finally { store.release(id) }
    }
}
