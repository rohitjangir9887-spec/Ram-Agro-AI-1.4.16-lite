package me.rerere.rikkahub.service.scanner

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.ramagro.ai.FarmLocalVision
import com.ramagro.ai.FarmLocalVisionStatus
import com.ramagro.ai.FarmLocalVisionMode
import com.ramagro.ai.FarmLocalVisionBusyException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** No network constraint, provider, upload, notification or user-message write. Only local inference. */
class SmartScanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString("id")?.takeIf(SmartScanPolicy::validId) ?: return Result.failure()
        val revision = inputData.getLong("revision", -1L).takeIf { it >= 0L } ?: return Result.failure()
        val store = SmartScanJobs.get(applicationContext)
        val ocrToken = inputData.getString("ocr_token")
        if (ocrToken != null && !SmartScanPolicy.validId(ocrToken)) return Result.failure()
        if (!store.acquire(id)) return Result.retry()
        try {
            if (ocrToken != null) return runOcr(store, id, revision, ocrToken)
            val job = store.claim(id, revision) ?: return Result.success()
            return try {
                val (uri, ocrOnly) = store.primaryInput(job) ?: run { store.failure(job, "photo_unavailable"); return Result.failure() }
                val mode = if (ocrOnly) FarmLocalVisionMode.OcrOnly else FarmLocalVisionMode.VisualOnly
                val result = withTimeout((job.timeoutSeconds.takeIf { it in SmartScanAdminLimits.timeouts } ?: 90) * 1000L) {
                    FarmLocalVision.analyze(applicationContext, uri, job.language, mode)
                }
                if ((ocrOnly && result.ocrStatus == FarmLocalVisionStatus.Failed) ||
                    (!ocrOnly && result.labelsStatus == FarmLocalVisionStatus.Failed)) {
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

    /** Runs one explicitly requested local OCR on the original completed scan receipt. */
    private suspend fun runOcr(store: SmartScanJobs, id: String, revision: Long, token: String): Result {
        val job = store.claimOcr(id, revision, token) ?: return Result.success()
        return try {
            val result = withTimeout((job.timeoutSeconds.takeIf { it in SmartScanAdminLimits.timeouts } ?: 90) * 1000L) {
                val uri = store.ocrInput(job) ?: return@withTimeout null
                currentCoroutineContext().ensureActive()
                FarmLocalVision.analyze(applicationContext, uri, job.language, FarmLocalVisionMode.OcrOnly)
            } ?: run { store.failOcr(job); return Result.failure() }
            if (result.ocrStatus == FarmLocalVisionStatus.Failed) {
                store.failOcr(job); Result.failure()
            } else if (store.finishOcr(job, result.ocrText, result.ocrStatus.name)) Result.success()
            else Result.failure()
        } catch (_: FarmLocalVisionBusyException) {
            if (runAttemptCount < 3) { store.busyOcr(job); Result.retry() }
            else { store.failOcr(job); Result.failure() }
        } catch (_: TimeoutCancellationException) { store.failOcr(job); Result.failure() }
        catch (c: CancellationException) { throw c }
        catch (_: Exception) { store.failOcr(job); Result.failure() }
    }
}
