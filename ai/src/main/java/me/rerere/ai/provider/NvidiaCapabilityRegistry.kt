package me.rerere.ai.provider

/** These are provider request capabilities, not interchangeable chat models. */
enum class NvidiaCapability {
    CHAT_TEXT, CHAT_VISION, CHAT_OMNI, DECISION, DOCUMENT_PARSE, EMBEDDING, RERANK, MODERATION,
}

enum class NvidiaInputMedia { TEXT, IMAGE, VIDEO, AUDIO }

/** Snapshot of the official public catalog, NOT an account or billing entitlement. */
enum class NvidiaFreeEndpoint { ADVERTISED_TRIAL, NOT_AVAILABLE, DEPRECATED }

data class NvidiaCapabilityEntry(
    val modelId: String,
    val capability: NvidiaCapability,
    /** Reference URL only; an endpoint description never grants permission to call it. */
    val endpoint: String,
    val freeEndpoint: NvidiaFreeEndpoint,
    val inputMedia: Set<NvidiaInputMedia>,
    val apiRef: String,
    val buildPage: String,
    /** Additional schema restrictions relevant to routing and safe fallback. */
    val requestContract: String,
) {
    val ordinaryChatCandidate: Boolean
        get() = freeEndpoint == NvidiaFreeEndpoint.ADVERTISED_TRIAL &&
            capability in setOf(NvidiaCapability.CHAT_TEXT, NvidiaCapability.CHAT_VISION, NvidiaCapability.CHAT_OMNI)
}

/**
 * Single capability inventory for the 14 requested NVIDIA deployments. Catalog snapshot:
 * 2027-01-02, official model pages and API references. The existing account-scoped
 * discovery, request and health pipeline must validate ordinary chat before it is used.
 *
 * In particular, a listing or a documented endpoint is not a successful inference or
 * permission for paid/production use. Specialist adapters remain disabled until there is
 * a compatible, validated implementation and an actual applicable account success.
 */
object NvidiaCapabilityRegistry {
    private const val CHAT = "https://integrate.api.nvidia.com/v1/chat/completions"
    private const val EMBED = "https://integrate.api.nvidia.com/v1/embeddings"
    private const val REF = "https://docs.api.nvidia.com/nim/reference/"
    private const val BUILD = "https://build.nvidia.com/nvidia/"
    const val trialTermsUrl =
        "https://assets.ngc.nvidia.com/products/api-catalog/legal/NVIDIA%20API%20Trial%20Terms%20of%20Service.pdf"

    private val text = setOf(NvidiaInputMedia.TEXT)
    private val image = text + NvidiaInputMedia.IMAGE
    private val video = image + NvidiaInputMedia.VIDEO
    private val omni = video + NvidiaInputMedia.AUDIO

    private fun entry(
        id: String,
        capability: NvidiaCapability,
        endpoint: String,
        freeEndpoint: NvidiaFreeEndpoint,
        inputMedia: Set<NvidiaInputMedia>,
        ref: String,
        page: String = id,
        contract: String,
    ) = NvidiaCapabilityEntry("nvidia/$id", capability, endpoint, freeEndpoint,
        inputMedia, if (ref.startsWith("https://")) ref else REF + ref, BUILD + page, contract)

    val entries: List<NvidiaCapabilityEntry> = listOf(
        entry("nemotron-3.5-bolt-e4b", NvidiaCapability.CHAT_TEXT, CHAT,
            NvidiaFreeEndpoint.ADVERTISED_TRIAL, text, "nvidia-nemotron-3_5-bolt-e4b-infer",
            contract = "Conversation messages; text only. Use only the exact account-discovered model ID; no guessed staging alias."),
        entry("nemotron-3.5-super-vl-120b-a12b", NvidiaCapability.CHAT_VISION, CHAT,
            NvidiaFreeEndpoint.ADVERTISED_TRIAL, video, "nvidia-nemotron-3_5-super-vl-120b-a12b",
            contract = "Conversation messages with supported image/video parts; text output, not confirmed crop diagnosis."),
        entry("nemotron-3-ultra-550b-a55b", NvidiaCapability.CHAT_TEXT, CHAT,
            NvidiaFreeEndpoint.ADVERTISED_TRIAL, text, "nvidia-nemotron-3-ultra-550b-a55b",
            contract = "Text reasoning; do not forward image bytes."),
        entry("nemotron-3.5-decision-8b", NvidiaCapability.DECISION,
            "https://integrate.api.nvidia.com/v1/systemone", NvidiaFreeEndpoint.ADVERTISED_TRIAL, text,
            "https://build.nvidia.com/nvidia/nemotron-3.5-decision-8b/apireference", contract = "Structured state plus questions and criteria; not a chat message or ordinary chat fallback."),
        entry("nemotron-3.5-lightning-30b-a3b", NvidiaCapability.CHAT_TEXT, CHAT,
            NvidiaFreeEndpoint.ADVERTISED_TRIAL, text, "nvidia-nemotron-3-5-lightning-30b-a3b-infer",
            contract = "Text conversation, optional reasoning; text-only."),
        entry("nemotron-3-nano-omni-30b-a3b-reasoning", NvidiaCapability.CHAT_OMNI, CHAT,
            NvidiaFreeEndpoint.ADVERTISED_TRIAL, omni, "nvidia-nemotron-3-nano-omni-30b-a3b-reasoning-infer",
            contract = "Text/image/video/audio input and text output; select only account-verified modalities."),
        entry("nemotron-3.5-parse", NvidiaCapability.DOCUMENT_PARSE,
            "https://ai.api.nvidia.com/v1/retrieval/nvidia/nemotron-3.5-parse/parse",
            NvidiaFreeEndpoint.NOT_AVAILABLE, setOf(NvidiaInputMedia.IMAGE), "nvidia-nemotron-3_5-parse-infer",
            contract = "One rendered document page via multipart document field; explicit OCR only."),
        entry("nemotron-3.5-embed-1b", NvidiaCapability.EMBEDDING, EMBED,
            NvidiaFreeEndpoint.NOT_AVAILABLE, image, "nvidia-nemotron-3_5-embed-1b-infer", "nemotron-3_5-embed-1b",
            "JSON input and input_type; image data URLs require passage, queries are text only; native 2048 float vector."),
        entry("nemotron-3.5-embed-8b", NvidiaCapability.EMBEDDING, EMBED,
            NvidiaFreeEndpoint.NOT_AVAILABLE, image, "nvidia-nemotron-3_5-embed-8b-infer", "nemotron-3_5-embed-8b",
            "Separate vector index; image data URLs require passage, queries are text only; no verified image-to-image crop retrieval."),
        entry("nemotron-3.5-rerank-1b", NvidiaCapability.RERANK,
            "https://ai.api.nvidia.com/v1/retrieval/nvidia/nemotron-3.5-rerank-1b/reranking",
            NvidiaFreeEndpoint.NOT_AVAILABLE, image, "https://build.nvidia.com/nvidia/nemotron-3_5-rerank-1b/apireference", "nemotron-3_5-rerank-1b",
            "Text query and list of candidate passages; rank document-image or text passages, not a diagnosis."),
        entry("nemotron-3.5-rerank-8b", NvidiaCapability.RERANK,
            "https://ai.api.nvidia.com/v1/retrieval/nvidia/nemotron-3.5-rerank-8b/reranking",
            NvidiaFreeEndpoint.NOT_AVAILABLE, image, "nvidia-nemotron-3_5-rerank-8b-infer", "nemotron-3_5-rerank-8b",
            "Text query and candidate passages; use relevance scores only."),
        entry("nemotron-3.5-content-safety", NvidiaCapability.MODERATION, CHAT,
            NvidiaFreeEndpoint.DEPRECATED, image, "nvidia-nemotron-3-5-content-safety",
            contract = "Moderation labels (not an answer); hosted service deprecated."),
        entry("llama-3.1-nemotron-safety-guard-8b-v3", NvidiaCapability.MODERATION, CHAT,
            NvidiaFreeEndpoint.ADVERTISED_TRIAL, text, "nvidia-llama-3_1-nemotron-safety-guard-8b-v3-infer",
            "llama-3_1-nemotron-safety-guard-8b-v3",
            "Role-aware text prompt/response moderation; parse and validate labels, never display as farmer advice."),
        entry("nemotron-3-embed-1b", NvidiaCapability.EMBEDDING, EMBED,
            NvidiaFreeEndpoint.DEPRECATED, text, "nvidia-nemotron-3-embed-1b-infer",
            contract = "Legacy text-only embedding; deprecated hosted endpoint, disabled until separately verified."),
    )

    private val byId = entries.associateBy { it.modelId }
    val automaticChatIds: Set<String> = entries.filter { it.ordinaryChatCandidate }.map { it.modelId }.toSet()

    /** Match the canonical request selector, not an arbitrary model slug. */
    fun find(modelId: String): NvidiaCapabilityEntry? = byId[modelId.trim().lowercase()]

    /** Block known aliases of specialist models too; this classification does not enable aliases. */
    fun isSpecialist(modelId: String): Boolean {
        val selector = modelId.trim().lowercase()
        val entry = find(selector) ?: find(selector.removePrefix("stg/"))
        return entry != null && entry.capability !in setOf(
            NvidiaCapability.CHAT_TEXT, NvidiaCapability.CHAT_VISION, NvidiaCapability.CHAT_OMNI)
    }
}
