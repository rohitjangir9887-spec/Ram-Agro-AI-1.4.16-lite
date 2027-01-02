package me.rerere.rikkahub.service.scanner

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.await
import androidx.work.workDataOf
import com.ramagro.ai.FarmVisionContract
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.FarmVisionOrigin
import me.rerere.rikkahub.data.model.chatAttachmentId
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.FarmPhotoReceipt
import me.rerere.rikkahub.data.repository.reviewedFarmPhotoReceipt
import me.rerere.rikkahub.service.workManagerOrNull
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.io.File
import java.util.UUID
import kotlin.uuid.Uuid

/** Durable local-only jobs. Actual photo remains owned by its chat attachment; no path, photo or
 * OCR text is sent to WorkManager or copied to a public directory. A minimal DELETED record
 * preserves the local-only protection for a still-existing conversation. */
internal class SmartScanJobs private constructor(private val app: Context) : KoinComponent {
    companion object {
        @Volatile private var instance: SmartScanJobs? = null
        fun get(context: Context): SmartScanJobs = instance ?: synchronized(this) {
            instance ?: SmartScanJobs(context.applicationContext).also { instance = it }
        }
        fun workName(id: String, revision: Long) = "ramagro.local-scan.$id.$revision"
        fun ocrWorkName(id: String, revision: Long, token: String) = "${workName(id, revision)}.ocr.$token"
    }
    private val conversations: ConversationRepository by inject()
    private val json = Json { ignoreUnknownKeys = true }
    private val store = PreferenceDataStoreFactory.create { File(app.noBackupFilesDir, "local_smart_scans.preferences_pb") }
    private val key = stringPreferencesKey("records_v1")
    private val running = mutableSetOf<String>()
    private val overviewSession = UUID.randomUUID().toString()
    private fun decode(raw: String?): List<SmartScanJob> = raw?.let { json.decodeFromString<List<SmartScanJob>>(it) } ?: emptyList()
    private val rows = store.data.map { decode(it[key]) }
    fun observe(id: Uuid): Flow<SmartScanJob?> = rows.map { list -> list.singleOrNull { it.id == id.toString() } }
    data class UiObservation(val job: SmartScanJob? = null, val unavailable: Boolean = false)
    // Never weaken the raw flow used by transport/receipt checks; only the UI catches malformed local data.
    fun observeUi(id: Uuid): Flow<UiObservation> = observe(id).map { UiObservation(it) }.catch { failure ->
        if (failure is CancellationException) throw failure
        emit(UiObservation(unavailable = true))
    }
    fun history(): Flow<List<SmartScanJob>> = rows.map { list -> list.filter { it.phase != SmartScanPhase.DELETED }.asReversed() }
    private suspend fun find(id: Uuid) = observe(id).first()
    private suspend fun change(id: String, block: (SmartScanJob) -> SmartScanJob?): SmartScanJob? {
        var result: SmartScanJob? = null
        store.edit { prefs ->
            val list = decode(prefs[key]); val old = list.singleOrNull { it.id == id } ?: return@edit
            val next = block(old) ?: return@edit
            prefs[key] = json.encodeToString(list.map { if (it.id == id) next else it })
            result = next
        }
        return result
    }
    /** Called only from current explicit local scan action, before chat receipt is committed. */
    suspend fun prepare(id: Uuid, request: String, language: String): SmartScanJob {
        check(FarmVisionContract.isShortRequest(request))
        val digest = SmartScanPolicy.digest(request)
        var result: SmartScanJob? = null
        store.edit { prefs ->
            val list = decode(prefs[key]); val existing = list.singleOrNull { it.id == id.toString() }
            if (existing != null) {
                check(existing.requestDigest == digest && existing.phase != SmartScanPhase.DELETED) { "Scan receipt changed" }
                result = existing
            } else {
                check(SmartScanPolicy.canPrepare(list)) { "Local scan limit reached; finish or remove scans" }
                val new = SmartScanJob(id.toString(), UUID.randomUUID().toString(), digest, if (language == "hi") "hi" else "en", createdAtMs = System.currentTimeMillis(), timeoutSeconds = SmartScanAdminPrefs.read(app).timeoutSeconds)
                prefs[key] = json.encodeToString(list + new)
                result = new
            }
        }
        return requireNotNull(result)
    }
    /** Resolves original durable photo every time. No path can be provided by a worker input. */
    private data class Receipt(val attachmentId: String, val uri: String, val ocrOnly: Boolean)
    private suspend fun receipt(job: SmartScanJob): Receipt? = withContext(Dispatchers.IO) {
        val id = Uuid.parse(job.id)
        val conversation = conversations.getConversationById(id) ?: return@withContext null
        val turn = conversation.messageNodes.flatMap { it.messages }.singleOrNull { it.id == id } ?: return@withContext null
        val text = turn.parts.filterIsInstance<UIMessagePart.Text>().singleOrNull()?.text ?: return@withContext null
        if (reviewedFarmPhotoReceipt(conversation, id, text) != FarmPhotoReceipt.ACCEPTED) return@withContext null
        val image = turn.parts.filterIsInstance<UIMessagePart.Image>().singleOrNull() ?: return@withContext null
        val attachment = image.chatAttachmentId() ?: return@withContext null
        if (!SmartScanPolicy.sameReceipt(job, text, attachment) || !FarmVisionOrigin.isReviewed(app, image.url) ||
            job.id !in FarmVisionOrigin.localScanOwners(app, image.url)) return@withContext null
        val parsed = Uri.parse(image.url)
        if (parsed.scheme != "file" || !parsed.authority.isNullOrEmpty()) return@withContext null
        val file = File(parsed.path ?: return@withContext null).canonicalFile
        if (file.parentFile != File(app.filesDir, "upload").canonicalFile || !file.isFile || file.length() !in 1..FarmVisionContract.MAX_PHOTO_BYTES) return@withContext null
        Receipt(attachment, Uri.fromFile(file).toString(), FarmVisionContract.wantsOcr(text))
    }
    /** Does not infer local consent from a legacy online receipt. Only prepared jobs can run. */
    suspend fun enqueueAccepted(id: Uuid, language: String): SmartScanJob? {
        val old = find(id) ?: return null
        if (old.phase == SmartScanPhase.WAITING_RECEIPT) {
            val accepted = receipt(old) ?: return old
            val next = change(old.id) { current -> current.takeIf { it.revision == old.revision && it.phase == SmartScanPhase.WAITING_RECEIPT }
                ?.copy(attachmentDigest = SmartScanPolicy.digest(accepted.attachmentId), phase = SmartScanPhase.QUEUED) }
            next?.let { enqueue(it) }
        } else if (old.phase == SmartScanPhase.QUEUED) enqueue(old)
        return find(id)
    }
    /** Failed host import with no durable receipt: release only the matching empty preparation. */
    suspend fun abandonPrepared(id: Uuid) {
        val old = find(id)?.takeIf { it.phase == SmartScanPhase.WAITING_RECEIPT } ?: return
        if (conversations.getConversationById(id) != null) return // keep even conflicting receipt, fail closed
        store.edit { prefs ->
            val list = decode(prefs[key])
            if (list.any { it == old }) prefs[key] = json.encodeToString(list.filterNot { it == old })
        }
    }
    suspend fun reconcile(id: Uuid) {
        val old = find(id) ?: return
        if (old.phase == SmartScanPhase.WAITING_RECEIPT) {
            // Check the receipt first: a late committed receipt is never discarded by expiry.
            val updated = enqueueAccepted(id, "")
            if (updated != null && SmartScanPolicy.expiredWaiting(updated, System.currentTimeMillis())) abandonPrepared(id)
        } else if (old.phase == SmartScanPhase.QUEUED) enqueue(old)
        else if (old.phase == SmartScanPhase.RUNNING) {
            val wm = app.workManagerOrNull() ?: run { failure(old, "scheduler_unavailable"); return }
            val hasLiveWork = wm.getWorkInfosForUniqueWorkFlow(workName(old.id, old.revision)).first().any { !it.state.isFinished }
            if (!hasLiveWork && synchronized(running) { old.id !in running }) {
                val queued = change(old.id) { it.takeIf { row -> row == old }?.copy(phase = SmartScanPhase.QUEUED) }
                queued?.let { enqueue(it) }
            }
        } else if (SmartScanPolicy.ocrActive(old)) {
            if (old.ocrStatus == "Queued") enqueueOcr(old)
            else {
                val wm = app.workManagerOrNull() ?: run { failOcr(old); return }
                val existing = wm.getWorkInfosForUniqueWorkFlow(ocrWorkName(old.id, old.revision, old.ocrToken))
                    .first().any { !it.state.isFinished }
                if (!existing && synchronized(running) { old.id !in running }) {
                    val queued = change(old.id) { row -> row.takeIf { it == old }?.copy(ocrStatus = "Queued") }
                    queued?.let { enqueueOcr(it) }
                }
            }
        }
    }
    suspend fun reconcileAll(skipOrphan: (Uuid) -> Boolean = { false }) {
        // The undo ledger is in-memory; at process restart, a non-preparation row whose durable chat is absent is orphaned.
        // Confirm the authoritative conversation lookup inside forgetDeletedConversation and retain the photo owner guard.
        rows.first().filter { it.phase != SmartScanPhase.WAITING_RECEIPT }.forEach { row ->
            val id = Uuid.parse(row.id)
            if (!skipOrphan(id) && conversations.getConversationById(id) == null && !skipOrphan(id)) forgetDeletedConversation(id)
        }
        // Only previous process claims are interrupted; a new foreground review racing
        // this startup work belongs to the current session and stays intact.
        store.edit { prefs ->
            val list = decode(prefs[key]); val repaired = list.map { SmartScanPolicy.recoverOverview(it, overviewSession) }
            if (repaired != list) prefs[key] = json.encodeToString(repaired)
        }
        rows.first().filter(SmartScanPolicy::localWorkActive).forEach { reconcile(Uuid.parse(it.id)) }
        val limits = SmartScanAdminPrefs.read(app)
        if (limits.retentionDays > 0) store.edit { prefs ->
            val list = decode(prefs[key]); val now = System.currentTimeMillis()
            prefs[key] = json.encodeToString(list.map { row -> if (row.expiredCache(now, limits)) SmartScanPolicy.cancel(row, true) else row })
        }
    }
    private suspend fun enqueue(job: SmartScanJob) {
        if (job.phase != SmartScanPhase.QUEUED) return
        try {
            val manager = app.workManagerOrNull() ?: error("Local scheduling unavailable")
            val work = OneTimeWorkRequestBuilder<SmartScanWorker>()
                .setInputData(workDataOf("id" to job.id, "revision" to job.revision)).build()
            manager.enqueueUniqueWork(workName(job.id, job.revision), ExistingWorkPolicy.KEEP, work).await()
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { change(job.id) { it.takeIf { row -> row.phase == SmartScanPhase.QUEUED && row.revision == job.revision }
            ?.copy(phase = SmartScanPhase.FAILED, error = "scheduler_unavailable") } }
    }
    suspend fun cancel(id: Uuid) { stop(id, false) }
    suspend fun delete(id: Uuid) { stop(id, true) }
    private suspend fun stop(id: Uuid, delete: Boolean) {
        val old = find(id) ?: return
        val changed = change(old.id) { it.takeIf { row -> row.phase != SmartScanPhase.DELETED }?.let { row -> SmartScanPolicy.cancel(row, delete) } }
        if (changed != null) {
            runCatching { app.workManagerOrNull()?.cancelUniqueWork(workName(old.id, changed.revision - 1)) }
            if (SmartScanPolicy.ocrActive(old))
                runCatching { app.workManagerOrNull()?.cancelUniqueWork(ocrWorkName(old.id, old.revision, old.ocrToken)) }
        }
    }
    suspend fun retry(id: Uuid) {
        val old = find(id) ?: return
        if (receipt(old) == null) return
        var changed: SmartScanJob? = null
        store.edit { prefs ->
            val list = decode(prefs[key])
            if (list.count(SmartScanPolicy::localWorkActive) >= SmartScanPolicy.MAX_ACTIVE) return@edit
            val current = list.singleOrNull { it.id == old.id && it.revision == old.revision } ?: return@edit
            val next = SmartScanPolicy.retry(current) ?: return@edit
            prefs[key] = json.encodeToString(list.map { if (it.id == old.id) next else it }); changed = next
        }
        changed?.let { enqueue(it) }
    }
    /** Delete cache does not remove the local-only marker; remove only after confirmed chat deletion. */
    suspend fun forgetDeletedConversation(id: Uuid) {
        if (conversations.getConversationById(id) != null) return
        stop(id, true)
        store.edit { prefs -> prefs[key] = json.encodeToString(decode(prefs[key]).filterNot { it.id == id.toString() }) }
    }
    /** Explicit per-photo review only. Never infer it from a settings toggle or reconnect. */
    suspend fun authorizeOnline(id: Uuid): Boolean {
        val old = find(id) ?: return false
        if (old.phase in setOf(SmartScanPhase.WAITING_RECEIPT, SmartScanPhase.DELETED) || old.attachmentDigest.isBlank() || receipt(old) == null) return false
        return change(old.id) { it.takeIf { row -> row.revision == old.revision && row.attachmentDigest == old.attachmentDigest && row.phase != SmartScanPhase.DELETED }
            ?.copy(onlineAuthorized = true) } != null
    }
    suspend fun revokeOnline(id: Uuid) { change(id.toString()) { it.copy(onlineAuthorized = false) } }
    /** Existing legacy reviewed turns remain unchanged; corrupt store and mismatched receipt fail closed. */
    suspend fun maySendReviewedPhoto(id: Uuid, requireLocal: Boolean = false): Boolean = try {
        val old = find(id)
        (old == null && !requireLocal) || (old != null && old.onlineAuthorized && old.phase != SmartScanPhase.DELETED && old.attachmentDigest.isNotBlank() && receipt(old) != null)
    } catch (c: CancellationException) { throw c } catch (_: Exception) { false }

    /** User-visible text-only review is bound to the exact current completed receipt and revision. */
    suspend fun checkedLocalResult(id: Uuid, revision: Long): SmartScanJob? = try {
        val row = find(id)?.takeIf { it.phase == SmartScanPhase.COMPLETED && it.revision == revision }
        if (row != null && receipt(row) != null && find(id) == row) row else null
    } catch (c: CancellationException) { throw c } catch (_: Exception) { null }

    /** Claim only after actual visible review. The caller operates one isolated text-only
     * temporary generation and mirrors its result into this original scan, never into another. */
    suspend fun beginTextOverview(id: Uuid, revision: Long, replaceCompleted: Boolean = false): String? {
        val checked = checkedLocalResult(id, revision) ?: return null
        val token = UUID.randomUUID().toString()
        val claimed = change(checked.id) { current -> current.takeIf { it == checked }
            ?.let { SmartScanPolicy.beginOverview(it, revision, token, overviewSession, replaceCompleted) } }
        return claimed?.overviewToken
    }

    /** Failed/no result means a visible retry choice, not an automatic replay. */
    suspend fun completeTextOverview(id: Uuid, revision: Long, token: String, text: String?): Boolean {
        val current = find(id)?.takeIf { it.phase == SmartScanPhase.COMPLETED && it.revision == revision &&
            it.overviewToken == token && it.overviewSession == overviewSession } ?: return false
        val ownsReceipt = receipt(current) != null
        // OCR and text explanation may update independent fields on this same receipt.
        // The overview token/session is still verified by finishOverview; the other local field
        // updates cannot divert a response or cause the validated answer to be discarded.
        val finished = change(current.id) { row -> row.takeIf { it.attachmentDigest == current.attachmentDigest }
            ?.let { SmartScanPolicy.finishOverview(it, revision, token, overviewSession, text.takeIf { ownsReceipt }) } }
        return ownsReceipt && finished != null && finished.overviewPhase == SmartScanOverviewPhase.COMPLETED
    }

    /** Invalidate this exact claim even if its receipt was removed. Late provider work cannot be stored. */
    suspend fun cancelTextOverview(id: Uuid, revision: Long, token: String) {
        change(id.toString()) { SmartScanPolicy.finishOverview(it, revision, token, overviewSession, null) }
    }

    /** Explicit OCR action from the existing completed scan. Never creates another row or turns
     * generic visual recognition into a text-recognition task without the farmer tapping OCR. */
    suspend fun requestOcr(id: Uuid, revision: Long): Boolean {
        val checked = checkedLocalResult(id, revision) ?: return false
        val token = UUID.randomUUID().toString()
        var queued: SmartScanJob? = null
        store.edit { prefs ->
            val list = decode(prefs[key])
            if (list.count(SmartScanPolicy::localWorkActive) >= SmartScanPolicy.MAX_ACTIVE) return@edit
            val current = list.singleOrNull { it == checked } ?: return@edit
            val next = SmartScanPolicy.requestOcr(current, revision, token) ?: return@edit
            prefs[key] = json.encodeToString(list.map { if (it.id == next.id) next else it })
            queued = next
        }
        val next = queued ?: return false
        enqueueOcr(next)
        return true
    }

    private suspend fun enqueueOcr(job: SmartScanJob) {
        if (!SmartScanPolicy.ocrActive(job) || job.ocrStatus != "Queued") return
        try {
            val manager = app.workManagerOrNull() ?: error("Local OCR scheduler unavailable")
            val work = OneTimeWorkRequestBuilder<SmartScanWorker>()
                .setInputData(workDataOf("id" to job.id, "revision" to job.revision, "ocr_token" to job.ocrToken)).build()
            manager.enqueueUniqueWork(ocrWorkName(job.id, job.revision, job.ocrToken), ExistingWorkPolicy.KEEP, work).await()
        } catch (c: CancellationException) { throw c }
        catch (_: Exception) { failOcr(job) }
    }

    suspend fun cancelOcr(id: Uuid, revision: Long, token: String) {
        val stopped = change(id.toString()) { SmartScanPolicy.stopOcr(it, revision, token, false) }
        if (stopped != null) runCatching { app.workManagerOrNull()?.cancelUniqueWork(ocrWorkName(id.toString(), revision, token)) }
    }

    internal suspend fun claimOcr(id: String, revision: Long, token: String): SmartScanJob? =
        change(id) { SmartScanPolicy.claimOcr(it, revision, token) }

    internal suspend fun finishOcr(job: SmartScanJob, text: String, status: String): Boolean {
        if (receipt(job) == null) { failOcr(job); return false }
        return change(job.id) { row -> row.takeIf { it.attachmentDigest == job.attachmentDigest }
            ?.let { SmartScanPolicy.finishOcr(it, job.revision, job.ocrToken, text, status) } } != null
    }

    internal suspend fun failOcr(job: SmartScanJob) {
        change(job.id) { SmartScanPolicy.stopOcr(it, job.revision, job.ocrToken, true) }
    }

    internal suspend fun busyOcr(job: SmartScanJob) {
        change(job.id) { row -> row.takeIf { SmartScanPolicy.ocrActive(it) && it.ocrToken == job.ocrToken &&
            it.revision == job.revision && it.ocrStatus == "Running" }?.copy(ocrStatus = "Queued") }
    }

    /** Local report review may obtain only the current owned image and completed scan revision.
     * This is a local URI, not permission to upload it. */
    suspend fun checkedReportPhoto(id: Uuid, revision: Long): String? = try {
        val row = checkedLocalResult(id, revision)
        if (row == null) null else receipt(row)?.uri?.takeIf { find(id) == row }
    } catch (c: CancellationException) { throw c } catch (_: Exception) { null }

    /** A fork must not turn a reviewed local-only image into an unguarded copied URI. */
    suspend fun hasLocalScan(id: Uuid): Boolean = try { find(id) != null }
        catch (c: CancellationException) { throw c } catch (_: Exception) { true }

    /** In addition to the conversation gate, reject a reused original attachment in another conversation. */
    suspend fun maySendPhotoAttachment(part: UIMessagePart.Image, conversationId: Uuid?): Boolean = try {
        val list = rows.first()
        val id = part.chatAttachmentId()
        val matching = id?.let { attachmentId -> list.filter { it.attachmentDigest.isNotBlank() && it.attachmentDigest == SmartScanPolicy.digest(attachmentId) } }.orEmpty()
        if (matching.isEmpty()) true
        else conversationId != null && matching.any { it.id == conversationId.toString() } && maySendReviewedPhoto(conversationId, requireLocal = true)
    } catch (c: CancellationException) { throw c } catch (_: Exception) { false }

    internal suspend fun busy(job: SmartScanJob) {
        change(job.id) { it.takeIf { row -> row.revision == job.revision && row.phase == SmartScanPhase.RUNNING }
            ?.copy(phase = SmartScanPhase.QUEUED, error = "") }
    }

    internal fun acquire(id: String): Boolean = synchronized(running) { running.add(id) }
    internal fun release(id: String) { synchronized(running) { running.remove(id) } }
    internal suspend fun claim(id: String, revision: Long): SmartScanJob? = change(id) { SmartScanPolicy.claim(it, revision) }
    /** Initial mode is derived from the exact original reviewed message, including old queued scans. */
    internal suspend fun primaryInput(job: SmartScanJob): Pair<String, Boolean>? = receipt(job)?.let { it.uri to it.ocrOnly }
    /** Revalidate the exact running OCR claim before supplying any pixels to the local recognizer.
     * The worker checks again after decoding/analysis before committing text. */
    internal suspend fun ocrInput(job: SmartScanJob): String? {
        val id = Uuid.parse(job.id)
        val current = find(id)?.takeIf {
            SmartScanPolicy.currentOcrClaim(it, job.revision, job.ocrToken, job.attachmentDigest)
        } ?: return null
        val image = receipt(current)?.uri ?: return null
        return image.takeIf { find(id)?.let { row ->
            SmartScanPolicy.currentOcrClaim(row, job.revision, job.ocrToken, job.attachmentDigest)
        } == true }
    }
    internal suspend fun finish(job: SmartScanJob, summary: String, text: String, labels: List<SmartScanLabel>, ocrStatus: String, labelsStatus: String): Boolean {
        if (receipt(job) == null) { failure(job, "photo_unavailable"); return false }
        return change(job.id) { SmartScanPolicy.complete(it, job.revision, summary, text, labels, ocrStatus, labelsStatus) } != null
    }
    internal suspend fun failure(job: SmartScanJob, error: String) {
        change(job.id) { it.takeIf { row -> row.revision == job.revision && row.phase == SmartScanPhase.RUNNING }
            ?.copy(phase = SmartScanPhase.FAILED, error = error) }
    }
}
