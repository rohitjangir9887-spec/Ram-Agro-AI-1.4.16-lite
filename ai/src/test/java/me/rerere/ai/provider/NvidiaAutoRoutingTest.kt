package me.rerere.ai.provider

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import me.rerere.ai.util.stopsAtNvidiaAccountLimit
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.Tool
import kotlinx.serialization.json.JsonNull
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource

class NvidiaAutoRoutingTest {
    private val automatic = nvidiaAutoModel()
    private val text = Model(modelId = "nvidia/nemotron-3.5-lightning-30b-a3b")
    private val omni = Model(modelId = "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning", inputModalities = listOf(Modality.TEXT, Modality.IMAGE))
    private val kimi = Model(modelId = "nvidia/nemotron-3.5-super-vl-120b-a12b", inputModalities = listOf(Modality.TEXT, Modality.IMAGE))
    private val vision = Model(modelId = "vision-test", inputModalities = listOf(Modality.TEXT, Modality.IMAGE))
    private val embedding = Model(modelId = "embedding-test", type = ModelType.EMBEDDING)
    private val provider = ProviderSetting.OpenAI(
        baseUrl = "https://integrate.api.nvidia.com/v1",
        models = listOf(automatic, text, omni, kimi, vision, embedding),
    )
    private val params = TextGenerationParams(model = automatic)
    private fun verify(p: ProviderSetting.OpenAI, vararg models: Model, mode: NvidiaInferenceMode = NvidiaInferenceMode.TEXT) {
        val rev = NvidiaModelHealth.capture(p)
        models.forEach { NvidiaModelHealth.update(rev, it.modelId, NvidiaHealth.WORKING, mode) }
    }
    init { verify(provider, text, omni, kimi, vision); verify(provider, omni, kimi, vision, mode = NvidiaInferenceMode.IMAGE) }

    @Test
    fun providerTimeoutHealthMatchesAttemptHistory() {
        for (failure in listOf(java.net.SocketTimeoutException("fixture"), me.rerere.ai.util.KeyRequestException(504, "HTTP 504"))) {
            assertEquals(NvidiaHealth.TIMEOUT, nvidiaHealthFor(failure))
            assertEquals(NvidiaAttemptError.TIMEOUT, nvidiaAttemptError(failure))
        }
        assertEquals(NvidiaHealth.AUTH_ERROR, nvidiaHealthFor(me.rerere.ai.util.KeyRequestException(403, "HTTP 403")))
    }

    @Test
    fun automaticVisionDoesNotAdvertiseAnImageGenerationEndpoint() {
        val mislabeled = omni.copy(outputModalities = listOf(Modality.TEXT, Modality.IMAGE))
        val configured = provider.copy(models = listOf(mislabeled))
        assertTrue(nvidiaCandidates(configured, listOf(UIMessage.user("Generate an image")),
            params.copy(model = automatic.copy(outputModalities = listOf(Modality.TEXT, Modality.IMAGE)))).isEmpty())
    }

    @Test
    fun cosmosHostedMediaGeneratorNeverBecomesAnAutoChatOrHealthProbeCandidate() {
        val cosmos = Model(modelId = "nvidia/cosmos3-nano")
        assertFalse(cosmos.isNvidiaTextCandidate())
        assertFalse(cosmos.copy(modelId = " NVIDIA/COSMOS3-NANO ").isNvidiaTextCandidate())
        assertTrue(omni.isNvidiaTextCandidate())
        val configured = provider.copy(models = provider.models + cosmos)
        val candidates = nvidiaCandidates(configured, listOf(UIMessage.user("Hello")), params,
            discovered = listOf(cosmos))
        assertFalse(candidates.contains(cosmos))
        assertTrue(candidates.contains(omni))
    }

    @Test
    fun dedicatedOcrAndDocumentParsingAreNotOrdinaryChatEndpoints() {
        val specialistIds = listOf("nvidia/nemotron-ocr-v1", "nvidia/nemotron-ocr-v2", "nvidia/nemotron-3.5-parse", "nvidia/nemoretriever-ocr-v1")
        val specialists = specialistIds.map { Model(modelId = it, inputModalities = listOf(Modality.IMAGE)) }
        assertTrue(specialists.all { !it.isNvidiaTextCandidate() })
        assertTrue(omni.isNvidiaTextCandidate())
        val configured = provider.copy(models = provider.models + specialists)
        val candidates = nvidiaCandidates(configured, listOf(UIMessage.user("Read visible crop label")), params, discovered = specialists)
        assertTrue(candidates.none { it.modelId in specialistIds })
    }

    @Test
    fun nvidiaAccountLimitsDoNotRotateKeysOrModels() = runBlocking {
        listOf(401, 402, 403, 429).forEach { assertTrue(provider.stopsAtNvidiaAccountLimit(it)) }
        assertFalse(provider.stopsAtNvidiaAccountLimit(503))
        assertFalse(provider.copy(baseUrl = "https://example.com/v1").stopsAtNvidiaAccountLimit(429))
        val attempted = mutableListOf<String>()
        val result = runCatching {
            raceNvidiaModels<String>(listOf(omni, kimi), parallelism = 1) { m ->
                attempted.add(m.modelId)
                throw me.rerere.ai.util.KeyRequestException(429, "HTTP 429")
            }
        }
        assertEquals(listOf(omni.modelId), attempted)
        assertEquals(429, (result.exceptionOrNull() as me.rerere.ai.util.KeyRequestException).statusCode)
    }

    @Test
    fun prefersNemotronAndNeverSendsVirtualOrEmbeddingModel() {
        val candidates = nvidiaCandidates(provider, listOf(UIMessage.user("Hello")), params)
        assertEquals(text, candidates.first())
        assertFalse(candidates.contains(automatic))
        assertFalse(candidates.contains(embedding))
        assertTrue(provider.isNvidiaNim())
        assertFalse(provider.copy(baseUrl = "https://integrate.api.nvidia.com.example.org/v1").isNvidiaNim())
    }

    @Test
    fun photoAndVideoOnlyUseCompatibleModels() {
        val photo = UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Image("test")))
        val video = UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Video("test")))
        assertEquals(listOf(kimi, omni), nvidiaCandidates(provider, listOf(photo), params))
        assertTrue(nvidiaCandidates(provider, listOf(video), params).isEmpty())
        verify(provider, omni, kimi, mode = NvidiaInferenceMode.VIDEO)
        assertEquals(listOf(omni, kimi), nvidiaCandidates(provider, listOf(video), params))
    }

    @Test
    fun failedModelFallsBackAndCancellationIsNotFailure() = runBlocking {
        val failed = mutableListOf<String>()
        val answer = raceNvidiaModels(listOf(omni, text, kimi), parallelism = 2,
            onFailure = { model, _ -> failed.add(model.modelId) },
        ) { model ->
            if (model != kimi) error("Unavailable")
            "OK"
        }
        assertEquals("OK", answer)
        assertEquals(setOf(omni.modelId, text.modelId), failed.toSet())
        val winner = raceNvidiaModels(listOf(omni, text), onFailure = { _, _ -> error("Cancelled model marked failed") }) {
            if (it == omni) delay(1000)
            it.modelId
        }
        assertEquals(text.modelId, winner)
    }

    @Test
    fun phoneAgentPrefersVisionAndRequiresTools() {
        val textTools = text.copy(abilities = listOf(ModelAbility.TOOL))
        val visionTools = kimi.copy(abilities = listOf(ModelAbility.TOOL))
        val phoneProvider = provider.copy(models = listOf(textTools, visionTools, omni.copy(abilities = emptyList())))
        verify(phoneProvider, textTools, visionTools, mode = NvidiaInferenceMode.TOOL)
        val tool = Tool(name = "phone_use", description = "Phone control", execute = { JsonNull })
        val candidates = nvidiaCandidates(phoneProvider, listOf(UIMessage.user("Open settings")), params.copy(tools = listOf(tool)))
        assertEquals(listOf(visionTools, textTools), candidates)
    }

    @Test
    fun healthCheckFailureMovesModelDown() {
        NvidiaModelHealth.update(NvidiaModelHealth.capture(provider), omni.modelId, NvidiaHealth.UNAVAILABLE)
        NvidiaModelHealth.update(NvidiaModelHealth.capture(provider), text.modelId, NvidiaHealth.WORKING)
        assertEquals(text, nvidiaCandidates(provider, listOf(UIMessage.user("Hi")), params).first())
    }

    @Test fun quickPlainTextPrefersLightweightOnlyAmongEqualHealth() {
        val large = Model(modelId = "nvidia/nemotron-3-ultra-550b-a55b")
        val light = text
        val p = provider.copy(id = kotlin.uuid.Uuid.random(), models = listOf(large, light))
        val rev = NvidiaModelHealth.capture(p)
        assertTrue(nvidiaCandidates(p, listOf(UIMessage.user("Hi")), params).isEmpty())
        NvidiaModelHealth.update(rev, large.modelId, NvidiaHealth.WORKING)
        assertEquals(large, nvidiaCandidates(p, listOf(UIMessage.user("Hi")), params).first())
        NvidiaModelHealth.update(rev, light.modelId, NvidiaHealth.WORKING)
        assertEquals(light, nvidiaCandidates(p, listOf(UIMessage.user("Hi")), params).first())
        assertEquals(large, nvidiaCandidates(p, listOf(UIMessage.user("Debug this Kotlin code")), params).first())
        assertEquals(large, nvidiaCandidates(p, listOf(UIMessage.user("x".repeat(300))), params).first())
        NvidiaModelHealth.update(rev, light.modelId, NvidiaHealth.UNAVAILABLE)
        assertEquals(listOf(large), nvidiaCandidates(p, listOf(UIMessage.user("Hi")), params))
    }
    @Test fun advertisedBoltIsFastTextFallbackButNeverInventedOrSentPhotos() {
        val bolt = Model(modelId = "nvidia/nemotron-3.5-bolt-e4b")
        val ultra = Model(modelId = "nvidia/nemotron-3-ultra-550b-a55b")
        val p = provider.copy(id = kotlin.uuid.Uuid.random(), models = listOf(ultra, bolt))
        verify(p, ultra, bolt)
        assertEquals(bolt, nvidiaCandidates(p, listOf(UIMessage.user("Hi")), params).first())
        val photo = UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Image("test")))
        assertTrue(nvidiaCandidates(p, listOf(photo), params).isEmpty())
        assertEquals(listOf(ultra), nvidiaCandidates(p.copy(models = listOf(ultra)),
            listOf(UIMessage.user("Hi")), params, discovered = emptyList()))
    }

    @Test
    fun visualPhotoPrefersSuperVlAndOcrExplicitlyPrefersNanoOmni() {
        val big = omni.copy(modelId = "nvidia/nemotron-3.5-super-vl-120b-a12b")
        val photo = UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Image("test")))
        val ranked = nvidiaCandidates(provider.copy(models = listOf(text, big, omni)), listOf(photo), params)
        assertEquals(listOf(big, omni), ranked)
        val ocr = photo.copy(parts = listOf(UIMessagePart.Text("OCR this label")) + photo.parts)
        assertEquals(listOf(omni, big), nvidiaCandidates(provider.copy(models = listOf(text, big, omni)), listOf(ocr), params))
    }

    @Test
    fun nonStreamingBudgetAndUniqueAttempts() = runBlocking {
        val attempted = mutableListOf<String>()
        val error = runCatching {
            raceNvidiaModels<String>(listOf(omni, omni, kimi, text), parallelism = 1,
                attemptMs = 100, totalMs = 150) {
                attempted.add(it.modelId)
                delay(500)
                "late"
            }
        }.exceptionOrNull()
        assertTrue(error is NvidiaStreamTimeout)
        assertEquals(listOf(omni.modelId, kimi.modelId), attempted)
    }

    @Test fun nonStreamingUsesTheDiscoveryDeadlineWithoutStartingExpiredCandidates() = runBlocking {
        val clock = TestTimeSource()
        val deadline = NvidiaRequestDeadline(1000L, clock)
        clock += 700.milliseconds
        val attempted = mutableListOf<String>()
        val failure = runCatching {
            raceNvidiaModels<String>(listOf(omni, kimi), parallelism = 1, deadline = deadline) {
                attempted.add(it.modelId)
                clock += 300.milliseconds
                error("temporary model error")
            }
        }.exceptionOrNull()
        assertTrue(failure is NvidiaStreamTimeout)
        assertEquals(listOf(omni.modelId), attempted)

        attempted.clear()
        val exhausted = runCatching {
            raceNvidiaModels(listOf(omni, kimi), parallelism = 1, deadline = deadline) {
                attempted.add(it.modelId)
                "should not send"
            }
        }.exceptionOrNull()
        assertTrue(exhausted is NvidiaStreamTimeout)
        assertTrue(attempted.isEmpty())
    }

    @Test fun inconclusiveAndUnavailablePublicCatalogModelsMoveBelowUntriedAlternative() {
        val qwen = Model(modelId = "qwen/qwen4-35b-a3b")
        val rapid = text
        val p = provider.copy(id = kotlin.uuid.Uuid.random(), models = listOf(omni, qwen, rapid))
        val rev = NvidiaModelHealth.capture(p)
        NvidiaModelHealth.update(rev, omni.modelId, NvidiaHealth.INCONCLUSIVE)
        verify(p, rapid)
        assertEquals(rapid, nvidiaCandidates(p, listOf(UIMessage.user("Hi")), params).first())
        assertTrue("nvidia/nemotron-3.5-super-vl-120b-a12b".supportsNvidiaVideo())
        assertTrue("minimaxai/minimax-m3.1-flash".supportsNvidiaVideo())
    }

    @Test fun implicitPhotoHasVisibleLocalizedPromptAndTypedQuestionIsUntouched() {
        val photo = UIMessagePart.Image("file:///fixture/photo.jpg")
        val blank = listOf(UIMessagePart.Text(" "), photo)
        assertEquals(listOf(UIMessagePart.Text("Analyze this image"), photo), nvidiaImplicitImageComposerParts(blank, false))
        assertEquals(listOf(UIMessagePart.Text("इस तस्वीर की जाँच करो"), photo), nvidiaImplicitImageComposerParts(blank, true))
        val typed = listOf(UIMessagePart.Text("What disease is this?"), photo)
        assertFalse(isNvidiaImplicitImageTurn(typed))
        assertEquals(typed, nvidiaImplicitImageComposerParts(typed, false))
        val request = UIMessage(role = MessageRole.USER, parts = blank)
        val previous = UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Image("file:///private/old.jpg")))
        val normalized = nvidiaAutoRequestMessages(listOf(previous, request))
        assertEquals(1, normalized.size)
        assertEquals(listOf(photo), normalized.single().parts.filterIsInstance<UIMessagePart.Image>())
        assertTrue(normalized.single().parts.filterIsInstance<UIMessagePart.Text>().single().text.contains("Do not transcribe"))
        assertEquals(blank, request.parts)
    }

    @Test
    fun fallbackNeverExceedsFiveAttemptsOnTransientFailures() = runBlocking {
        val models = (1..7).map { Model(modelId = "vendor$it/model-$it") }
        val attempted = mutableListOf<String>()
        val failure = runCatching { raceNvidiaModels(models, parallelism = 1, attemptMs = 2000, totalMs = 10_000) { model ->
            attempted.add(model.modelId)
            if (model.modelId != "vendor6/model-6") {
                throw me.rerere.ai.util.KeyRequestException(503, "HTTP 503 temporary")
            }
            "OK-6"
        } }.exceptionOrNull()
        assertTrue(failure is me.rerere.ai.util.KeyRequestException)
        assertEquals(5, attempted.size)
        assertEquals("vendor5/model-5", attempted.last())
    }

    @Test fun unrelatedTextAfterMediaUsesTextHistoryButVisualFollowupsRetainActualBytes() {
        val photo = UIMessagePart.Image("file:///fixture/previous.jpg")
        val earlier = UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text("Wheat field"), photo))
        val answer = UIMessage.assistant("The image shows a wheat field.")
        val request = UIMessage.user("Explain nitrogen deficiency in wheat")
        val normalized = nvidiaAutoRequestMessages(listOf(earlier, answer, request))
        assertFalse(normalized.flatMap { it.parts }.any { it is UIMessagePart.Image })
        assertTrue(normalized.first().parts.filterIsInstance<UIMessagePart.Text>().any { it.text == "Wheat field" })
        assertSame(answer, normalized[1])
        assertSame(request, normalized.last())
        assertTrue(earlier.parts.contains(photo))
        listOf("What is crop rotation?", "What is today's weather?", "weather?", "मौसम?", "मंडी भाव", "मौसम और बारिश बताओ", "Tell me more about wheat sowing").forEach { text ->
            val messages = listOf(earlier, answer, UIMessage.user(text))
            assertFalse(text, nvidiaAutoRequestMessages(messages).flatMap { it.parts }.any { it is UIMessagePart.Image })
        }
        val explicit = listOf("what plant is in this photo", "describe the earlier picture", "इस तस्वीर की पहचान करो",
            "iska rang kya hai", "What is it?", "1:1 me", "tell me more")
        explicit.forEach { text ->
            val messages = listOf(earlier, answer, UIMessage.user(text))
            assertEquals(text, messages, nvidiaAutoRequestMessages(messages))
        }
        val greeting = nvidiaAutoRequestMessages(listOf(earlier, answer, UIMessage.user("hi")))
        assertEquals(1, greeting.size)
        assertFalse(greeting.flatMap { it.parts }.any { it is UIMessagePart.Image })
    }

    @Test fun oldAccountTextProbeNeverEnablesImageOrUnlistedModel() {
        val p = provider.copy(id = kotlin.uuid.Uuid.random())
        verify(p, omni, vision)
        val photo = UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Image("fixture")))
        assertTrue(nvidiaCandidates(p, listOf(photo), params).isEmpty())
        verify(p, omni, vision, mode = NvidiaInferenceMode.IMAGE)
        assertEquals(listOf(omni), nvidiaCandidates(p, listOf(photo), params))
        val rev = NvidiaModelHealth.capture(p)
        NvidiaModelHealth.update(rev, omni.modelId, NvidiaHealth.RATE_LIMITED, NvidiaInferenceMode.IMAGE, retryAfterMs = 120_000)
        assertTrue(nvidiaCandidates(p, listOf(photo), params).isEmpty())
        assertTrue(nvidiaCandidates(p, listOf(UIMessage.user("Hello")), params).isEmpty())
        assertFalse(NvidiaModelHealth.probeRetryAllowed(rev))
    }

    @Test fun specialistSafetyDecisionEmbedAndParseCannotBecomeChat() {
        listOf("nvidia/nemotron-3.5-content-safety", "nvidia/nemotron-3.5-decision-8b",
            "nvidia/nemotron-3.5-embed-1b", "nvidia/nemotron-3.5-rerank-8b",
            "nvidia/nemotron-3.5-parse", "nvidia/llama-3.1-nemotron-safety-guard-8b-v3")
            .forEach { assertFalse(Model(modelId = it).isNvidiaTextCandidate()) }
    }

}
