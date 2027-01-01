package com.ramagro.ai

import android.content.Context
import com.ramagro.ai.data.seed.AgriData
import java.io.File

/** Only explicit scanner selections; never infer the default crop/part for a photo. */
data class FarmVisionSelection(val crop: String? = null, val part: String? = null, val mode: String? = null) {
    fun validated() = FarmVisionSelection(
        crop?.takeIf { it in AgriData.SCAN_CROPS },
        part?.takeIf { it in setOf("leaf", "stem", "fruit", "root") },
        mode?.takeIf { it in setOf("disease", "pest", "nutrient", "weed", "plant") },
    )
}

data class FarmPendingVisionDraft(val file: File, val request: String, val selection: FarmVisionSelection, val createdAt: Long)

/** A single private, bounded, sanitized JPEG draft. Restoring it never authorizes any upload. */
class FarmPendingVisionStore(context: Context, private val clock: () -> Long = System::currentTimeMillis) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("farm_pending_vision_v1", Context.MODE_PRIVATE)
    private val dir get() = File(app.cacheDir, FarmVisionContract.STAGING_DIR).canonicalFile

    companion object {
        private val lock = Any()
        const val MAX_AGE_MS = 24L * 60 * 60 * 1000
    }

    private fun stagedPath(name: String?): File? = runCatching {
        require(name != null && name.matches(Regex("review-[A-Za-z0-9_-]+\\.jpg")))
        File(dir, name).canonicalFile.takeIf { it.parentFile == dir && it.isFile }
    }.getOrNull()

    private fun staged(name: String?): File? =
        stagedPath(name)?.takeIf { it.length() in 1..FarmVisionContract.MAX_PHOTO_BYTES }

    fun load(): FarmPendingVisionDraft? = synchronized(lock) {
        val file = staged(prefs.getString("file", null))
        val request = prefs.getString("request", null)
        val created = prefs.getLong("created", -1)
        val now = clock()
        if (file == null || request == null || !FarmVisionContract.isShortRequest(request) ||
            created < 0 || created > now || now - created >= MAX_AGE_MS) {
            val stale = stagedPath(prefs.getString("file", null))
            if (prefs.contains("file") && prefs.edit().clear().commit()) stale?.delete()
            return@synchronized null
        }
        FarmPendingVisionDraft(file, request, FarmVisionSelection(
            prefs.getString("crop", null), prefs.getString("part", null), prefs.getString("mode", null)
        ).validated(), created)
    }

    /** Reject a second pending image instead of silently deleting the earlier draft. */
    fun save(file: File, request: String, selection: FarmVisionSelection): FarmPendingVisionDraft? = synchronized(lock) {
        val verified = staged(file.name)?.takeIf { it == file.canonicalFile } ?: return@synchronized null
        if (!FarmVisionContract.isShortRequest(request)) return@synchronized null
        load()?.let { return@synchronized it.takeIf { d -> d.file == verified && d.request == request } }
        val fields = selection.validated()
        val now = clock()
        if (now < 0 || !prefs.edit().putString("file", verified.name).putString("request", request)
                .putString("crop", fields.crop).putString("part", fields.part).putString("mode", fields.mode)
                .putLong("created", now).commit()) return@synchronized null
        FarmPendingVisionDraft(verified, request, fields, now)
    }

    /** Atomically consume the review before the explicitly requested send. No automatic replay. */
    fun claim(expected: FarmPendingVisionDraft): FarmPendingVisionDraft? = synchronized(lock) {
        val current = load()?.takeIf { it == expected } ?: return@synchronized null
        current.takeIf { prefs.edit().clear().commit() }
    }

    /** Restore only a synchronous pre-dispatch failure, never extend the original expiry. */
    fun restoreUnsent(draft: FarmPendingVisionDraft): Boolean = synchronized(lock) {
        if (load() != null || staged(draft.file.name) != draft.file ||
            !FarmVisionContract.isShortRequest(draft.request) ||
            clock() - draft.createdAt !in 0L until MAX_AGE_MS) return@synchronized false
        val selection = draft.selection.validated()
        prefs.edit().putString("file", draft.file.name).putString("request", draft.request)
            .putString("crop", selection.crop).putString("part", selection.part)
            .putString("mode", selection.mode).putLong("created", draft.createdAt).commit()
    }

    fun discard(expected: FarmPendingVisionDraft): Boolean = synchronized(lock) {
        val current = claim(expected) ?: return@synchronized false
        current.file.delete()
        true
    }
}
