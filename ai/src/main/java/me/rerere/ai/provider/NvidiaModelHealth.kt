package me.rerere.ai.provider

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import kotlin.time.Clock
import kotlin.uuid.Uuid

/** Account-specific evidence distinguishes a text answer from an actual media or tool test. */
enum class NvidiaInferenceMode { TEXT, IMAGE, VIDEO, AUDIO, TOOL, MIXED }

internal fun nvidiaInferenceMode(messages: List<UIMessage>): NvidiaInferenceMode {
    val parts = messages.flatMap { it.parts }
    val image = parts.any { it is UIMessagePart.Image }
    val video = parts.any { it is UIMessagePart.Video || it is UIMessagePart.Document && it.mime.startsWith("video/") }
    val audio = parts.any { it is UIMessagePart.Audio }
    if (listOf(image, video, audio).count { it } > 1) return NvidiaInferenceMode.MIXED
    return when {
        image -> NvidiaInferenceMode.IMAGE
        video -> NvidiaInferenceMode.VIDEO
        audio -> NvidiaInferenceMode.AUDIO
        else -> NvidiaInferenceMode.TEXT
    }
}

/** Marks synthetic health checks until the expected response is validated; provider
 * transport success alone must not set capability evidence while this is present. */
class NvidiaProbeEvidencePending : kotlin.coroutines.AbstractCoroutineContextElement(Key) {
    companion object Key : kotlin.coroutines.CoroutineContext.Key<NvidiaProbeEvidencePending> {
        const val TEXT_PROMPT = "Reply with the word OK, and nothing else."
        const val IMAGE_PROMPT = "What is the solid color of this image? Reply one English word."
        const val TOOL_PROMPT = "Call the probe_noop tool with an empty JSON object. Do not answer with plain text."
        const val TOOL_NAME = "probe_noop"
        const val TOOL_DESCRIPTION = "Empty local capability test. Never executed."
        const val RED_PNG = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAIAAAAlC+aJAAAAb0lEQVR4nO3PAQkAAAyEwO9feoshgnABdLep8QUNyPEFDcjxBQ3I8QUNyPEFDcjxBQ3I8QUNyPEFDcjxBQ3I8QUNyPEFDcjxBQ3I8QUNyPEFDcjxBQ3I8QUNyPEFDcjxBQ3I8QUNyPEFDcjxBQ3IPanc8OLDQitxAAAAAElFTkSuQmCC"
    }
}

/** Set by a user-initiated chat send/retry, not by background maintenance or a saved flag. */
class NvidiaUserCapabilityRequest : kotlin.coroutines.AbstractCoroutineContextElement(Key) {
    companion object Key : kotlin.coroutines.CoroutineContext.Key<NvidiaUserCapabilityRequest>
}

enum class NvidiaHealth { WORKING, UNAVAILABLE, RATE_LIMITED, AUTH_ERROR, TIMEOUT, INCONCLUSIVE }

data class NvidiaHealthResult(
    val status: NvidiaHealth,
    val checkedAt: Long = Clock.System.now().toEpochMilliseconds(),
)

/**
 * In-memory routing evidence belongs to the exact connection, not a provider UUID alone.
 * A ticket is obtained before network work starts and cannot be refreshed by a late callback.
 */
object NvidiaModelHealth {
    class Revision internal constructor(internal val providerId: Uuid) :
        kotlin.coroutines.AbstractCoroutineContextElement(Key) {
        companion object Key : kotlin.coroutines.CoroutineContext.Key<Revision>
    }
    private data class Connection(val fingerprint: String?, val revision: Revision)
    private val lock = Any()
    private val connections = mutableMapOf<Uuid, Connection>()
    private val mutable = MutableStateFlow<Map<Pair<Uuid, String>, NvidiaHealthResult>>(emptyMap())
    val results = mutable.asStateFlow()
    private val capabilities = mutableMapOf<Triple<Uuid, String, NvidiaInferenceMode>, NvidiaHealthResult>()
    private val mutableCapabilityResults = MutableStateFlow<Map<Triple<Uuid, String, NvidiaInferenceMode>, NvidiaHealthResult>>(emptyMap())
    val capabilityResults = mutableCapabilityResults.asStateFlow()
    private data class AccountBlock(val status: NvidiaHealth, val httpStatus: Int, val retryAt: Long)
    private val accountBlocks = mutableMapOf<Uuid, AccountBlock>()
    private val changes = MutableStateFlow(0L)
    val connectionChanges = changes.asStateFlow()

    /** Process-only digest, never logged, saved, or put in a UI/notification. */
    private fun fingerprint(provider: ProviderSetting?): String? {
        val p = (provider as? ProviderSetting.OpenAI)?.takeIf { it.isNvidiaNim() } ?: return null
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        fun add(value: String) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.size).array())
            digest.update(bytes)
        }
        add(p.baseUrl); add(p.chatCompletionsPath); add(p.enabled.toString())
        when (val proxy = p.proxy) {
            ProviderProxy.None -> add("none")
            is ProviderProxy.Http -> {
                add("http"); add(proxy.address); add(proxy.port.toString())
                add(proxy.username.orEmpty()); add(proxy.password.orEmpty())
            }
        }
        add(p.keyPoolConfig.strategy.name)
        add(p.apiKey)
        // Hydrated entries expose the same inline secrets to the UI as the resolved
        // pool; effective keys retain compatibility with provider copies and imports.
        val keys = p.buildEffectiveApiKeyPool()
        add(keys.size.toString())
        keys.forEach { add(it.id.toString()); add(it.value) }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun capture(provider: ProviderSetting.OpenAI): Revision? = synchronized(lock) {
        val key = fingerprint(provider) ?: return@synchronized null
        val current = connections[provider.id]
        if (current != null) {
            return@synchronized current.revision.takeIf { current.fingerprint == key }
        }
        Revision(provider.id).also { connections[provider.id] = Connection(key, it) }
    }

    /** A health scan passes its original ticket into nested direct calls. In
     * particular A→B→A cannot turn an old queued probe into a new A result. */
    suspend fun captureForRequest(provider: ProviderSetting.OpenAI): Revision? {
        val inherited = kotlinx.coroutines.currentCoroutineContext()[Revision]
        return if (inherited?.providerId == provider.id) inherited else capture(provider)
    }

    /** Only the actual settings/draft edit may advance the connection. A→B→A
     * gets a new revision, even when the same key is used again. Non-NVIDIA
     * changes are ignored and unrelated NVIDIA providers keep their evidence. */
    fun connectionChanged(before: ProviderSetting?, after: ProviderSetting?) {
        val id = after?.id ?: before?.id ?: return
        val old = fingerprint(before)
        val next = fingerprint(after)
        if (old == next) return
        synchronized(lock) {
            val current = connections[id]
            if (current != null && current.fingerprint == next) return@synchronized
            connections[id] = Connection(next, Revision(id))
            mutable.update { entries -> entries.filterKeys { it.first != id } }
            capabilities.keys.removeAll { it.first == id }
            accountBlocks.remove(id)
            mutableCapabilityResults.value = capabilities.toMap()
            changes.value++
        }
    }

    /** Only connection changes revoke account-specific saved permissions. */
    fun sameConnection(before: ProviderSetting?, after: ProviderSetting?): Boolean =
        before?.id == after?.id && fingerprint(before) == fingerprint(after)

    /** No raw fingerprint leaves this registry. */
    fun matches(revision: Revision?, provider: ProviderSetting.OpenAI?): Boolean =
        revision != null && provider != null && isCurrent(revision) && capture(provider) === revision

    fun isCurrent(revision: Revision?): Boolean = synchronized(lock) {
        revision != null && connections[revision.providerId]?.revision === revision
    }

    fun update(
        revision: Revision?, modelId: String, status: NvidiaHealth,
        mode: NvidiaInferenceMode = NvidiaInferenceMode.TEXT, retryAfterMs: Long? = null,
        allowAccountRecovery: Boolean = false, httpStatus: Int? = null,
    ): Boolean = synchronized(lock) {
        if (revision == null || connections[revision.providerId]?.revision !== revision)
            return@synchronized false
        val result = NvidiaHealthResult(status)
        mutable.update { it + ((revision.providerId to modelId) to result) }
        val id = revision.providerId
        if (status == NvidiaHealth.AUTH_ERROR || status == NvidiaHealth.RATE_LIMITED) {
            // Never try the same denied account against every model. A later
            // explicitly successful capability probe restores only its own mode.
            capabilities.keys.removeAll { it.first == id }
            val delay = if (status == NvidiaHealth.AUTH_ERROR) 0L else maxOf(60_000L, retryAfterMs ?: 0L)
            val now = Clock.System.now().toEpochMilliseconds()
            val until = if (Long.MAX_VALUE - now < delay) Long.MAX_VALUE else now + delay
            val retryAt = maxOf(until, accountBlocks[id]?.retryAt ?: 0L)
            accountBlocks[id] = AccountBlock(status, httpStatus ?: if (status == NvidiaHealth.AUTH_ERROR) 403 else 429, retryAt)
        } else {
            val block = accountBlocks[id]
            // A concurrent request may succeed after the account has been blocked.
            // During cooldown it must not restore routing authorization.
            if (block == null || allowAccountRecovery && result.checkedAt >= block.retryAt && status == NvidiaHealth.WORKING) {
                if (status == NvidiaHealth.WORKING) accountBlocks.remove(id)
                capabilities[Triple(id, modelId.trim().lowercase(), mode)] = result
            }
        }
        mutableCapabilityResults.value = capabilities.toMap()
        true
    }

    /** Verify the exact model and modality for this connection, not a catalog listing. */
    fun capabilityStatus(revision: Revision?, modelId: String, mode: NvidiaInferenceMode): NvidiaHealth? = synchronized(lock) {
        if (revision == null || !isCurrent(revision)) return@synchronized null
        if (accountBlocks[revision.providerId] != null) return@synchronized null
        val result = capabilities[Triple(revision.providerId, modelId.trim().lowercase(), mode)] ?: return@synchronized null
        val age = Clock.System.now().toEpochMilliseconds() - result.checkedAt
        // Successful evidence is process-local and valid for up to one day; failed
        // modes stay disabled until a real test succeeds (never just a timer).
        result.status.takeIf { age in 0L..86_400_000L }
    }

    /** Suppress repeated automatic probing of an already failed model/mode. Account
     * denial/limit is never cleared by a chat turn, even after the retry timer. */
    internal fun automaticProbeAllowed(revision: Revision?, modelId: String, mode: NvidiaInferenceMode): Boolean =
        synchronized(lock) {
            if (revision == null || !isCurrent(revision) || accountBlocks.containsKey(revision.providerId))
                return@synchronized false
            val result = capabilities[Triple(revision.providerId, modelId.trim().lowercase(), mode)]
                ?: return@synchronized true
            val age = Clock.System.now().toEpochMilliseconds() - result.checkedAt
            val cooldown = when (result.status) {
                NvidiaHealth.WORKING -> 86_400_000L
                NvidiaHealth.TIMEOUT, NvidiaHealth.INCONCLUSIVE -> 60_000L
                else -> 300_000L
            }
            age >= cooldown
        }

    fun probeRetryAllowed(revision: Revision?): Boolean = synchronized(lock) {
        if (revision == null || !isCurrent(revision)) return@synchronized false
        val block = accountBlocks[revision.providerId] ?: return@synchronized true
        Clock.System.now().toEpochMilliseconds() >= block.retryAt
    }

    /** Auto never silently crosses an account stop. Explicit owner health checks may
     * revalidate after the recorded cooldown (or after replacing an invalid key). */
    internal fun accountStop(revision: Revision?): Int? = synchronized(lock) {
        if (revision == null || !isCurrent(revision)) null else accountBlocks[revision.providerId]?.httpStatus
    }

    fun status(providerId: Uuid, modelId: String): NvidiaHealth? {
        val result = mutable.value[providerId to modelId] ?: return null
        return result.status.takeIf { Clock.System.now().toEpochMilliseconds() - result.checkedAt < 5 * 60_000 }
    }

    /** A stale caller must not use the replacement connection's routing evidence. */
    fun status(revision: Revision?, modelId: String): NvidiaHealth? = synchronized(lock) {
        if (revision == null || !isCurrent(revision)) null else status(revision.providerId, modelId)
    }
}
