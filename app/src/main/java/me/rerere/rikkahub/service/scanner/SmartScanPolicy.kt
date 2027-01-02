package me.rerere.rikkahub.service.scanner

import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.util.UUID

@Serializable
internal enum class SmartScanPhase { WAITING_RECEIPT, QUEUED, RUNNING, COMPLETED, FAILED, CANCELLED, DELETED }
@Serializable
internal enum class SmartScanOverviewPhase { NONE, RUNNING, COMPLETED, FAILED }
@Serializable
internal data class SmartScanLabel(val name: String, val score: Float)
@Serializable
internal data class SmartScanJob(
    val id: String,
    val resultMessageId: String,
    val requestDigest: String,
    val language: String,
    val attachmentDigest: String = "",
    val phase: SmartScanPhase = SmartScanPhase.WAITING_RECEIPT,
    val revision: Long = 0,
    val summary: String = "",
    val ocrText: String = "",
    val labels: List<SmartScanLabel> = emptyList(),
    val ocrStatus: String = "",
    val labelsStatus: String = "",
    val error: String = "",
    val onlineAuthorized: Boolean = false,
    val createdAtMs: Long = 0,
    val completedAtMs: Long = 0,
    val timeoutSeconds: Int = 90,
    val overviewPhase: SmartScanOverviewPhase = SmartScanOverviewPhase.NONE,
    val overviewText: String = "",
    val overviewPreviousText: String = "",
    val overviewToken: String = "",
    val overviewSession: String = "",
    val overviewError: String = "",
)
internal object SmartScanPolicy {
    const val MAX_ROWS = 128
    const val MAX_ACTIVE = 3
    const val WAITING_TTL_MS = 24 * 60 * 60_000L
    fun expiredWaiting(job: SmartScanJob, now: Long): Boolean = job.phase == SmartScanPhase.WAITING_RECEIPT &&
        (job.createdAtMs <= 0 || job.createdAtMs > now || now - job.createdAtMs >= WAITING_TTL_MS)
    fun validId(id: String) = runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)
    fun digest(value: String): String = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
    fun active(phase: SmartScanPhase) = phase in setOf(SmartScanPhase.WAITING_RECEIPT, SmartScanPhase.QUEUED, SmartScanPhase.RUNNING)
    fun canPrepare(rows: List<SmartScanJob>) = rows.size < MAX_ROWS && rows.count { active(it.phase) } < MAX_ACTIVE
    fun sameReceipt(job: SmartScanJob, request: String, attachmentId: String): Boolean =
        attachmentId.isNotBlank() && job.requestDigest == digest(request) &&
            (job.attachmentDigest.isBlank() || job.attachmentDigest == digest(attachmentId))
    fun claim(job: SmartScanJob, revision: Long): SmartScanJob? = job.takeIf {
        it.revision == revision && it.attachmentDigest.isNotBlank() && it.phase in setOf(SmartScanPhase.QUEUED, SmartScanPhase.RUNNING)
    }?.copy(phase = SmartScanPhase.RUNNING, error = "")
    fun complete(job: SmartScanJob, revision: Long, summary: String, text: String, labels: List<SmartScanLabel>, ocrStatus: String, labelsStatus: String, now: Long = System.currentTimeMillis()): SmartScanJob? =
        job.takeIf { it.revision == revision && it.phase == SmartScanPhase.RUNNING }?.copy(
            phase = SmartScanPhase.COMPLETED, completedAtMs = now, summary = summary.take(4000), ocrText = text.take(16000),
            labels = labels.filter { it.score.isFinite() && it.score in 0f..1f && it.name.isNotBlank() }
                .take(24).map { it.copy(name = it.name.take(200)) }, ocrStatus = ocrStatus.take(40), labelsStatus = labelsStatus.take(40), error = "",
        )
    fun cancel(job: SmartScanJob, delete: Boolean): SmartScanJob = job.copy(
        phase = if (delete) SmartScanPhase.DELETED else SmartScanPhase.CANCELLED,
        revision = job.revision + 1, summary = "", ocrText = "", labels = emptyList(),
        ocrStatus = "", labelsStatus = "", error = "", onlineAuthorized = false,
        overviewPhase = SmartScanOverviewPhase.NONE, overviewText = "", overviewPreviousText = "", overviewToken = "", overviewSession = "", overviewError = "",
    )
    fun retry(job: SmartScanJob): SmartScanJob? = job.takeIf {
        it.phase in setOf(SmartScanPhase.FAILED, SmartScanPhase.CANCELLED) && it.attachmentDigest.isNotBlank()
    }?.copy(phase = SmartScanPhase.QUEUED, revision = job.revision + 1, error = "", onlineAuthorized = false,
        overviewPhase = SmartScanOverviewPhase.NONE, overviewText = "", overviewPreviousText = "", overviewToken = "", overviewSession = "", overviewError = "")

    /** No raw reviewed prompt or temporary chat stored; one explicit claim per completed scan revision. */
    fun beginOverview(job: SmartScanJob, revision: Long, token: String, session: String, replaceCompleted: Boolean = false): SmartScanJob? = job.takeIf {
        it.phase == SmartScanPhase.COMPLETED && it.revision == revision && it.attachmentDigest.isNotBlank() &&
            (it.overviewPhase in setOf(SmartScanOverviewPhase.NONE, SmartScanOverviewPhase.FAILED) ||
                (replaceCompleted && it.overviewPhase == SmartScanOverviewPhase.COMPLETED)) && validId(token) && validId(session)
    }?.copy(overviewPhase = SmartScanOverviewPhase.RUNNING, overviewText = "",
        overviewPreviousText = if (job.overviewPhase == SmartScanOverviewPhase.COMPLETED) job.overviewText else job.overviewPreviousText,
        overviewToken = token, overviewSession = session, overviewError = "")

    fun finishOverview(job: SmartScanJob, revision: Long, token: String, session: String, text: String?): SmartScanJob? {
        if (job.phase != SmartScanPhase.COMPLETED || job.revision != revision ||
            job.overviewPhase != SmartScanOverviewPhase.RUNNING || !validId(token) || job.overviewToken != token || job.overviewSession != session) return null
        val answer = text?.trim()
        // Reject over-limit rather than silently storing a cut/truncated provider answer.
        val complete = !answer.isNullOrBlank() && answer.length <= 16000
        return job.copy(overviewPhase = if (complete) SmartScanOverviewPhase.COMPLETED else SmartScanOverviewPhase.FAILED,
            overviewText = if (complete) answer.orEmpty() else "", overviewToken = "", overviewSession = "",
            overviewError = if (complete) "" else if ((answer?.length ?: 0) > 16000) "output_limit" else "generation_failed")
    }

    /** Old process's in-flight online text request is interrupted, never replayed. */
    fun recoverOverview(job: SmartScanJob, session: String): SmartScanJob =
        if (job.overviewPhase == SmartScanOverviewPhase.RUNNING && job.overviewSession != session)
            job.copy(overviewPhase = SmartScanOverviewPhase.FAILED, overviewText = "", overviewToken = "", overviewSession = "", overviewError = "interrupted")
        else job
}
