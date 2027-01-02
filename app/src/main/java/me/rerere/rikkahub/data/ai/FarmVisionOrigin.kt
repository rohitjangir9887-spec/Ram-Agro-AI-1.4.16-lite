package me.rerere.rikkahub.data.ai

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * Record the sanitized crop-photo's owned file identity before opening the draft.
 * The user's editable prompt is not the security boundary. Only a path hash is
 * persisted in private preferences; neither photo contents nor paths are exported.
 */
internal object FarmVisionOrigin {
    private const val PREFS = "farm_vision_origin_v1"
    private val farmFilename = Regex("""crop-photo-[0-9a-fA-F-]{36}\.[A-Za-z0-9]+""")

    private fun ownedFile(context: Context, rawUri: String): File? = runCatching {
        val uri = Uri.parse(rawUri)
        require(uri.scheme == "file" && uri.authority.isNullOrEmpty())
        val file = File(requireNotNull(uri.path)).canonicalFile
        require(file.parentFile == File(context.filesDir, "upload").canonicalFile)
        file
    }.getOrNull()

    private fun marker(file: File): String = MessageDigest.getInstance("SHA-256")
        .digest(file.path.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    suspend fun remember(context: Context, uri: Uri) = withContext(Dispatchers.IO) {
        val file = ownedFile(context, uri.toString()) ?: error("Reviewed photo is not an owned attachment")
        check(file.isFile) { "Reviewed photo is unavailable" }
        check(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(marker(file), true).commit()) { "Could not protect reviewed photo context" }
    }

    private val localScanLock = Any()

    /** Dedup can reuse identical bytes; consent is still independent for every receipt. */
    suspend fun rememberLocalScan(context: Context, uri: Uri, scanId: String) = withContext(Dispatchers.IO) {
        val file = ownedFile(context, uri.toString()) ?: error("Not an owned photo")
        check(file.isFile && java.util.UUID.fromString(scanId).toString() == scanId)
        synchronized(localScanLock) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val prior = localScanOwnersLocked(prefs, file)
            check(prefs.edit().putStringSet("local_scan_owners_" + marker(file), prior + scanId).commit())
        }
    }

    private fun localScanOwnersLocked(prefs: android.content.SharedPreferences, file: File): Set<String> =
        prefs.getStringSet("local_scan_owners_" + marker(file), emptySet()).orEmpty().toSet() +
            listOfNotNull(prefs.getString("local_scan_" + marker(file), null))

    fun localScanOwners(context: Context, rawUri: String): Set<String> {
        val file = ownedFile(context, rawUri) ?: return emptySet()
        return synchronized(localScanLock) {
            // A corrupt or unreadable marker is never interpreted as unrestricted.
            runCatching { localScanOwnersLocked(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE), file) }
                .getOrElse { setOf("blocked-invalid-local-scan-owner") }
        }
    }

    fun localScanOwner(context: Context, rawUri: String): String? =
        localScanOwners(context, rawUri).let { owners ->
            owners.singleOrNull() ?: "blocked-multiple-local-scan-owners".takeIf { owners.isNotEmpty() }
        }

    // A separate marker is issued only by the new disclosed direct-scan action, not an old prompt.
    suspend fun rememberPublicReference(context: Context, uri: Uri) = withContext(Dispatchers.IO) {
        val file = ownedFile(context, uri.toString()) ?: error("Not an owned photo")
        check(file.isFile)
        check(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("public_ref_v2_" + marker(file), true).commit())
    }

    fun allowsPublicReference(context: Context, rawUri: String): Boolean {
        val file = ownedFile(context, rawUri) ?: return false
        return file.isFile && context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean("public_ref_v2_" + marker(file), false)
    }

    fun isReviewed(context: Context, rawUri: String): Boolean {
        val file = ownedFile(context, rawUri) ?: return false
        // Older imports already use this generated filename. Treat a collision
        // conservatively as reviewed: this limits context, never grants access.
        if (farmFilename.matches(file.name)) return true
        return runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(marker(file), false)
        }.getOrDefault(false)
    }
}
