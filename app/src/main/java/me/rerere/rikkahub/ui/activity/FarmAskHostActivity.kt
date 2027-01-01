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
import me.rerere.ai.core.MessageRole
import androidx.lifecycle.lifecycleScope
import com.ramagro.ai.FarmAskDraftContract
import com.ramagro.ai.FarmVisionContract
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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
    private var inlineId by mutableStateOf<Uuid?>(null)
    private var inlineFailure by mutableStateOf(false)
    private var inlineStopped by mutableStateOf(false)
    private var inlineStartJob: Job? = null
    private val inlineBinding by lazy {
        InlineFarmReplyBinding<Uuid>(
            retain = { chatService.addConversationReference(it, scheduleMemoryMaintenance = false) },
            release = { chatService.removeConversationReference(it, scheduleMemoryMaintenance = false) },
            stop = { chatService.stopGeneration(it) },
        )
    }

    override fun onSaveInstanceState(outState: Bundle) {
        inlineId?.let { outState.putString(INLINE_CONVERSATION_STATE, it.toString()) }
        outState.putBoolean(INLINE_STOPPED_STATE, inlineStopped)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        // UI ownership is not request ownership. ChatService keeps active generation
        // referenced in its application scope; only explicit Stop cancels it.
        inlineBinding.detach()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent.getStringExtra(FarmAskDraftContract.EXTRA_TEXT)
        val inline = intent.action == FarmAskDraftContract.ACTION_ASK_QUESTION &&
            intent.getBooleanExtra(FarmAskDraftContract.EXTRA_INLINE_REPLY, false)
        if ((savedInstanceState != null && intent.action != FarmVisionContract.ACTION && !inline) || !FarmAskDraftContract.validDraft(text)) {
            finish()
            return
        }
        when (intent.action) {
            FarmAskDraftContract.ACTION_ASK_QUESTION -> {
                if (!FarmAskDraftContract.validQuestion(text)) { finish(); return }
                if (inline) {
                    inlineStopped = savedInstanceState?.getBoolean(INLINE_STOPPED_STATE, false) ?: false
                    val restoredId = savedInstanceState?.getString(INLINE_CONVERSATION_STATE)
                        ?.let { runCatching { Uuid.parse(it) }.getOrNull() }
                    showInlineQuestion(text!!.trim(), savedInstanceState != null, restoredId)
                    return
                }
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

    private fun showInlineQuestion(question: String, restoring: Boolean, restoredId: Uuid?) {
        val english = intent.getBooleanExtra(FarmAskDraftContract.EXTRA_INLINE_ENGLISH, true)
        val dark = intent.getBooleanExtra(FarmAskDraftContract.EXTRA_INLINE_DARK, true)
        fun t(hi: String, en: String) = if (english) en else hi
        fun close() {
            // Preparing is brief but not yet accepted by ChatService. Let it finish
            // or explicitly Stop; do not lose an unsent question on outside/back tap.
            if (inlineId != null || inlineFailure || inlineStopped) finish()
        }
        fun stop() {
            if (inlineStopped) return
            inlineStopped = true
            if (inlineId == null) inlineStartJob?.cancel()
            else inlineBinding.stopExplicitly()
        }
        setContent {
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                val id = inlineId
                var reply = ""
                var running = id == null && !inlineFailure && !inlineStopped
                if (id != null) {
                    val conversation by remember(id) { chatService.getConversationFlow(id) }.collectAsStateWithLifecycle()
                    val generating by remember(id) { chatService.getGenerationJobStateFlow(id).map { it != null } }
                        .collectAsStateWithLifecycle(initialValue = chatService.isGenerating(id))
                    reply = conversation.currentMessages.lastOrNull { it.role == MessageRole.ASSISTANT }?.toContentText().orEmpty()
                    running = generating && !inlineStopped
                }
                AlertDialog(
                    onDismissRequest = ::close,
                    title = { Text(t("Ram Agro AI का जवाब", "Ram Agro AI reply")) },
                    text = {
                        Column(Modifier.fillMaxWidth().heightIn(max = 440.dp)
                            .verticalScroll(rememberScrollState()).testTag("farm_inline_reply"),
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(question, style = MaterialTheme.typography.titleSmall)
                            if (reply.isNotBlank()) Text(reply, style = MaterialTheme.typography.bodyMedium)
                            if (running) Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                Text(t("जवाब आ रहा है…", "Replying…"))
                            }
                            if (running && id != null) Text(t("छिपाने से जवाब नहीं रुकेगा। चैट इतिहास में खोलें। Android बैकग्राउंड में काम रोक सकता है।",
                                "Hiding does not stop this reply. Open it from chat history. Android may interrupt background work."),
                                style = MaterialTheme.typography.bodySmall)
                            if (inlineStopped) {
                                Text(t("अनुरोध रोक दिया गया।", "Request stopped."))
                            } else if (!running && reply.isBlank()) {
                                Text(if (inlineFailure) t("अभी जवाब शुरू नहीं हो पाया। सवाल फिर भेज सकते हैं।",
                                    "Could not start or reconnect. You can send the question again.")
                                else t("पूरा जवाब नहीं मिला। चैट में सहेजा सवाल देखें।",
                                    "No complete reply received. Open the chat to view the saved question."))
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = ::close, enabled = id != null || inlineFailure || inlineStopped,
                        modifier = Modifier.testTag("farm_inline_close")) {
                        Text(if (running) t("छिपाएँ", "Hide") else t("बंद करें", "Close"))
                    } },
                    dismissButton = {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (running && (!restoring || id != null)) TextButton(onClick = ::stop, modifier = Modifier.testTag("farm_inline_stop")) {
                                Text(t("रोकें", "Stop"))
                            }
                            // The accepted thread is the same on completion, failure, or while running.
                            if (id != null) TextButton(onClick = {
                                startActivity(Intent(this@FarmAskHostActivity, RouteActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                                    putExtra(RouteActivity.EXTRA_CONVERSATION_ID, id.toString())
                                })
                                finish()
                            }, modifier = Modifier.testTag("farm_inline_open_chat")) {
                                Text(t("पूरी चैट", "Full chat"))
                            }
                        }
                    })
            }
        }
        inlineStartJob = lifecycleScope.launch {
            try {
                if (restoring) {
                    // Reconnect only to the app-owned previously accepted identifier.
                    // A missing/invalid saved request is never replayed automatically.
                    val id = restoredId
                    val savedChat = id?.let { chatService.ensureConversationLoaded(it) }
                    if (id == null || savedChat == null ||
                        (savedChat.currentMessages.isEmpty() && !chatService.isGenerating(id))) {
                        if (!inlineStopped) inlineFailure = true
                        return@launch
                    }
                    inlineBinding.restore(id)
                    inlineId = id
                    return@launch
                }
                val assistant = resolveConfirmedFarmPhotoAssistant(settingsStore.settingsFlow.first { !it.init })
                    ?: run {
                        // Nothing has been dispatched. Keep the exact question editable, just as
                        // for the main-chat action. Never replay on restoration or after Stop.
                        if (!inlineStopped && !isFinishing) {
                            openUnsentQuestion(question)
                            finish()
                        }
                        return@launch
                    }
                val id = Uuid.random()
                val conversation = Conversation.ofId(id = id, assistantId = assistant.id, messages = emptyList())
                    .copy(title = question.take(60), enabledLorebookIds = emptySet(), enabledAdditionalContextIds = emptySet())
                chatService.ensureConversationPersistenceMode(id, ChatPersistenceMode.PERSIST_ON_REPLY)
                chatService.saveConversation(id, conversation, preserveConsolidation = true)
                if (isFinishing || inlineStopped) return@launch
                inlineBinding.start(id) { acceptedId ->
                    chatService.sendMessage(acceptedId, listOf(UIMessagePart.Text(question)),
                        persistenceMode = ChatPersistenceMode.PERSIST_ON_REPLY,
                        userInitiated = true, isolatedFarmQuestion = true)
                }
                inlineId = id
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { inlineFailure = true }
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
    private companion object {
        const val INLINE_CONVERSATION_STATE = "inline_farm_accepted_conversation_id"
        const val INLINE_STOPPED_STATE = "inline_farm_stopped"
    }

    private fun showMissingNvidia() {
        Toast.makeText(this, me.rerere.rikkahub.R.string.farmer_ai_key_required, Toast.LENGTH_LONG).show()
    }
    private fun showFailure() {
        Toast.makeText(this, "Could not start photo analysis / AI फ़ोटो जाँच शुरू नहीं हो सकी", Toast.LENGTH_LONG).show()
    }
}
