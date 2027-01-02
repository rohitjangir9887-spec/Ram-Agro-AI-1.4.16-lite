package me.rerere.rikkahub.service.nvidia

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.NvidiaHealth
import me.rerere.ai.provider.NvidiaCapabilityRegistry
import me.rerere.ai.provider.NVIDIA_AUTO_MODEL_ID
import me.rerere.ai.provider.ProviderProxy
import me.rerere.ai.provider.NvidiaInferenceMode
import me.rerere.ai.provider.NvidiaProbeEvidencePending
import me.rerere.ai.provider.hasSingleNvidiaAccount
import me.rerere.ai.core.Tool
import me.rerere.ai.core.InputSchema
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.NvidiaModelHealth
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.provider.isNvidiaNim
import me.rerere.ai.provider.isNvidiaTextCandidate
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.util.KeyRequestException
import me.rerere.rikkahub.AppScope
import me.rerere.rikkahub.data.ai.models.ModelMetadataResolver

internal class NvidiaModelHealthService(
    appScope: AppScope,
    private val manager: ProviderManager,
    private val resolver: ModelMetadataResolver,
) {
    private val runner = NvidiaProbeRunner<Model>(
        scope = appScope, authoritativeDiscovery = true, maxWorkers = 1, key = { it.modelId }, classify = { error -> classifyProbeFailure(error, (error as? KeyRequestException)?.statusCode) },
        timeoutMs = { model, attempt ->
            val reasoning = ModelAbility.REASONING in model.abilities ||
                model.reasoningConfig != null || model.modelId.contains("reason", ignoreCase = true)
            if (reasoning) { if (attempt == 1) 90_000L else 150_000L }
            else { if (attempt == 1) 45_000L else 75_000L }
        },
    )
    val scans = runner.scans
    val foreground = MutableStateFlow<Pair<String, Long>?>(null)
    private val lock = Any()
    private val scannedRevisions = mutableMapOf<String, NvidiaModelHealth.Revision>()

    init {
        // Covers settings writes outside the provider editor (e.g. backup
        // restoration), without exposing credentials or initializing other tests.
        appScope.launch {
            NvidiaModelHealth.connectionChanges.collect { discardChangedScans() }
        }
    }

    private fun discardChangedScans() = synchronized(lock) {
        val stale = scannedRevisions.filterValues { !NvidiaModelHealth.isCurrent(it) }.keys
        stale.forEach { id ->
            scannedRevisions.remove(id)
            runner.discard(id)
        }
    }

    fun connectionEdited(before: ProviderSetting?, after: ProviderSetting?) {
        NvidiaModelHealth.connectionChanged(before, after)
        discardChangedScans()
    }

    fun cancel(id: String, runId: Long) = runner.cancel(id, runId)
    fun cancel(provider: ProviderSetting.OpenAI) = runner.cancel(provider.id.toString())

    fun start(provider: ProviderSetting.OpenAI): Boolean = synchronized(lock) {
        if (!provider.isNvidiaNim() || !provider.enabled || provider.subscriptionAccount != null ||
            provider.proxy != ProviderProxy.None) return@synchronized false
        // Snapshot the settings; no key or file is persisted by the scan.
        val snapshot = snapshotNvidiaHealthProvider(provider)
        if (!snapshot.hasSingleNvidiaAccount()) return@synchronized false
        val revision = NvidiaModelHealth.capture(snapshot) ?: return@synchronized false
        if (!NvidiaModelHealth.probeRetryAllowed(revision)) return@synchronized false
        fun checkCurrent() {
            if (!NvidiaModelHealth.isCurrent(revision)) throw CancellationException("NVIDIA connection changed")
        }
        val instance = try { manager.getProviderByType(snapshot) }
            catch (_: IllegalArgumentException) { return@synchronized false }
        val saved = (snapshot.models + snapshot.nvidiaAutoCandidates)
            .filter { it.isNvidiaTextCandidate() && it.modelId.lowercase() in NvidiaCapabilityRegistry.automaticChatIds }
        val started = runner.start(
            id = snapshot.id.toString(), saved = saved,
            discover = {
                withContext(revision) {
                    checkCurrent()
                    val listed = try { instance.listModels(snapshot) } catch (error: KeyRequestException) {
                        val status = classifyProbeFailure(error, error.statusCode)
                        if (status.isAccountStop) NvidiaModelHealth.update(revision, NVIDIA_AUTO_MODEL_ID,
                            healthForProbe(status), retryAfterMs = error.retryAfterMs, httpStatus = error.statusCode)
                        throw error
                    }
                    resolver.applyToModels(listed, providerHint = snapshot)
                        .filter { it.isNvidiaTextCandidate() && it.modelId.lowercase() in NvidiaCapabilityRegistry.automaticChatIds }.also { checkCurrent() }
                }
            },
            test = { model, timeout ->
                checkCurrent()
                val isVision = Modality.IMAGE in model.inputModalities
                val supportsTools = ModelAbility.TOOL in model.abilities
                val probeCount = 1 + (if (isVision) 1 else 0) + (if (supportsTools) 1 else 0)
                val budget = ((timeout - 1_500L) / probeCount).coerceAtLeast(1L)
                val modelParams = TextGenerationParams(
                    model = model.copy(customHeaders = emptyList(), customBodies = emptyList()),
                    maxTokens = minOf(model.maxOutputTokens?.coerceAtLeast(1) ?: 1024,
                        if (ModelAbility.REASONING in model.abilities) 1024 else 512),
                    // Health tests must not reuse any saved custom messages, headers or private content.
                )
                suspend fun probe(mode: NvidiaInferenceMode, history: List<UIMessage>,
                    params: TextGenerationParams, valid: (List<UIMessagePart>) -> Boolean): ProbeStatus {
                    checkCurrent()
                    var retryAfter: Long? = null
                    var httpStatus: Int? = null
                    val status = try {
                        withTimeoutOrNull(budget) {
                            val response = withContext(revision + NvidiaProbeEvidencePending()) { instance.generateText(snapshot, history, params) }
                            val parts = response.choices.flatMap { it.delta?.parts.orEmpty() + it.message?.parts.orEmpty() }
                            when {
                                valid(parts) -> ProbeStatus.WORKING
                                parts.any { it is UIMessagePart.Text && it.text.isNotBlank() } -> ProbeStatus.REQUEST_REJECTED
                                parts.any { it is UIMessagePart.Reasoning || it is UIMessagePart.Thinking } -> ProbeStatus.REASONING_ONLY
                                else -> ProbeStatus.EMPTY_RESPONSE
                            }
                        } ?: ProbeStatus.TIMEOUT
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        retryAfter = (error as? KeyRequestException)?.retryAfterMs
                        httpStatus = (error as? KeyRequestException)?.statusCode
                        classifyProbeFailure(error, httpStatus)
                    }
                    checkCurrent()
                    NvidiaModelHealth.update(revision, model.modelId, healthForProbe(status), mode,
                        retryAfterMs = retryAfter, allowAccountRecovery = true, httpStatus = httpStatus)
                    return status
                }
                fun answerText(parts: List<UIMessagePart>) =
                    parts.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text }.trim().trimEnd('.', '!')
                val textStatus = probe(NvidiaInferenceMode.TEXT,
                    listOf(UIMessage.user(NvidiaProbeEvidencePending.TEXT_PROMPT)), modelParams) {
                    answerText(it).equals("OK", true)
                }
                if (textStatus.isAccountStop) textStatus else {
                    // The fixture is a generated 64x64 red PNG, never a farmer photo or external URL.
                    val imageStatus = if (isVision) probe(NvidiaInferenceMode.IMAGE,
                        listOf(UIMessage(role = MessageRole.USER, parts = listOf(
                            UIMessagePart.Text(NvidiaProbeEvidencePending.IMAGE_PROMPT),
                            UIMessagePart.Image(NvidiaProbeEvidencePending.RED_PNG),
                        ))), modelParams) { answerText(it).equals("red", true) } else null
                    if (imageStatus?.isAccountStop == true) imageStatus else {
                        val toolStatus = if (supportsTools) {
                            val tool = Tool(name = NvidiaProbeEvidencePending.TOOL_NAME, description = NvidiaProbeEvidencePending.TOOL_DESCRIPTION,
                                parameters = { InputSchema.Obj(JsonObject(emptyMap()), emptyList()) }, execute = { JsonNull })
                            probe(NvidiaInferenceMode.TOOL,
                                listOf(UIMessage.user(NvidiaProbeEvidencePending.TOOL_PROMPT)),
                                modelParams.copy(tools = listOf(tool))) { parts ->
                                val calls = parts.filterIsInstance<UIMessagePart.ToolCall>()
                                calls.size == 1 && calls.single().toolName == NvidiaProbeEvidencePending.TOOL_NAME &&
                                    runCatching {
                                        (Json.parseToJsonElement(calls.single().arguments) as? JsonObject)?.isEmpty() == true
                                    }.getOrDefault(false)
                            }
                        } else null
                        if (toolStatus?.isAccountStop == true) toolStatus else textStatus
                    }
                }
            },
            onResult = { model, status ->
                // An outer timeout may interrupt the probe before it can record a result.
                if (!status.isAccountStop && status != ProbeStatus.WORKING)
                    NvidiaModelHealth.update(revision, model.modelId, healthForProbe(status), NvidiaInferenceMode.TEXT)
            },
        )
        if (started) {
            scannedRevisions[snapshot.id.toString()] = revision
            // A concurrent store update can occur between ticket capture and
            // runner start; discard even if the observer already woke.
            discardChangedScans()
        }
        started && NvidiaModelHealth.isCurrent(revision)
    }
}

/** Provider copy() drops transient secure-store keys; retain them only in memory for the probe. */
internal fun snapshotNvidiaHealthProvider(provider: ProviderSetting.OpenAI): ProviderSetting.OpenAI =
    provider.copy().also { it.resolvedApiKeyPool = provider.resolvedApiKeyPool.toList() }

/** An unsuccessful synthetic test cannot enable the route merely because HTTP returned 200. */
private fun healthForProbe(status: ProbeStatus): NvidiaHealth = when (status) {
    ProbeStatus.WORKING -> NvidiaHealth.WORKING
    ProbeStatus.UNAVAILABLE -> NvidiaHealth.UNAVAILABLE
    ProbeStatus.AUTH_ERROR -> NvidiaHealth.AUTH_ERROR
    ProbeStatus.RATE_LIMITED -> NvidiaHealth.RATE_LIMITED
    ProbeStatus.TIMEOUT -> NvidiaHealth.TIMEOUT
    else -> NvidiaHealth.INCONCLUSIVE
}
