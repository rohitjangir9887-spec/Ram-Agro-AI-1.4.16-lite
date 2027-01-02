package com.ramagro.ai.ui.screens

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.core.content.FileProvider
import com.ramagro.ai.prepareFarmVisionPhoto
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Android Sharesheet only. Lens availability depends on installed apps; no endpoint or returned result. */
@Composable
internal fun ScannerImageShareAction(
    photo: String,
    availablePhoto: Boolean,
    en: Boolean,
    onShowToast: (String) -> Unit,
) {
    if (!availablePhoto || photo.isBlank()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember(photo) { mutableStateOf(false) }
    fun t(hi: String, english: String) = if (en) english else hi
    Column {
        Text(t("Google Lens उपलब्ध हो तो Android शेयर मेनू में चुनें। चुना ऐप फ़ोटो ऑनलाइन भेज सकता है। यहाँ परिणाम स्वतः नहीं आएँगे। Lens न दिखे तो Google या Photos ऐप खोलकर फ़ोटो चुनें。",
            "Choose Google Lens in Android sharing if available. The chosen app may upload the image. Results will not return here. If Lens is absent, open Google or Photos and select a photo."),
            style = MaterialTheme.typography.bodySmall)
        TextButton(enabled = !busy, modifier = Modifier.testTag("scanner_external_image_share"),
            onClick = {
                busy = true
                val reviewed = photo
                scope.launch {
                    var pending: File? = null
                    try {
                        val copy = withContext(Dispatchers.IO) {
                            val folder = File(context.cacheDir, "farm-image-share").apply { mkdirs() }.canonicalFile
                            val now = System.currentTimeMillis()
                            folder.listFiles()?.filter {
                                it.isFile && it.name.startsWith("review-") && now - it.lastModified() > 86_400_000L
                            }?.forEach { it.delete() }
                            val prepared = prepareFarmVisionPhoto(context, reviewed)
                            pending = prepared
                            val target = File(folder, prepared.name)
                            check(!target.exists() && prepared.renameTo(target))
                            pending = target
                            target
                        }
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.farmimageshare", copy)
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "image/jpeg"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            clipData = ClipData.newRawUri("Photo", uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(send, t("फ़ोटो शेयर करें", "Share photo")))
                        // Keep the unique cache copy available to the recipient's temporary URI grant.
                        pending = null
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        onShowToast(t("फ़ोटो शेयर नहीं हुई। Google या Photos में फ़ोटो चुनें।",
                            "Could not share the photo. Select it in Google or Photos instead."))
                    } finally {
                        pending?.delete()
                        busy = false
                    }
                }
            }) { Text(t("Google Lens (उपलब्ध हो तो) / शेयर करें", "Google Lens (if available) / share image")) }
    }
}
