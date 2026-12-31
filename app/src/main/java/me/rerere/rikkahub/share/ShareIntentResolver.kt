package me.rerere.rikkahub.share

import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import me.rerere.common.text.unescapeHtml
import me.rerere.rikkahub.data.repository.ChatAttachmentManager
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.rikkahub.utils.getFileMimeType
import me.rerere.rikkahub.utils.getFileNameFromUri

private const val TAG = "ShareIntentResolver"
internal const val EXTRA_RESOLVED_SHARE_PAYLOAD = "me.rerere.rikkahub.extra.RESOLVED_SHARE_PAYLOAD"

@Serializable
internal data class ShareAttachment(
    val uri: String,
    val fileName: String,
    val mimeType: String? = null,
)

@Serializable
internal data class ResolvedSharePayload(
    val text: String = "",
    val mimeType: String? = null,
    val attachments: List<ShareAttachment> = emptyList(),
    val requiresFarmVision: Boolean = false,
    /** Set only by the internal reviewed farm text handoff. Generic shares keep the chooser. */
    val reviewedFarmTextDraft: Boolean = false,
) {
    fun canOpenReviewedFarmTextDirectly(): Boolean =
        reviewedFarmTextDraft && !requiresFarmVision && attachments.isEmpty() &&
            mimeType == "text/plain" && com.ramagro.ai.FarmAskDraftContract.validDraft(text)


    fun hasContent(): Boolean {
        return text.isNotBlank() || attachments.isNotEmpty()
    }

    fun attachmentUris(): List<String> {
        return attachments.map { it.uri }
    }
}

internal data class RawSharePayload(
    val text: String = "",
    val subject: String? = null,
    val mimeType: String? = null,
    val streamUris: List<String> = emptyList(),
) {
    fun hasContent(): Boolean {
        return text.isNotBlank() || !subject.isNullOrBlank() || streamUris.isNotEmpty()
    }
}

internal fun buildRawSharePayload(
    text: String?,
    subject: String?,
    mimeType: String?,
    streamUris: List<String>,
): RawSharePayload {
    return RawSharePayload(
        text = text.orEmpty(),
        subject = subject?.takeIf { it.isNotBlank() },
        mimeType = mimeType?.takeIf { it.isNotBlank() },
        streamUris = streamUris
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
    )
}

internal fun buildResolvedShareText(text: String, subject: String?): String {
    return text.ifBlank { subject.orEmpty() }
}

internal fun combineSharedStreamUris(
    singleStreamUri: String?,
    multipleStreamUris: List<String>,
    clipDataUris: List<String>,
): List<String> {
    return buildList {
        singleStreamUri?.takeIf { it.isNotBlank() }?.let(::add)
        addAll(multipleStreamUris.filter { it.isNotBlank() })
        addAll(clipDataUris.filter { it.isNotBlank() })
    }.distinct()
}

internal fun Intent?.toRawSharePayload(): RawSharePayload {
    if (this == null) {
        return RawSharePayload()
    }

    val sharedText = runCatching {
        getStringExtra(Intent.EXTRA_TEXT)
            ?: getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            ?: getStringExtra(Intent.EXTRA_HTML_TEXT)
            ?: ""
    }.getOrElse {
        android.util.Log.w(TAG, "Failed to parse shared text extra", it)
        ""
    }
    val sharedSubject = runCatching {
        getStringExtra(Intent.EXTRA_SUBJECT)?.takeIf { it.isNotBlank() }
    }.getOrElse {
        android.util.Log.w(TAG, "Failed to parse shared subject extra", it)
        null
    }
    val streamUris = runCatching {
        val clipDataUris = buildList {
            clipData?.let { clip ->
                for (index in 0 until clip.itemCount) {
                    clip.getItemAt(index).uri?.toString()?.let(::add)
                }
            }
        }
        combineSharedStreamUris(
            singleStreamUri = runCatching {
                @Suppress("DEPRECATION")
                getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.toString()
                    ?: getStringExtra(Intent.EXTRA_STREAM)
            }.getOrNull(),
            multipleStreamUris = runCatching {
                @Suppress("DEPRECATION")
                getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                    ?.map(Uri::toString)
                    .orEmpty()
            }.getOrDefault(emptyList()),
            clipDataUris = clipDataUris
        )
    }.getOrElse {
        android.util.Log.w(TAG, "Failed to parse shared stream extras", it)
        emptyList()
    }

    return buildRawSharePayload(
        text = sharedText,
        subject = sharedSubject,
        mimeType = type,
        streamUris = streamUris
    )
}

/** External shares produce editable local drafts. No URL is fetched or sent to a search provider. */
internal suspend fun resolveSharePayload(
    context: android.content.Context,
    rawSharePayload: RawSharePayload,
): ResolvedSharePayload = withContext(Dispatchers.IO) {
    val copiedAttachments = rawSharePayload.streamUris.take(20).mapNotNull { rawUri ->
        try { context.copyShareAttachment(rawUri, rawSharePayload.mimeType) }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { null }
    }
    localShareDraft(rawSharePayload, copiedAttachments)
}

internal fun localShareDraft(raw: RawSharePayload, attachments: List<ShareAttachment>): ResolvedSharePayload =
    ResolvedSharePayload(text = buildResolvedShareText(raw.text, raw.subject),
        mimeType = raw.mimeType, attachments = attachments)

/** Only a granted external content URI may be imported at an exported entry point.
 * Reject raw file paths and our own authority (the app must not be a confused deputy).
 */
internal fun isExternalShareAuthority(scheme: String?, authority: String?, packageName: String): Boolean =
    scheme == "content" && !authority.isNullOrBlank() && '@' !in authority &&
        authority != packageName && !authority.startsWith("$packageName.")

internal fun Intent.putResolvedSharePayload(payload: ResolvedSharePayload) {
    putExtra(EXTRA_RESOLVED_SHARE_PAYLOAD, JsonInstant.encodeToString(payload))
}

internal fun Intent.readResolvedSharePayload(): ResolvedSharePayload? {
    val rawPayload = getStringExtra(EXTRA_RESOLVED_SHARE_PAYLOAD) ?: return null
    return runCatching {
        JsonInstant.decodeFromString<ResolvedSharePayload>(rawPayload)
    }.getOrElse {
        android.util.Log.w(TAG, "Invalid internal share payload")
        null
    }
}

private suspend fun android.content.Context.copyShareAttachment(
    rawUri: String,
    fallbackMimeType: String?,
): ShareAttachment? {
    val sourceUri = rawUri.toUri()
    if (!isExternalShareAuthority(sourceUri.scheme, sourceUri.authority, packageName)) return null
    if (checkUriPermission(sourceUri, android.os.Process.myPid(), android.os.Process.myUid(),
            Intent.FLAG_GRANT_READ_URI_PERMISSION) != android.content.pm.PackageManager.PERMISSION_GRANTED) return null
    val copiedUri = ChatAttachmentManager.importChatFile(
        uri = sourceUri,
        fileNameHint = getFileNameFromUri(sourceUri),
        mimeHint = getFileMimeType(sourceUri) ?: fallbackMimeType,
    )?.uri ?: return null
    return ShareAttachment(
        uri = copiedUri.toString(),
        fileName = getFileNameFromUri(sourceUri) ?: "file",
        mimeType = getFileMimeType(sourceUri) ?: fallbackMimeType
    )
}

internal fun extractHtmlTitle(html: String): String? {
    return Regex("""(?is)<title[^>]*>(.*?)</title>""")
        .find(html)
        ?.groupValues
        ?.getOrNull(1)
        ?.cleanHtmlText()
        ?.takeIf { it.isNotBlank() }
}

internal fun extractHtmlMetaContent(html: String, keys: Set<String>): String? {
    val metaTagRegex = Regex("""(?is)<meta\b[^>]*>""")
    return metaTagRegex.findAll(html)
        .map { it.value }
        .firstNotNullOfOrNull { tag ->
            val name = tag.htmlAttribute("name")
                ?: tag.htmlAttribute("property")
                ?: return@firstNotNullOfOrNull null
            if (name.lowercase() !in keys) return@firstNotNullOfOrNull null
            tag.htmlAttribute("content")
                ?.cleanHtmlText()
                ?.takeIf { it.isNotBlank() }
        }
}

internal fun extractReadableHtmlText(html: String): String {
    val body = Regex("""(?is)<body\b[^>]*>(.*?)</body>""")
        .find(html)
        ?.groupValues
        ?.getOrNull(1)
        ?: html
    return body
        .replace(Regex("""(?is)<(script|style|noscript|svg)\b.*?</\1>"""), " ")
        .replace(Regex("""(?is)</?(h[1-6]|p|li|pre|blockquote|br|div|section|article|main)\b[^>]*>"""), "\n")
        .replace(Regex("""(?is)<[^>]+>"""), " ")
        .cleanHtmlText()
        .lineSequence()
        .map(String::trim)
        .filter(String::isNotBlank)
        .joinToString("\n\n")
}

private fun String.htmlAttribute(name: String): String? {
    val quoted = Regex("""(?is)\b${Regex.escape(name)}\s*=\s*(['"])(.*?)\1""")
        .find(this)
        ?.groupValues
        ?.getOrNull(2)
    if (quoted != null) return quoted

    return Regex("""(?is)\b${Regex.escape(name)}\s*=\s*([^\s>]+)""")
        .find(this)
        ?.groupValues
        ?.getOrNull(1)
}

private fun String.cleanHtmlText(): String {
    return unescapeHtml()
        .replace('\u00A0', ' ')
        .replace(Regex("""[ \t\x0B\f\r]+"""), " ")
        .trim()
}
