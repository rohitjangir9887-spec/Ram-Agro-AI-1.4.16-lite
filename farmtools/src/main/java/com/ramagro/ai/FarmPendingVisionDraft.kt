package com.ramagro.ai

import android.content.Context
import com.ramagro.ai.data.seed.AgriData
import java.io.File
import java.util.UUID

/** Only explicit scanner selections; never infer the default crop/part for a photo. */
data class FarmVisionSelection(val crop: String? = null, val part: String? = null, val mode: String? = null) {
    fun validated() = FarmVisionSelection(
        crop?.takeIf { it in AgriData.SCAN_CROPS },
        part?.takeIf { it in setOf("leaf", "stem", "fruit", "root") },
        mode?.takeIf { it in setOf("disease", "pest", "nutrient", "weed", "plant") },
    )
}

data class FarmPendingVisionDraft(
    val file: File,
    val request: String,
    val selection: FarmVisionSelection,
    val createdAt: Long,
    val requestId: String,
)

/** Process-local exclusion; the draft and request ID stay durable until a verified local receipt. */
class FarmPendingVisionReservation internal constructor(val draft: FarmPendingVisionDraft)

/** A single private, bounded, sanitized JPEG draft. Restoring it never authorizes any upload. */
class FarmPendingVisionStore(context: Context, private val clock: () -> Long = System::currentTimeMillis) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("farm_pending_vision_v1", Context.MODE_PRIVATE)
    private val dir get() = File(app.cacheDir, FarmVisionContract.STAGING_DIR).canonicalFile

    companion object {
        private val lock = Any()
        private val reservations = mutableMapOf<String, FarmPendingVisionReservation>()
        const val MAX_AGE_MS = 24L * 60 * 60 * 1000
    }

    private fun string(key: String): String? = try {
        prefs.getString(key, null)
    } catch (_: ClassCastException) { null }

    private fun createdAt(): Long = try {
        prefs.getLong("created", -1)
    } catch (_: ClassCastException) { -1L }

    private fun stagedPath(name: String?): File? = runCatching {
        require(name != null && name.matches(Regex("review-[A-Za-z0-9_-]+\\.jpg")))
        File(dir, name).canonicalFile.takeIf { it.parentFile == dir && it.isFile }
    }.getOrNull()

    private fun staged(name: String?): File? =
        stagedPath(name)?.takeIf { it.length() in 1..FarmVisionContract.MAX_PHOTO_BYTES }

    private fun validRequestId(value: String?): String? = runCatching {
        requireNotNull(value).takeIf { UUID.fromString(it).toString() == it }
    }.getOrNull()

    fun load(): FarmPendingVisionDraft? = synchronized(lock) {
        val name = string("file")
        val file = staged(name)
        val request = string("request")
        val created = createdAt()
        val now = clock()
        val rawId = string("request_id")
        if (file == null || request == null || !FarmVisionContract.isShortRequest(request) ||
            created < 0 || created > now || now - created >= MAX_AGE_MS) {
            // An in-process import must not lose its source while validating the receipt.
            if ((rawId == null || rawId !in reservations) && prefs.contains("file") && prefs.edit().clear().commit()) {
                stagedPath(name)?.delete()
            }
            return@synchronized null
        }
        // Old installations had no request ID. Persist one before exposing the review;
        // a process recreation cannot invent a second conversation for the same photo.
        val requestId = validRequestId(rawId) ?: run {
            // Malformed existing IDs may have already been accepted. Do not invent a replacement.
            if (prefs.contains("request_id")) return@synchronized null
            val generated = UUID.randomUUID().toString()
            if (!prefs.edit().putString("request_id", generated).commit()) return@synchronized null
            generated
        }
        FarmPendingVisionDraft(file, request, FarmVisionSelection(
            string("crop"), string("part"), string("mode")
        ).validated(), created, requestId)
    }

    /** Reject a second pending image instead of silently deleting the earlier draft. */
    fun save(file: File, request: String, selection: FarmVisionSelection): FarmPendingVisionDraft? = synchronized(lock) {
        val verified = staged(file.name)?.takeIf { it == file.canonicalFile } ?: return@synchronized null
        if (!FarmVisionContract.isShortRequest(request)) return@synchronized null
        load()?.let { return@synchronized it.takeIf { d -> d.file == verified && d.request == request } }
        // A live reservation, including one crossing its expiry, owns this single slot.
        // A failed preference write is also not permission to replace the existing image.
        if (reservations.isNotEmpty() || prefs.contains("file")) return@synchronized null
        val fields = selection.validated()
        val now = clock()
        val requestId = UUID.randomUUID().toString()
        if (now < 0 || !prefs.edit().putString("file", verified.name).putString("request", request)
                .putString("crop", fields.crop).putString("part", fields.part).putString("mode", fields.mode)
                .putLong("created", now).putString("request_id", requestId).commit()) return@synchronized null
        FarmPendingVisionDraft(verified, request, fields, now, requestId)
    }

    /** Reserve without consuming. Cancellation or a process death leaves the draft recoverable. */
    fun reserve(expected: FarmPendingVisionDraft): FarmPendingVisionReservation? = synchronized(lock) {
        val current = load()?.takeIf { it == expected } ?: return@synchronized null
        if (current.requestId in reservations) return@synchronized null
        FarmPendingVisionReservation(current).also { reservations[current.requestId] = it }
    }

    /** Called only after a persisted conversation/attachment receipt was verified by the host. */
    fun commitAccepted(reservation: FarmPendingVisionReservation): Boolean = synchronized(lock) {
        val draft = reservation.draft
        if (reservations[draft.requestId] !== reservation || string("request_id") != draft.requestId ||
            string("file") != draft.file.name || string("request") != draft.request ||
            createdAt() != draft.createdAt) return@synchronized false
        if (!prefs.edit().clear().commit()) return@synchronized false
        draft.file.delete()
        true
    }

    /** Never clear the persistent draft during release, even after a cancelled import. */
    fun release(reservation: FarmPendingVisionReservation) = synchronized(lock) {
        val id = reservation.draft.requestId
        if (reservations[id] === reservation) reservations.remove(id)
        Unit
    }

    fun discard(expected: FarmPendingVisionDraft): Boolean = synchronized(lock) {
        val current = load()?.takeIf { it == expected } ?: return@synchronized false
        if (current.requestId in reservations || !prefs.edit().clear().commit()) return@synchronized false
        current.file.delete()
        true
    }
}
