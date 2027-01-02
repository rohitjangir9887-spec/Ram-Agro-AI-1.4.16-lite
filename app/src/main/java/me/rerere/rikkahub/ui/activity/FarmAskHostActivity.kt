package me.rerere.rikkahub.ui.activity

import kotlinx.coroutines.ensureActive
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.PasswordVisualTransformation
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.ramagro.ai.FarmPendingVisionDraft
import com.ramagro.ai.FarmPendingVisionStore
import com.ramagro.ai.FarmVisionSelection
import com.ramagro.ai.FarmEntry
import com.ramagro.ai.FarmHostSetup
import com.ramagro.ai.FarmToolsActivity
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.isNvidiaNim
import me.rerere.rikkahub.ui.pages.onboarding.withOnboardingNvidiaKey
import me.rerere.rikkahub.ui.pages.setting.activateNvidiaAuto
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.ramagro.ai.FarmAskDraftContract
import com.ramagro.ai.FarmVisionContract
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import me.rerere.ai.provider.isNvidiaAuto
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.datastore.liteAutomaticProvider
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.service.ChatPersistenceMode
import me.rerere.rikkahub.ui.pages.setting.hasSetupKey
import org.koin.android.ext.android.inject
import kotlin.uuid.Uuid
import me.rerere.rikkahub.RouteActivity
import me.rerere.rikkahub.data.repository.ChatAttachmentManager
import me.rerere.rikkahub.share.ResolvedSharePayload
import me.rerere.rikkahub.share.ShareAttachment
import me.rerere.rikkahub.share.putResolvedSharePayload
import java.io.File

/** Pure dispatch gate used by the non-exported host before importing or sending a confirmed photo. */
internal fun resolveConfirmedFarmPhotoAssistant(settings: Settings): Assistant? {
    val owner = settings.liteAutomaticProvider() ?: return null
    val auto = owner.models.firstOrNull { it.isNvidiaAuto() } ?: return null
    if (!owner.hasSetupKey()) return null
    val current = settings.getCurrentAssistant()
    return current.takeIf { (it.chatModelId ?: settings.chatModelId) == auto.id }
        ?: settings.assistants.firstOrNull { (it.chatModelId ?: settings.chatModelId) == auto.id }
}

/** Non-exported handoff. Text-only requests stay editable; a confirmed photo may send once directly. */
class FarmAskHostActivity : ComponentActivity() {
    private val settingsStore: SettingsStore by inject()
    private val chatService: ChatService by inject()
    private val appScope: me.rerere.rikkahub.AppScope by inject()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent.getStringExtra(FarmAskDraftContract.EXTRA_TEXT)
        // Legacy inline intents (from an older build) use the ordinary protected
        // full-chat handoff. A restored Activity never resubmits a previous question.
        if ((savedInstanceState != null && intent.action !in setOf(FarmVisionContract.ACTION, FarmVisionContract.ACTION_LOCAL_SCAN)) || !FarmAskDraftContract.validDraft(text)) {
            finish()
            return
        }
        when (intent.action) {
            FarmAskDraftContract.ACTION_ASK_QUESTION -> {
                if (!FarmAskDraftContract.validQuestion(text)) { finish(); return }
                lifecycleScope.launch {
                    try {
                        val question = text!!.trim()
                        val assistant = resolveConfirmedFarmPhotoAssistant(settingsStore.settingsFlow.first { !it.init })
                        if (assistant == null) {
                            openUnsentQuestion(question)
                        } else {
                            val id = Uuid.random()
                            val conversation = Conversation.ofId(id = id, assistantId = assistant.id, messages = emptyList())
                                .copy(title = question.take(60), enabledLorebookIds = emptySet(), enabledAdditionalContextIds = emptySet())
                            chatService.ensureConversationPersistenceMode(id, ChatPersistenceMode.PERSIST_ON_REPLY)
                            chatService.saveConversation(id, conversation, preserveConsolidation = true)
                            chatService.sendMessage(id, listOf(UIMessagePart.Text(question)),
                                persistenceMode = ChatPersistenceMode.PERSIST_ON_REPLY,
                                userInitiated = true, isolatedFarmQuestion = true)
                            startActivity(Intent(this@FarmAskHostActivity, RouteActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                                putExtra(RouteActivity.EXTRA_CONVERSATION_ID, id.toString())
                            })
                        }
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) {
                        Toast.makeText(this@FarmAskHostActivity, "Could not open AI chat / AI चैट नहीं खुली", Toast.LENGTH_LONG).show()
                    } finally { finish() }
                }
            }
            FarmAskDraftContract.ACTION -> {
                openDraft(ResolvedSharePayload(text = text!!, mimeType = "text/plain", attachments = emptyList(),
                    reviewedFarmTextDraft = true))
                finish()
            }
            FarmVisionContract.ACTION_LOCAL_SCAN -> {
                if (!FarmVisionContract.isShortRequest(text!!)) { finish(); return }
                val id = runCatching { Uuid.parse(requireNotNull(intent.getStringExtra(FarmVisionContract.EXTRA_SCAN_ID))) }.getOrNull()
                if (id == null) { finish(); return }
                lifecycleScope.launch {
                    try { acceptLocalPhoto(id, text) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { showFailure() }
                    finally { finish() }
                }
            }
            FarmVisionContract.ACTION -> {
                val dir = File(cacheDir, FarmVisionContract.STAGING_DIR).canonicalFile
                val staged = runCatching {
                    val uri = Uri.parse(intent.getStringExtra(FarmVisionContract.EXTRA_PHOTO) ?: error("Missing photo"))
                    require(uri.scheme == "file" && uri.authority.isNullOrEmpty())
                    File(requireNotNull(uri.path)).canonicalFile.takeIf {
                        it.parentFile == dir && it.name.startsWith("review-") && it.extension == "jpg" &&
                            it.isFile && it.length() in 1..FarmVisionContract.MAX_PHOTO_BYTES
                    } ?: error("Not a reviewed photo")
                }.getOrNull()
                if (staged == null) {
                    showFailure()
                    finish()
                    return
                }
                val pendingStore = FarmPendingVisionStore(this)
                if (savedInstanceState != null || intent.getBooleanExtra(FarmVisionContract.EXTRA_RESUME_PENDING, false)) {
                    // A restored or explicitly resumed activity can only review a saved draft.
                    // Never execute a previous confirmation again.
                    val draft = pendingStore.load()?.takeIf { it.file == staged && it.request == text }
                    if (draft != null) {
                        lifecycleScope.launch {
                            val recovered = try {
                                reconcileAcceptedPhoto(draft, pendingStore)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                false
                            }
                            if (!recovered) showPendingPhoto(draft, pendingStore)
                        }
                    } else finish()
                    return
                }
                lifecycleScope.launch {
                    var retained = false
                    try {
                        val direct = intent.getBooleanExtra(FarmVisionContract.EXTRA_CONFIRMED_SEND, false) &&
                            FarmVisionContract.isShortRequest(text!!)
                        if (direct) {
                            val selection = FarmVisionSelection(
                                intent.getStringExtra(FarmVisionContract.EXTRA_SELECTED_CROP),
                                intent.getStringExtra(FarmVisionContract.EXTRA_SELECTED_PART),
                                intent.getStringExtra(FarmVisionContract.EXTRA_SELECTED_MODE),
                            )
                            val draft = pendingStore.save(staged, text!!, selection)
                            if (draft == null) {
                                showFailure()
                                return@launch
                            }
                            retained = true
                            if (reconcileAcceptedPhoto(draft, pendingStore)) return@launch
                            val target = resolveConfirmedFarmPhotoAssistant(settingsStore.settingsFlow.first { !it.init })
                            if (target == null) {
                                showPendingPhoto(draft, pendingStore)
                            } else {
                                try {
                                    sendReviewedPhoto(draft, pendingStore, target)
                                    finish()
                                } catch (cancel: CancellationException) { throw cancel }
                                catch (_: Exception) {
                                    showFailure()
                                    if (pendingStore.load() == draft) showPendingPhoto(draft, pendingStore) else finish()
                                }
                            }
                            return@launch
                        }
                        val imported = ChatAttachmentManager.importChatFile(Uri.fromFile(staged), "crop-photo.jpg", "image/jpeg")
                            ?: error("Could not attach the reviewed photo")
                        me.rerere.rikkahub.data.ai.FarmVisionOrigin.remember(this@FarmAskHostActivity, imported.uri)
                        // Legacy prompts may open a draft but are never posted automatically.
                        openDraft(ResolvedSharePayload(text = text!!, mimeType = "image/jpeg", requiresFarmVision = true,
                            attachments = listOf(ShareAttachment(imported.uri.toString(), "crop-photo.jpg", "image/jpeg"))))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        showFailure()
                        if (retained) finish()
                    } finally {
                        if (!retained) {
                            staged.delete()
                            finish()
                        }
                    }
                }
            }
            else -> finish()
        }
    }
    /** New local scan path, independent of the legacy single-slot NVIDIA setup draft. */
    private suspend fun acceptLocalPhoto(id: Uuid, request: String) {
        val jobs = me.rerere.rikkahub.service.scanner.SmartScanJobs.get(this)
        val language = if (request.startsWith("Analyze") || request.startsWith("Read")) "en" else "hi"
        // Retry after recreation uses the durable receipt and never reimports or starts another scan.
        if (chatService.hasAcceptedFarmPhoto(id, request)) {
            appScope.launch(kotlinx.coroutines.Dispatchers.IO) { try { jobs.reconcile(id) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { /* Chat can retry reconciliation. */ } }
            openAcceptedPhotoConversation(id)
            return
        }
        val directory = File(cacheDir, FarmVisionContract.STAGING_DIR).canonicalFile
        val raw = Uri.parse(requireNotNull(intent.getStringExtra(FarmVisionContract.EXTRA_PHOTO)))
        require(raw.scheme == "file" && raw.authority.isNullOrEmpty())
        val staged = File(requireNotNull(raw.path)).canonicalFile
        require(staged.parentFile == directory && staged.name.matches(Regex("review-[A-Za-z0-9_-]+\\.jpg")) &&
            staged.isFile && staged.length() in 1..FarmVisionContract.MAX_PHOTO_BYTES)
        jobs.prepare(id, request, language)
        try {
            val photo = ChatAttachmentManager.importChatFile(Uri.fromFile(staged), "crop-photo.jpg", "image/jpeg")
                ?.uri ?: error("Could not import reviewed photo")
            me.rerere.rikkahub.data.ai.FarmVisionOrigin.remember(this, photo)
            me.rerere.rikkahub.data.ai.FarmVisionOrigin.rememberLocalScan(this, photo, id.toString())
            val assistant = settingsStore.settingsFlow.first { !it.init }.getCurrentAssistant()
            chatService.acceptReviewedFarmPhoto(id, assistant.id, request, photo.toString())
            staged.delete()
        } catch (cancelled: CancellationException) {
            // Process/recreation can resume with staged source or durable receipt. Keep the marker.
            throw cancelled
        } catch (failure: Exception) {
            // The store checks actual durable absence; never remove a committed receipt.
            jobs.abandonPrepared(id)
            throw failure
        }
        // The Room receipt is durable. Hand off immediately; scheduling survives Activity finish.
        // Chat entry and process startup independently reconcile any pending receipt.
        appScope.launch(kotlinx.coroutines.Dispatchers.IO) { try { jobs.enqueueAccepted(id, language) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { /* Chat can retry reconciliation. */ } }
        openAcceptedPhotoConversation(id)
    }

    /** Review is local only. Saving a key or selecting Automatic never sends the image. */
    private fun showPendingPhoto(draft: FarmPendingVisionDraft, store: FarmPendingVisionStore) {
        val english = draft.request.startsWith("Analyze") || draft.request.startsWith("Read")
        fun t(hi: String, en: String) = if (english) en else hi
        fun retake() {
            store.discard(draft)
            startActivity(Intent(this, FarmToolsActivity::class.java)
                .putExtra(FarmEntry.EXTRA, FarmEntry.CropObservation.name)
                .putExtra(FarmHostSetup.EMBEDDED_EXTRA, true))
            finish()
        }
        setContent {
            val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
            val assistant = resolveConfirmedFarmPhotoAssistant(settings)
            val keyProvider = settings.providers.filterIsInstance<ProviderSetting.OpenAI>()
                .firstOrNull { it.isNvidiaNim() && it.subscriptionAccount == null && it.hasSetupKey() }
            val scope = rememberCoroutineScope()
            var key by remember { mutableStateOf("") } // Never saved in a Bundle or draft metadata.
            var busy by remember { mutableStateOf(false) }
            var failure by remember { mutableStateOf(false) }
            var readyImage by remember { mutableStateOf(false) }
            var imageError by remember { mutableStateOf(false) }
            var expired by remember { mutableStateOf(false) }
            LaunchedEffect(draft) {
                val remaining = (FarmPendingVisionStore.MAX_AGE_MS - (System.currentTimeMillis() - draft.createdAt)).coerceAtLeast(0L)
                kotlinx.coroutines.delay(remaining)
                expired = store.load() != draft
            }
            me.rerere.rikkahub.ui.theme.RikkahubTheme {
                AlertDialog(
                    onDismissRequest = { if (!busy) finish() }, // Keep locally for later; no send.
                    title = { Text(t("फ़ोटो भेजने से पहले समीक्षा", "Review before sending photo")) },
                    text = {
                        Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            val request = remember(draft.file) { ImageRequest.Builder(this@FarmAskHostActivity)
                                .data(draft.file).memoryCachePolicy(CachePolicy.DISABLED).diskCachePolicy(CachePolicy.DISABLED)
                                .networkCachePolicy(CachePolicy.DISABLED).build() }
                            if (!expired && !imageError) AsyncImage(model = request,
                                contentDescription = t("सहेजी गई स्थानीय फ़ोटो", "Saved local photo"),
                                modifier = Modifier.fillMaxWidth().height(170.dp).testTag("pending_farm_photo_preview"),
                                contentScale = ContentScale.Fit,
                                onSuccess = { readyImage = true }, onError = { imageError = true; readyImage = false })
                            Text(draft.request)
                            Text(t("केवल पुष्टि के बाद फ़ोटो NVIDIA को भेजी जाएगी। सार्वजनिक संदर्भ के लिए केवल पौधे का सार्वजनिक नाम खोजा जा सकता है।",
                                "Only after confirmation is the photo sent to NVIDIA. A public plant name may be used for an optional public reference."),
                                style = MaterialTheme.typography.bodySmall)
                            listOfNotNull(draft.selection.crop, draft.selection.part, draft.selection.mode).takeIf { it.isNotEmpty() }?.let {
                                Text(t("स्थानीय चयन: ", "Local selection: ") + it.joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            Text(t("यह स्थानीय ड्राफ्ट 24 घंटे बाद समाप्त हो जाता है। API key सहेजने से फ़ोटो नहीं भेजी जाती। भेजने के लिए अलग बटन दबाएँ।",
                                "This local draft expires after 24 hours. Saving the API key does not send it. Tap Send separately."),
                                style = MaterialTheme.typography.bodySmall)
                            if (expired || imageError) Text(t("फ़ोटो उपलब्ध नहीं है। नई फ़ोटो लें।", "Photo unavailable. Take another photo."),
                                color = MaterialTheme.colorScheme.error)
                            if (!expired && !imageError && assistant == null) {
                                if (keyProvider == null) {
                                    OutlinedTextField(value = key, onValueChange = { if (it.length <= 4096) key = it },
                                        label = { Text("NVIDIA API key") }, singleLine = true, enabled = !busy,
                                        visualTransformation = PasswordVisualTransformation(),
                                        modifier = Modifier.fillMaxWidth().testTag("pending_farm_nvidia_key"))
                                    Button(enabled = key.isNotBlank() && !busy && !settings.init, onClick = {
                                        val input = key.trim().replaceFirst(Regex("^(?:Authorization:[ \t]*)?Bearer[ \t]+", RegexOption.IGNORE_CASE), "")
                                        if (input.equals("Bearer", true) || !Regex("[A-Za-z0-9._~+/=-]+").matches(input)) {
                                            failure = true
                                        } else {
                                            busy = true; failure = false
                                            scope.launch {
                                                try {
                                                    settingsStore.update { current ->
                                                        require(current.providers.filterIsInstance<ProviderSetting.OpenAI>().none { it.isNvidiaNim() && it.subscriptionAccount == null && it.hasSetupKey() })
                                                        current.withOnboardingNvidiaKey(input)
                                                    }
                                                    key = ""
                                                } catch (cancel: CancellationException) { throw cancel }
                                                catch (_: Exception) { failure = true }
                                                finally { busy = false }
                                            }
                                        }
                                    }, modifier = Modifier.testTag("pending_farm_save_key")) { Text(t("Key सहेजें", "Save key")) }
                                } else {
                                    Button(enabled = !busy && !settings.init, onClick = {
                                        busy = true; failure = false
                                        scope.launch {
                                            try {
                                                settingsStore.update { current ->
                                                    current.activateNvidiaAuto(keyProvider.id, current.getCurrentAssistant().id)
                                                }
                                            } catch (cancel: CancellationException) { throw cancel }
                                            catch (_: Exception) { failure = true }
                                            finally { busy = false }
                                        }
                                    }) { Text(t("NVIDIA Automatic चुनें", "Use NVIDIA Automatic")) }
                                }
                            }
                            if (failure) Text(t("सेटअप या भेजना शुरू नहीं हुआ। फिर कोशिश करें।", "Setup or sending could not start. Try again."),
                                color = MaterialTheme.colorScheme.error)
                            TextButton(enabled = !busy, onClick = ::retake,
                                modifier = Modifier.testTag("pending_farm_retake")) { Text(t("नई फ़ोटो लें", "Retake")) }
                            TextButton(enabled = !busy, onClick = { finish() }) { Text(t("बाद के लिए रखें", "Keep for later")) }
                        }
                    },
                    confirmButton = {
                        TextButton(enabled = !busy && readyImage && !expired && !imageError && assistant != null,
                            modifier = Modifier.testTag("pending_farm_send"), onClick = {
                                busy = true; failure = false
                                lifecycleScope.launch {
                                    try {
                                        val target = resolveConfirmedFarmPhotoAssistant(settingsStore.settingsFlow.first { !it.init })
                                            ?: error("Photo setup changed")
                                        sendReviewedPhoto(draft, store, target)
                                        finish()
                                    } catch (cancel: CancellationException) { throw cancel }
                                    catch (_: Exception) {
                                        expired = store.load() != draft
                                        failure = true
                                    } finally { busy = false }
                                }
                            }) { Text(t("फ़ोटो भेजें", "Send photo")) }
                    },
                    dismissButton = {
                        TextButton(enabled = !busy, modifier = Modifier.testTag("pending_farm_cancel"),
                            onClick = { store.discard(draft); finish() }) { Text(t("रद्द करें", "Cancel")) }
                    },
                )
            }
        }
    }

    // The request ID survives the process; opening a receipt never restarts a provider request.
    private suspend fun reconcileAcceptedPhoto(
        draft: FarmPendingVisionDraft,
        store: FarmPendingVisionStore,
    ): Boolean {
        val reservation = store.reserve(draft) ?: return false
        try {
            val id = Uuid.parse(draft.requestId)
            if (!chatService.hasAcceptedFarmPhoto(id, draft.request)) return false
            store.commitAccepted(reservation)
            openAcceptedPhotoConversation(id)
            finish()
            return true
        } finally {
            store.release(reservation)
        }
    }

    // A cancelled/failed import or database transaction leaves the original review intact.
    // Only the newly accepted explicit Send path may launch provider generation.
    private suspend fun sendReviewedPhoto(
        draft: FarmPendingVisionDraft,
        store: FarmPendingVisionStore,
        assistant: Assistant,
    ) {
        val reservation = store.reserve(draft) ?: error("Review changed, expired, or already sending")
        try {
            val id = Uuid.parse(draft.requestId)
            val text = draft.request
            if (chatService.hasAcceptedFarmPhoto(id, text)) {
                store.commitAccepted(reservation)
                openAcceptedPhotoConversation(id)
                return
            }
            val photo = ChatAttachmentManager.importChatFile(Uri.fromFile(draft.file), "crop-photo.jpg", "image/jpeg")
                ?.uri ?: error("Could not attach the reviewed photo")
            me.rerere.rikkahub.data.ai.FarmVisionOrigin.remember(this, photo)
            if (FarmVisionContract.wantsPublicReference(text)) {
                me.rerere.rikkahub.data.ai.FarmVisionOrigin.rememberPublicReference(this, photo)
            }
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val newlyAccepted = chatService.acceptReviewedFarmPhoto(id, assistant.id, text, photo.toString())
            // Room, not an asynchronous job, acknowledged the private local turn and image.
            // If cleanup fails, the same ID can still reconcile; do not submit it twice.
            store.commitAccepted(reservation)
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (newlyAccepted) chatService.generateAcceptedFarmPhoto(id, text)
            openAcceptedPhotoConversation(id)
        } finally {
            store.release(reservation)
        }
    }

    private fun openAcceptedPhotoConversation(id: Uuid) {
        startActivity(Intent(this, RouteActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(RouteActivity.EXTRA_CONVERSATION_ID, id.toString())
        })
    }

    private fun openUnsentQuestion(question: String) {
        openDraft(ResolvedSharePayload(text = question, mimeType = "text/plain",
            attachments = emptyList(), reviewedFarmTextDraft = true))
        Toast.makeText(applicationContext, me.rerere.rikkahub.R.string.farmer_ai_key_required,
            Toast.LENGTH_LONG).show()
    }

    private fun openDraft(payload: ResolvedSharePayload) {
        startActivity(Intent(this, RouteActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putResolvedSharePayload(payload)
        })
    }
    private fun showMissingNvidia() {
        Toast.makeText(this, me.rerere.rikkahub.R.string.farmer_ai_key_required, Toast.LENGTH_LONG).show()
    }
    private fun showFailure() {
        Toast.makeText(this, "Could not start photo analysis / AI फ़ोटो जाँच शुरू नहीं हो सकी", Toast.LENGTH_LONG).show()
    }
}
