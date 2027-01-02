package me.rerere.ai.provider

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.provider.providers.OpenAIProvider
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.handleMessageChunk
import me.rerere.ai.util.KeyRequestException
import me.rerere.common.platform.PlatformHttpClient
import me.rerere.common.platform.PlatformHttpRequest
import me.rerere.common.platform.PlatformHttpResponse
import me.rerere.common.platform.PlatformMediaEncoder
import me.rerere.common.platform.PlatformJwtSigner
import me.rerere.common.platform.PlatformServerEvent
import org.junit.Assert.*
import org.junit.Test

class NvidiaHostedEndpointTest {
    private val base = "https://integrate.api.nvidia.com/v1"
    private val messages = listOf(UIMessage.user("Hello"))
    private val media = object : PlatformMediaEncoder {
        override fun encodeImage(url: String, withPrefix: Boolean) = Result.success(url)
        override fun encodeVideo(url: String, withPrefix: Boolean) = Result.success(url)
        override fun encodeAudio(url: String, withPrefix: Boolean) = Result.success(url)
    }

    @Test fun liteProviderManagerRejectsLegacyAndSpoofedEndpointsWithoutNetwork() {
        val http = RecordingClient()
        val signer = object : PlatformJwtSigner {
            override fun signRs256(data: ByteArray, pkcs8PrivateKeyPem: String): ByteArray = error("Unexpected signature")
        }
        val manager = ProviderManager(http, media, signer, nvidiaOnly = true)
        assertTrue(manager.getProviderByType(ProviderSetting.OpenAI(baseUrl = base)) is OpenAIProvider)
        for (setting in listOf(
            ProviderSetting.OpenAI(), ProviderSetting.OpenAI(baseUrl = base, enabled = false),
            ProviderSetting.OpenAI(baseUrl = "https://integrate.api.nvidia.com.evil.invalid/v1"),
            ProviderSetting.OpenAI(baseUrl = base, subscriptionAccount = SubscriptionAccountType.CHATGPT),
            ProviderSetting.Google(), ProviderSetting.Claude(), ProviderSetting.LiteRtLocal()
        )) {
            assertTrue(runCatching { manager.getProviderByType(setting) }.isFailure)
        }
        assertTrue(http.requests.isEmpty())
    }

    @Test fun normalizesKnownHostedUrlOnly() {
        for (input in listOf(
            "integrate.api.nvidia.com", "https://integrate.api.nvidia.com/",
            "$base/", "$base/chat/completions", "$base/v1/models",
            "http://integrate.api.nvidia.com/v1/responses",
            " HTTPS://INTEGRATE.API.NVIDIA.COM:443/v1/ "
        )) {
            val p = ProviderSetting.OpenAI(baseUrl = input,
                chatCompletionsPath = "/v1/chat/completions", useResponseApi = true)
            assertEquals("$base/models", p.openAiModelsUrl())
            assertEquals("$base/chat/completions", p.openAiChatCompletionsUrl())
            assertFalse(p.openAiUsesResponsesForText())
        }
        for (foreign in listOf("https://integrate.api.nvidia.com.evil.com/v1",
            "https://integrate.api.nvidia.com:9999/v1",
            "https://proxy.example.com/compat", "https://user@integrate.api.nvidia.com/v1")) {
            val p = ProviderSetting.OpenAI(baseUrl = foreign,
                chatCompletionsPath = "/chat", useResponseApi = true)
            assertNull(p.nvidiaHostedBaseUrl())
            assertEquals("$foreign/chat", p.openAiChatCompletionsUrl())
            assertTrue(p.openAiUsesResponsesForText())
        }
    }

    @Test fun serverSpellingRetainsPreferredSavedNameButFreshModalitiesAndDropsStaleIds() {
        val saved = Model(modelId = "NVIDIA/Model", displayName = "My configured vision model",
            inputModalities = listOf(Modality.TEXT, Modality.IMAGE))
        val p = ProviderSetting.OpenAI(baseUrl = base,
            models = listOf(nvidiaAutoModel(), saved, Model(modelId = "obsolete/model")),
            nvidiaAutoCandidates = listOf(Model(modelId = "nvidia/model", displayName = "Generic")))
        val current = p.withCurrentNvidiaModels(listOf(Model(modelId = "nvidia/model"), nvidiaAutoModel()))
        assertEquals(1, current.models.size)
        assertEquals("nvidia/model", current.models.single().modelId)
        assertEquals(saved.displayName, current.models.single().displayName)
        assertFalse(Modality.IMAGE in current.models.single().inputModalities)
        assertFalse(p.copy(baseUrl = "https://integrate.api.nvidia.com:9999/v1").isNvidiaNim())
    }

    private class RecordingClient(
        private val listingCode: Int = 200,
        private val inferenceCode: Int = 200,
    ) : PlatformHttpClient {
        val requests = mutableListOf<PlatformHttpRequest>()
        override suspend fun execute(request: PlatformHttpRequest): PlatformHttpResponse {
            synchronized(requests) { requests.add(request) }
            val listing = request.method == "GET"
            return PlatformHttpResponse(
                statusCode = if (listing) listingCode else inferenceCode,
                headers = emptyMap(),
                body = if (listing) """{"data":[{"id":"nvidia/nemotron-3.5-bolt-e4b"}]}""".encodeToByteArray()
                    else """{"id":"test","model":"nvidia/nemotron-3.5-bolt-e4b","choices":[{"message":{"role":"assistant","content":"OK"},"finish_reason":"stop","index":0}],"usage":{}}""".encodeToByteArray()
            )
        }
        override fun streamEvents(request: PlatformHttpRequest): Flow<PlatformServerEvent> {
            synchronized(requests) { requests.add(request) }
            return emptyFlow()
        }
    }

    private fun provider() = ProviderSetting.OpenAI(
        baseUrl = "$base/chat/completions",
        apiKey = "dummy-only",
        useResponseApi = true,
        chatCompletionsPath = "/v1/chat/completions",
        models = listOf(nvidiaAutoModel(), Model(modelId = "retired/old-model")),
    )

    /** These mock-transport tests represent a previous successful owner probe. */
    private fun verified(p: ProviderSetting.OpenAI = provider()): ProviderSetting.OpenAI {
        val rev = NvidiaModelHealth.capture(p)
        NvidiaCapabilityRegistry.automaticChatIds.forEach { id ->
            listOf(NvidiaInferenceMode.TEXT, NvidiaInferenceMode.IMAGE, NvidiaInferenceMode.TOOL).forEach { mode ->
                NvidiaModelHealth.update(rev, id, NvidiaHealth.WORKING, mode)
            }
        }
        return p
    }

    @Test fun keyOnlyCatalogUsesSingleCanonicalGetWithOneBearerFromAnExistingPoolEntry() = runBlocking {
        val http = RecordingClient()
        val p = provider().copy(apiKey = "", models = emptyList(),
            apiKeyPool = listOf(ApiKeyEntry(name = "Test", key = "  Authorization: Bearer fixture-only  ")))
        val found = OpenAIProvider(http, media).listModels(p)
        assertEquals(listOf("nvidia/nemotron-3.5-bolt-e4b"), found.map { it.modelId })
        val request = http.requests.single()
        assertEquals("GET", request.method)
        assertEquals("$base/models", request.url)
        assertEquals("Bearer fixture-only", request.headers["Authorization"])
        assertNull(request.body)
    }

    @Test fun manuallySelectedChatAddsOnlyOneBearerToLegacyNvidiaCredential() = runBlocking {
        val http = RecordingClient()
        OpenAIProvider(http, media).generateText(provider().copy(apiKey = "Bearer fixture-only"),
            messages, TextGenerationParams(model = Model(modelId = "nvidia/nemotron-3.5-bolt-e4b")))
        val request = http.requests.single()
        assertEquals("POST", request.method)
        assertEquals("$base/chat/completions", request.url)
        assertEquals("Bearer fixture-only", request.headers["Authorization"])
    }

    @Test fun malformedPoolEntryIsRejectedBeforeTransportAndWithoutEchoingInput() = runBlocking {
        val http = RecordingClient()
        val p = provider().copy(apiKey = "", apiKeyPool = listOf(
            ApiKeyEntry(name = "Test", key = "fixture-only\r\nX-Other: header"),
        ))
        val err = runCatching { OpenAIProvider(http, media).listModels(p) }.exceptionOrNull()
        assertTrue(err is NvidiaKeyInputException)
        assertFalse(err!!.message.orEmpty().contains("fixture-only"))
        assertTrue(http.requests.isEmpty())
    }

    @Test fun hostedBalanceNeverRequestsAnotherOriginAndPreservesSameOriginConfiguration() = runBlocking {
        val seen = mutableListOf<PlatformHttpRequest>()
        val http = object : PlatformHttpClient {
            override suspend fun execute(request: PlatformHttpRequest): PlatformHttpResponse {
                seen += request
                return PlatformHttpResponse(200, emptyMap(), """{"balance":"7"}""".encodeToByteArray())
            }
            override fun streamEvents(request: PlatformHttpRequest): Flow<PlatformServerEvent> = emptyFlow()
        }
        val api = OpenAIProvider(http, media)
        val p = provider().copy(apiKey = "Authorization: Bearer fixture-only",
            balanceOption = BalanceOption(enabled = true, apiPath = "https://other.example/credits",
                resultPath = "balance"))
        val err = runCatching { api.getBalance(p) }.exceptionOrNull()
        assertTrue(err is IllegalArgumentException)
        assertTrue(seen.isEmpty())
        assertEquals("7.00", api.getBalance(p.copy(balanceOption = p.balanceOption.copy(apiPath = "/credits"))))
        val sent = seen.single()
        assertEquals("$base/credits", sent.url)
        assertEquals("Bearer fixture-only", sent.headers["Authorization"])
    }

    @Test fun autoDiscardsLegacyCustomMessagesAndHeadersWithoutMutatingSavedModel() = runBlocking {
        val http = RecordingClient()
        val saved = Model(
            modelId = "nvidia/nemotron-3.5-bolt-e4b",
            customHeaders = listOf(CustomHeader("X-Private", "legacy-header")),
            customBodies = listOf(
                CustomBody("messages", Json.parseToJsonElement("""[{"role":"user","content":"private-legacy-candidate"}]""")),
                CustomBody("private_field", JsonPrimitive("private-legacy-body")),
            ),
        )
        val p = verified(provider().copy(models = provider().models + saved))
        val autoParams = TextGenerationParams(model = nvidiaAutoModel(),
            customHeaders = listOf(CustomHeader("authorization", "Bearer stale-dummy"),
                CustomHeader("X-Test", "private-parent-header")),
            customBody = listOf(CustomBody("model", JsonPrimitive(NVIDIA_AUTO_MODEL_ID)),
                CustomBody("messages", Json.parseToJsonElement("""[{"role":"user","content":"private-legacy-parent"}]"""))))
        OpenAIProvider(http, media).generateText(p, messages, autoParams)
        assertEquals(listOf("$base/models", "$base/chat/completions"), http.requests.map { it.url })
        val post = http.requests.last()
        val raw = post.body!!.decodeToString()
        val body = Json.parseToJsonElement(raw).jsonObject
        assertEquals("nvidia/nemotron-3.5-bolt-e4b", body.getValue("model").jsonPrimitive.content)
        assertTrue(body.getValue("messages").toString().contains("Hello"))
        assertFalse(raw.contains("private-legacy-"))
        assertFalse(body.containsKey("private_field"))
        assertEquals(listOf("Bearer dummy-only"), post.headers.filterKeys {
            it.equals("Authorization", ignoreCase = true)
        }.values.toList())
        assertFalse(post.headers.keys.any { it.equals("X-Test", true) || it.equals("X-Private", true) })
        assertTrue(p.models.any { it.modelId == "retired/old-model" })
        assertEquals(saved.customBodies, p.models.single { it.modelId == saved.modelId }.customBodies)
        assertEquals(saved.customHeaders, p.models.single { it.modelId == saved.modelId }.customHeaders)
    }

    @Test fun explicitModelsUseHostedChatEndpointEvenForResponsesConfiguration() = runBlocking {
        val http = RecordingClient()
        OpenAIProvider(http, media).generateText(provider(), messages,
            TextGenerationParams(model = Model(modelId = "nvidia/nemotron-3.5-bolt-e4b")))
        assertEquals(listOf("$base/chat/completions"), http.requests.map { it.url })
        assertEquals("nvidia/nemotron-3.5-bolt-e4b", Json.parseToJsonElement(http.requests.single().body!!.decodeToString())
            .jsonObject.getValue("model").jsonPrimitive.content)
    }

    @Test fun list404IsNotConcealedAsBadModelIdAndDoesNotSpendInference() = runBlocking {
        val http = RecordingClient(listingCode = 404)
        val failure = runCatching {
            OpenAIProvider(http, media).generateText(provider(), messages,
                TextGenerationParams(model = nvidiaAutoModel()))
        }.exceptionOrNull()
        assertTrue(failure is KeyRequestException)
        assertEquals(404, (failure as KeyRequestException).statusCode)
        assertTrue(failure.message!!.contains("/v1/models"))
        assertEquals(listOf("$base/models"), http.requests.map { it.url })
    }

    @Test fun explicitModelNotFoundNamesTheActualChatEndpointAndModel() = runBlocking {
        val http = RecordingClient(inferenceCode = 404)
        val failure = runCatching {
            OpenAIProvider(http, media).generateText(provider(), messages,
                TextGenerationParams(model = Model(modelId = "retired/model")))
        }.exceptionOrNull()
        assertTrue(failure is KeyRequestException)
        assertEquals(404, (failure as KeyRequestException).statusCode)
        assertTrue(failure.message!!.contains("retired/model"))
        assertTrue(failure.message!!.contains("/v1/chat/completions"))
        assertEquals(listOf("$base/chat/completions"), http.requests.map { it.url })
    }

    @Test fun delayedOldKey404CannotRepopulateNewConnectionHealth() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val old = provider().copy(apiKey = "old-fixture-only")
        val model = Model(modelId = "retired/model")
        val http = object : PlatformHttpClient {
            override suspend fun execute(request: PlatformHttpRequest): PlatformHttpResponse {
                assertEquals("Bearer old-fixture-only", request.headers["Authorization"])
                started.complete(Unit)
                release.await()
                return PlatformHttpResponse(404, emptyMap(), "{}".encodeToByteArray())
            }
            override fun streamEvents(request: PlatformHttpRequest): Flow<PlatformServerEvent> = error("not used")
        }
        val request = async { runCatching {
            OpenAIProvider(http, media).generateText(old, messages, TextGenerationParams(model = model))
        }.exceptionOrNull() }
        val replacement = old.copy(apiKey = "new-fixture-only")
        try {
            withTimeout(2_000) { started.await() }
            NvidiaModelHealth.connectionChanged(old, replacement)
            assertNull(NvidiaModelHealth.capture(old))
            val fresh = NvidiaModelHealth.capture(replacement)
            assertTrue(NvidiaModelHealth.update(fresh, model.modelId, NvidiaHealth.WORKING))
        } finally { release.complete(Unit) }
        assertEquals(404, (withTimeout(2_000) { request.await() } as KeyRequestException).statusCode)
        assertEquals(NvidiaHealth.WORKING, NvidiaModelHealth.status(replacement.id, model.modelId))
    }

    @Test fun staleAutomaticStreamCreatedBeforeEditCannotPoisonReplacement() = runBlocking {
        val http = DeploymentFixture { 404 }
        val old = provider()
        val stream = OpenAIProvider(http, media).streamText(old, messages, TextGenerationParams(model = nvidiaAutoModel()))
        val replacement = old.copy(apiKey = "another-fixture-only")
        NvidiaModelHealth.connectionChanged(old, replacement)
        val fresh = NvidiaModelHealth.capture(replacement)
        assertTrue(NvidiaModelHealth.update(fresh, http.ultra, NvidiaHealth.WORKING))
        assertNotNull(runCatching { stream.toList() }.exceptionOrNull())
        assertEquals(NvidiaHealth.WORKING, NvidiaModelHealth.status(replacement.id, http.ultra))
        assertNull(NvidiaModelHealth.status(replacement.id, http.alternate))
    }

    @Test fun oldRevisionDirectCatalogCannotSendGetEvenAfterReturningToSameKey() = runBlocking {
        val p = provider()
        val old = checkNotNull(NvidiaModelHealth.capture(p))
        val changed = p.copy(apiKey = "another-fixture-only")
        NvidiaModelHealth.connectionChanged(p, changed)
        NvidiaModelHealth.connectionChanged(changed, p)
        val http = RecordingClient()
        val api = OpenAIProvider(http, media)
        val failure = runCatching { withContext(old) { api.listModels(p) } }.exceptionOrNull()
        assertTrue(failure is kotlinx.coroutines.CancellationException)
        assertTrue("Stale discovery must not send even a GET", http.requests.isEmpty())
        assertEquals(listOf("nvidia/nemotron-3.5-bolt-e4b"), api.listModels(p).map { it.modelId })
        assertEquals(1, http.requests.size)
    }

    @Test fun directCatalogResponseAlreadyInFlightIsDiscardedAfterKeyEdit() = runBlocking {
        val p = provider()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val http = object : PlatformHttpClient {
            override suspend fun execute(request: PlatformHttpRequest): PlatformHttpResponse {
                assertEquals("GET", request.method)
                assertEquals("Bearer dummy-only", request.headers["Authorization"])
                entered.complete(Unit)
                release.await()
                return PlatformHttpResponse(200, emptyMap(), """{"data":[{"id":"old-account/model"}]}""".encodeToByteArray())
            }
            override fun streamEvents(request: PlatformHttpRequest): Flow<PlatformServerEvent> = error("unused")
        }
        val request = async { runCatching { OpenAIProvider(http, media).listModels(p) }.exceptionOrNull() }
        val changed = p.copy(apiKey = "new-fixture-only")
        try {
            withTimeout(2_000) { entered.await() }
            NvidiaModelHealth.connectionChanged(p, changed)
        } finally { release.complete(Unit) }
        assertTrue(withTimeout(2_000) { request.await() } is kotlinx.coroutines.CancellationException)
        val freshHttp = RecordingClient()
        assertEquals(listOf("nvidia/nemotron-3.5-bolt-e4b"), OpenAIProvider(freshHttp, media).listModels(changed).map { it.modelId })
        assertEquals("Bearer new-fixture-only", freshHttp.requests.single().headers["Authorization"])
    }

    @Test fun virtualIdCannotBeSentToAThirdPartyHost() = runBlocking {
        val http = RecordingClient()
        val failure = runCatching {
            OpenAIProvider(http, media).generateText(
                provider().copy(baseUrl = "https://proxy.example.test/v1"),
                messages, TextGenerationParams(model = nvidiaAutoModel()))
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertTrue(http.requests.isEmpty())
    }

    private class DeploymentFixture(private val chatStatus: (String) -> Int) : PlatformHttpClient {
        val ultra = "nvidia/nemotron-3-ultra-550b-a55b"
        val alternate = "nvidia/nemotron-3.5-super-vl-120b-a12b"
        val posts: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())
        private fun id(request: PlatformHttpRequest): String {
            assertEquals("https://integrate.api.nvidia.com/v1/chat/completions", request.url)
            assertEquals("Bearer dummy-only", request.headers["Authorization"])
            return Json.parseToJsonElement(request.body!!.decodeToString()).jsonObject.getValue("model")
                .jsonPrimitive.content.also { posts.add(it) }
        }
        private val catalog = """{"data":[{"id":"fastino/gliner2-pii"},{"id":"$ultra"},
            {"id":"nvidia/nemotron-safety-guard-8b-v3"},
            {"id":"other/future-decision-model","supported_endpoints":["/v1/decisions","/v1/systemone"]},
            {"id":"$alternate","model_type":"vlm","supports_tools":false},
            {"id":"other/embed","supported_endpoints":["/v1/embeddings"]}]}"""
        override suspend fun execute(request: PlatformHttpRequest): PlatformHttpResponse {
            if (request.method == "GET") {
                assertEquals("https://integrate.api.nvidia.com/v1/models", request.url)
                return PlatformHttpResponse(200, emptyMap(), catalog.encodeToByteArray())
            }
            val model = id(request)
            val code = chatStatus(model)
            val body = if (code == 200) """{"id":"fixture","model":"$model","choices":[{"message":{"role":"assistant","content":"OK"},"finish_reason":"stop","index":0}]}"""
                else """{"message":"remote payload not for display"}"""
            return PlatformHttpResponse(code, emptyMap(), body.encodeToByteArray())
        }
        override fun streamEvents(request: PlatformHttpRequest): Flow<PlatformServerEvent> {
            val model = id(request)
            val code = chatStatus(model)
            return if (code != 200) flowOf(PlatformServerEvent.Failure(statusCode = code, body = "not for display"))
            else flowOf(PlatformServerEvent.Open(200),
                PlatformServerEvent.Event(data = """{"id":"fixture","model":"$model","choices":[{"index":0,"delta":{"role":"assistant","content":"OK"},"finish_reason":"stop"}]}"""),
                PlatformServerEvent.Event(data = "[DONE]"))
        }
    }

    @Test fun exactReported404InManualTestThenAutoStreamingUsesAnotherListedDeployment() = runBlocking {
        val http = DeploymentFixture { if (it == "nvidia/nemotron-3.5-super-vl-120b-a12b") 200 else 404 }
        val api = OpenAIProvider(http, media)
        val p = verified()
        val explicit = TextGenerationParams(model = Model(modelId = http.ultra))
        val error = runCatching { api.generateText(p, messages, explicit) }.exceptionOrNull()
        assertTrue(error is NvidiaDeploymentNotFound)
        assertEquals(p.id, (error as NvidiaDeploymentNotFound).providerId)
        assertFalse(error.message!!.contains("remote payload"))
        assertEquals(listOf(http.ultra), http.posts)
        assertEquals(NvidiaHealth.UNAVAILABLE, NvidiaModelHealth.status(p.id, http.ultra))
        val list = api.listModels(p)
        assertEquals(setOf(http.ultra, http.alternate, "other/embed"), list.map { it.modelId }.toSet())
        assertEquals(ModelType.EMBEDDING, list.single { it.modelId == "other/embed" }.type)
        val detected = list.single { it.modelId == http.alternate }
        assertTrue(Modality.IMAGE in detected.inputModalities)
        assertFalse(ModelAbility.TOOL in detected.abilities)
        val streamed = api.streamText(p, messages, TextGenerationParams(model = nvidiaAutoModel())).toList()
        assertTrue(streamed.any { it.hasNvidiaContent() })
        assertEquals(listOf(http.ultra, http.alternate), http.posts)
    }

    @Test fun automaticStreamingSkipsUnavailableListedUltraBeforeShowingReply() = runBlocking {
        val http = DeploymentFixture { if (it == "nvidia/nemotron-3.5-super-vl-120b-a12b") 200 else 404 }
        val api = OpenAIProvider(http, media); val p = verified()
        val output = api.streamText(p, messages, TextGenerationParams(model = nvidiaAutoModel())).toList()
        assertEquals(1, output.count { it.hasNvidiaContent() })
        assertEquals(listOf(http.ultra, http.alternate), http.posts)
        assertEquals(NvidiaHealth.WORKING, NvidiaModelHealth.status(p.id, http.alternate))
    }

    @Test fun nonStreamingAutoReturnsAnActual404WhenEveryCompatibleDeploymentFails() = runBlocking {
        val http = DeploymentFixture { 404 }
        val p = verified()
        val error = runCatching { OpenAIProvider(http, media).generateText(p, messages,
            TextGenerationParams(model = nvidiaAutoModel())) }.exceptionOrNull()
        assertTrue(error is NvidiaDeploymentNotFound)
        assertEquals(404, (error as NvidiaDeploymentNotFound).statusCode)
        assertEquals(setOf(http.ultra, http.alternate), http.posts.toSet())
        assertEquals(2, http.posts.size)
    }

    @Test fun accountDenialOrRateLimitStopsStreamingAutoWithoutTryingAnotherModel() = runBlocking {
        for (status in listOf(401, 403, 429)) {
            val http = DeploymentFixture { status }
            val err = runCatching { OpenAIProvider(http, media).streamText(verified(), messages,
                TextGenerationParams(model = nvidiaAutoModel())).toList() }.exceptionOrNull()
            assertEquals(status, (err as KeyRequestException).statusCode)
            assertFalse(err.message!!.contains("not for display"))
            assertEquals(listOf(http.ultra), http.posts)
        }
    }

    @Test fun cachedWorkingPinnedModelCannotHideANewViableDeployment() = runBlocking {
        val http = DeploymentFixture { if (it == "nvidia/nemotron-3.5-super-vl-120b-a12b") 200 else 404 }
        val p = verified(provider().copy(models = listOf(nvidiaAutoModel(), Model(modelId = http.ultra))))
        NvidiaModelHealth.update(NvidiaModelHealth.capture(p), http.ultra, NvidiaHealth.WORKING)
        val output = OpenAIProvider(http, media).streamText(p, messages,
            TextGenerationParams(model = nvidiaAutoModel())).toList()
        assertTrue(output.any { it.hasNvidiaContent() })
        assertEquals(listOf(http.ultra, http.alternate), http.posts)
    }

    @Test fun freshCapabilitiesRemoveStaleToolFlagButRetainCustomModelName() {
        val saved = Model(modelId = "nvidia/nemotron-3.5-super-vl-120b-a12b", displayName = "My Gemma")
        val p = provider().copy(models = listOf(saved))
        val fresh = saved.copy(abilities = emptyList(), inputModalities = listOf(Modality.TEXT, Modality.IMAGE))
        val merged = p.withCurrentNvidiaModels(listOf(fresh)).models.single()
        assertEquals("My Gemma", merged.displayName)
        assertFalse(ModelAbility.TOOL in merged.abilities)
        assertTrue(Modality.IMAGE in merged.inputModalities)
    }
    private enum class BreakAt { BEFORE_OUTPUT, AFTER_TEXT, AFTER_TOOL, EOF_ONLY, THROWN_IO }

    private class InterruptedFixture(private val breakAt: BreakAt) : PlatformHttpClient {
        val first = "nvidia/nemotron-3-ultra-550b-a55b"
        val second = "nvidia/nemotron-3.5-super-vl-120b-a12b"
        val posts = mutableListOf<String>()

        override suspend fun execute(request: PlatformHttpRequest): PlatformHttpResponse {
            check(request.method == "GET") { "Unexpected non-streaming inference" }
            val data = """{"data":[{"id":"$first"},{"id":"$second"}]}"""
            return PlatformHttpResponse(200, emptyMap(), data.encodeToByteArray())
        }

        override fun streamEvents(request: PlatformHttpRequest): Flow<PlatformServerEvent> = kotlinx.coroutines.flow.flow {
            val model = Json.parseToJsonElement(request.body!!.decodeToString()).jsonObject.getValue("model")
                .jsonPrimitive.content
            posts += model
            emit(PlatformServerEvent.Open(200))
            if (model == second) {
                emit(PlatformServerEvent.Event(data = """{"choices":[{"index":0,"delta":{"role":"assistant","content":"Complete"},"finish_reason":"stop"}]}"""))
                emit(PlatformServerEvent.Event(data = "[DONE]"))
                return@flow
            }
            if (breakAt == BreakAt.AFTER_TEXT || breakAt == BreakAt.EOF_ONLY || breakAt == BreakAt.THROWN_IO) {
                emit(PlatformServerEvent.Event(data = """{"choices":[{"index":0,"delta":{"role":"assistant","content":"Partial text"},"finish_reason":null}]}"""))
            }
            if (breakAt == BreakAt.AFTER_TOOL) {
                emit(PlatformServerEvent.Event(data = """{"choices":[{"index":0,"delta":{"role":"assistant","tool_calls":[{"index":0,"id":"call_1","type":"function","function":{"name":"fixture","arguments":"{"}}]},"finish_reason":null}]}"""))
            }
            if (breakAt == BreakAt.EOF_ONLY) {
                emit(PlatformServerEvent.Closed)
            } else if (breakAt == BreakAt.THROWN_IO) {
                throw java.io.IOException("transport-private-fixture")
            } else {
                emit(PlatformServerEvent.Failure(statusCode = 200, message = "Software caused connection abort",
                    body = "transport-private-fixture"))
            }
        }
    }

    @Test fun successfulHandshakeThenSocketAbortIsTransportNotHttpErrorAndAutoCanRecoverBeforeContent() = runBlocking {
        val direct = InterruptedFixture(BreakAt.BEFORE_OUTPUT)
        val directResult = runCatching {
            OpenAIProvider(direct, media).streamText(provider(), messages,
                TextGenerationParams(model = Model(modelId = direct.first))).toList()
        }.exceptionOrNull()
        assertTrue(directResult is me.rerere.ai.util.ProviderStreamInterrupted)
        assertFalse(directResult!!.message!!.contains("HTTP 200"))
        assertFalse(directResult.message!!.contains("transport-private-fixture"))
        assertEquals(listOf(direct.first), direct.posts)

        val auto = InterruptedFixture(BreakAt.BEFORE_OUTPUT)
        val p = verified()
        val recovered = OpenAIProvider(auto, media).streamText(p, messages,
            TextGenerationParams(model = nvidiaAutoModel())).toList()
        assertTrue(recovered.any { it.hasNvidiaContent() })
        assertEquals(listOf(auto.first, auto.second), auto.posts)
        assertEquals(NvidiaHealth.INCONCLUSIVE, NvidiaModelHealth.status(p.id, auto.first))
    }

    @Test fun interruptedTextToolAndPrematureEofKeepAlreadyReceivedChunksAndNeverReplay() = runBlocking {
        for (fault in listOf(BreakAt.AFTER_TEXT, BreakAt.AFTER_TOOL, BreakAt.EOF_ONLY, BreakAt.THROWN_IO)) {
            val fixture = InterruptedFixture(fault)
            val received = mutableListOf<me.rerere.ai.ui.MessageChunk>()
            val err = runCatching {
                OpenAIProvider(fixture, media).streamText(verified(), messages,
                    TextGenerationParams(model = nvidiaAutoModel())).toList(received)
            }.exceptionOrNull()
            assertTrue("Expected transport failure for $fault", err is me.rerere.ai.util.ProviderStreamInterrupted)
            assertTrue((err as me.rerere.ai.util.ProviderStreamInterrupted).hasUsableOutput)
            assertTrue(received.any { it.hasNvidiaContent() })
            assertEquals(listOf(fixture.first), fixture.posts)
            assertFalse(err.message!!.contains("transport-private-fixture"))
            assertTrue(err.message!!.contains("check whether any actions already ran"))
        }
    }


    private class CatalogFixture : PlatformHttpClient {
        val requests = java.util.Collections.synchronizedList(mutableListOf<PlatformHttpRequest>())
        var listingCode = 200
        var listing = """{"data":[{"id":"nvidia/nemotron-3.5-lightning-30b-a3b"}]}"""
        var inferenceCode = 200
        override suspend fun execute(request: PlatformHttpRequest): PlatformHttpResponse {
            requests += request
            val get = request.method == "GET"
            val code = if (get) listingCode else inferenceCode
            val body = if (get) listing else """{"id":"fixture","model":"nvidia/nemotron-3.5-lightning-30b-a3b","choices":[{"message":{"role":"assistant","content":"OK"},"finish_reason":"stop","index":0}]}"""
            return PlatformHttpResponse(code, emptyMap(), body.encodeToByteArray())
        }
        override fun streamEvents(request: PlatformHttpRequest): Flow<PlatformServerEvent> {
            requests += request
            return if (inferenceCode != 200) flowOf(PlatformServerEvent.Failure(statusCode = inferenceCode))
            else flowOf(PlatformServerEvent.Open(200),
                PlatformServerEvent.Event(data = """{"id":"fixture","model":"nvidia/nemotron-3.5-lightning-30b-a3b","choices":[{"index":0,"delta":{"role":"assistant","content":"OK"},"finish_reason":"stop"}]}"""),
                PlatformServerEvent.Event(data = "[DONE]"))
        }
        fun methods() = requests.map { it.method }
    }

    @Test fun twoAutoTurnsOneRealGetThenTtlAndKeyChangeForceDiscovery() = runBlocking {
        var clock = 10L
        val http = CatalogFixture()
        val api = OpenAIProvider(http, media, NvidiaCatalogCache(nowMs = { clock }, ttlMs = 60_000))
        val p = verified()
        val auto = TextGenerationParams(model = nvidiaAutoModel())
        api.generateText(p, messages, auto)
        api.generateText(p, messages, auto)
        assertEquals(listOf("GET", "POST", "POST"), http.methods())
        clock += 60_000
        api.generateText(p, messages, auto)
        assertEquals(listOf("GET", "POST", "POST", "GET", "POST"), http.methods())
        val updated = p.copy(apiKey = "new-fixture-only")
        NvidiaModelHealth.connectionChanged(p, updated)
        assertNotNull(runCatching { api.generateText(updated, messages, auto) }.exceptionOrNull())
        verified(updated)
        api.generateText(updated, messages, auto)
        assertEquals(listOf("GET", "POST", "POST", "GET", "POST", "GET", "POST"), http.methods())
        assertEquals(listOf("Bearer new-fixture-only", "Bearer new-fixture-only"),
            http.requests.takeLast(2).map { it.headers["Authorization"] })
    }

    @Test fun explicit404OrAccountFailureInvalidatesCacheAndNextTurnMustReallyList() = runBlocking {
        for (status in listOf(404, 410, 401, 403, 429)) {
            val http = CatalogFixture()
            val p = verified()
            val api = OpenAIProvider(http, media)
            val auto = TextGenerationParams(model = nvidiaAutoModel())
            api.generateText(p, messages, auto)
            http.inferenceCode = status
            assertNotNull(runCatching { api.generateText(p, messages,
                TextGenerationParams(model = Model(modelId = "nvidia/nemotron-3.5-lightning-30b-a3b"))) }.exceptionOrNull())
            http.listingCode = status
            val failure = runCatching { api.generateText(p, messages, auto) }.exceptionOrNull()
            assertEquals(status, (failure as KeyRequestException).statusCode)
            assertEquals(if (status in listOf(401, 403, 429)) listOf("GET", "POST", "POST")
                else listOf("GET", "POST", "POST", "GET"), http.methods())
        }
    }

    @Test fun noCompatibleCacheRefreshesButNeverUsesStaleSavedAlternateOnFailure() = runBlocking {
        val http = CatalogFixture()
        val p = verified(provider().copy(models = listOf(nvidiaAutoModel(),
            Model(modelId = "retired/vision", inputModalities = listOf(Modality.TEXT, Modality.IMAGE)))))
        val api = OpenAIProvider(http, media)
        val auto = TextGenerationParams(model = nvidiaAutoModel())
        api.generateText(p, messages, auto)
        val photo = UIMessage(role = me.rerere.ai.core.MessageRole.USER,
            parts = listOf(me.rerere.ai.ui.UIMessagePart.Image("synthetic-fixture")))
        http.listingCode = 503
        assertNotNull(runCatching { api.generateText(p, listOf(photo), auto) }.exceptionOrNull())
        assertEquals(listOf("GET", "POST", "GET"), http.methods())
        http.listingCode = 200
        http.listing = """{"data":[{"id":"nvidia/nemotron-3.5-super-vl-120b-a12b","model_type":"vlm"}]}"""
        api.generateText(p, listOf(photo), auto)
        assertEquals(listOf("GET", "POST", "GET", "GET", "POST"), http.methods())
        assertEquals("nvidia/nemotron-3.5-super-vl-120b-a12b", Json.parseToJsonElement(http.requests.last().body!!.decodeToString())
            .jsonObject.getValue("model").jsonPrimitive.content)
    }

    @Test fun accountChangedWhileDiscoveryInFlightPreventsAnyOldInferenceOrCache() = runBlocking {
        val pending = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val seen = java.util.Collections.synchronizedList(mutableListOf<PlatformHttpRequest>())
        val http = object : PlatformHttpClient {
            override suspend fun execute(request: PlatformHttpRequest): PlatformHttpResponse {
                seen += request
                check(request.method == "GET") { "No stale request may send a POST" }
                if (request.headers["Authorization"] == "Bearer dummy-only") {
                    pending.complete(Unit); release.await()
                }
                return PlatformHttpResponse(200, emptyMap(), """{"data":[{"id":"nvidia/nemotron-3.5-lightning-30b-a3b"}]}""".encodeToByteArray())
            }
            override fun streamEvents(request: PlatformHttpRequest): Flow<PlatformServerEvent> =
                error("No stale stream may start")
        }
        val p = provider()
        val api = OpenAIProvider(http, media)
        val auto = TextGenerationParams(model = nvidiaAutoModel())
        val task = async { runCatching { api.generateText(p, messages, auto) }.exceptionOrNull() }
        try {
            withTimeout(2_000) { pending.await() }
            NvidiaModelHealth.connectionChanged(p, p.copy(apiKey = "replacement-fixture-only"))
        } finally { release.complete(Unit) }
        assertTrue(withTimeout(2_000) { task.await() } is kotlinx.coroutines.CancellationException)
        assertEquals(listOf("GET"), seen.map { it.method })
        val stale = runCatching { api.streamText(p, messages, auto).toList() }.exceptionOrNull()
        assertTrue(stale is kotlinx.coroutines.CancellationException)
        assertEquals(listOf("GET"), seen.map { it.method })
    }

    @Test fun multiAccountPoolsAreRejectedForAutomaticWithoutNetworkOrDeletingSavedKeys() = runBlocking {
        val http = CatalogFixture()
        val p = provider().copy(apiKey = "", apiKeyPool = listOf(
            ApiKeyEntry(key = "synthetic-a"), ApiKeyEntry(key = "synthetic-b")))
        val api = OpenAIProvider(http, media)
        val auto = TextGenerationParams(model = nvidiaAutoModel())
        assertTrue(runCatching { api.generateText(p, messages, auto) }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(http.requests.isEmpty())
        assertEquals(2, p.apiKeyPool.size)
    }

    @Test fun streamingAutoSharesSuccessfulCatalogAndForcesRealGetAfter404() = runBlocking {
        val http = CatalogFixture()
        val p = verified()
        val api = OpenAIProvider(http, media)
        val auto = TextGenerationParams(model = nvidiaAutoModel())
        assertTrue(api.streamText(p, messages, auto).toList().any { it.hasNvidiaContent() })
        assertTrue(api.streamText(p, messages, auto).toList().any { it.hasNvidiaContent() })
        assertEquals(listOf("GET", "POST", "POST"), http.methods())
        http.inferenceCode = 404
        assertEquals(404, (runCatching { api.streamText(p, messages, auto).toList() }.exceptionOrNull()
            as KeyRequestException).statusCode)
        http.listingCode = 404
        assertEquals(404, (runCatching { api.streamText(p, messages, auto).toList() }.exceptionOrNull()
            as KeyRequestException).statusCode)
        assertEquals(listOf("GET", "POST", "POST", "POST", "GET"), http.methods())
    }

    @Test fun connectionEditDuringMediaEncodingStopsDirectPostAndStreamWithoutHanging() = runBlocking {
        for (stream in listOf(false, true)) {
            val p = provider()
            val http = CatalogFixture()
            val changingEncoder = object : PlatformMediaEncoder {
                override fun encodeImage(url: String, withPrefix: Boolean): Result<String> {
                    NvidiaModelHealth.connectionChanged(p, p.copy(apiKey = "updated-fixture"))
                    return Result.success("data:image/png;base64,AA==")
                }
                override fun encodeVideo(url: String, withPrefix: Boolean) = error("Not needed")
                override fun encodeAudio(url: String, withPrefix: Boolean) = error("Not needed")
            }
            val api = OpenAIProvider(http, changingEncoder)
            val image = UIMessage(role = me.rerere.ai.core.MessageRole.USER,
                parts = listOf(me.rerere.ai.ui.UIMessagePart.Image("synthetic-fixture")))
            val params = TextGenerationParams(model = Model(modelId = "test/vision",
                inputModalities = listOf(Modality.TEXT, Modality.IMAGE)))
            val error = runCatching {
                withTimeout(2_000) {
                    if (stream) api.streamText(p, listOf(image), params).toList()
                    else api.generateText(p, listOf(image), params)
                }
            }.exceptionOrNull()
            assertTrue(error is kotlinx.coroutines.CancellationException)
            assertFalse(error is kotlinx.coroutines.TimeoutCancellationException)
            assertTrue("No stale image POST after key edit", http.requests.isEmpty())
        }
    }

    @Test fun explicitRefreshAlwaysMakesRealGetAndInvalidatesAutomaticSnapshot() = runBlocking {
        val p = verified()
        val http = CatalogFixture()
        val api = OpenAIProvider(http, media)
        val auto = TextGenerationParams(model = nvidiaAutoModel())
        api.generateText(p, messages, auto)
        assertEquals(listOf("GET", "POST"), http.methods())
        api.listModels(p)
        http.listingCode = 403
        assertEquals(403, (runCatching { api.generateText(p, messages, auto) }.exceptionOrNull()
            as KeyRequestException).statusCode)
        assertEquals(listOf("GET", "POST", "GET", "GET"), http.methods())
    }
    @Test fun autoPhotoRequiresRealAnswerAndOnlyRetriesBeforeAnswerText() = runBlocking {
        val nano = "nvidia/nemotron-3.5-super-vl-120b-a12b"
        val backup = "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning"
        val textOnly = "test/text-only"
        for (partial in listOf(false, true)) {
            val posted = mutableListOf<String>()
            val http = object : PlatformHttpClient {
                override suspend fun execute(request: PlatformHttpRequest): PlatformHttpResponse {
                    assertEquals("GET", request.method)
                    return PlatformHttpResponse(200, emptyMap(),
                        """{"data":[{"id":"$nano"},{"id":"$backup","model_type":"vlm"},{"id":"$textOnly"}]}""".encodeToByteArray())
                }
                override fun streamEvents(request: PlatformHttpRequest): Flow<PlatformServerEvent> = kotlinx.coroutines.flow.flow {
                    val body = Json.parseToJsonElement(request.body!!.decodeToString()).jsonObject
                    val model = body.getValue("model").jsonPrimitive.content
                    posted += model
                    assertTrue(body.getValue("messages").toString().contains("data:image/png;base64,AA=="))
                    if (!partial) assertTrue(body.getValue("messages").toString().contains("Analyze the attached image"))
                    assertNotEquals(textOnly, model)
                    if (model == nano) {
                        assertEquals("none", body.getValue("reasoning_effort").jsonPrimitive.content)
                        assertFalse(body.getValue("messages").toString().contains("<think>"))
                    }
                    emit(PlatformServerEvent.Open(200))
                    if (model == nano) {
                        emit(PlatformServerEvent.Event(data = """{"choices":[{"index":0,"delta":{"role":"assistant","reasoning_content":"thinking only"},"finish_reason":null}]}"""))
                        if (partial) {
                            emit(PlatformServerEvent.Event(data = """{"choices":[{"index":0,"delta":{"content":"partial"},"finish_reason":null}]}"""))
                            emit(PlatformServerEvent.Failure(statusCode = 200, message = "fixture disconnect"))
                        } else emit(PlatformServerEvent.Event(data = "[DONE]"))
                    } else {
                        emit(PlatformServerEvent.Event(data = """{"choices":[{"index":0,"delta":{"role":"assistant","content":"actual photo answer"},"finish_reason":"stop"}]}"""))
                        emit(PlatformServerEvent.Event(data = "[DONE]"))
                    }
                }
            }
            val image = UIMessage(role = me.rerere.ai.core.MessageRole.USER, parts =
                listOf(me.rerere.ai.ui.UIMessagePart.Text(if (partial) "Analyze photo" else ""),
                    me.rerere.ai.ui.UIMessagePart.Image("data:image/png;base64,AA==")))
            val received = mutableListOf<me.rerere.ai.ui.MessageChunk>()
            val error = runCatching {
                withTimeout(3_000) {
                    OpenAIProvider(http, media).streamText(verified(), listOf(image),
                        TextGenerationParams(model = nvidiaAutoModel())).toList(received)
                }
            }.exceptionOrNull()
            assertTrue(received.any { it.hasNvidiaContent() })
            assertFalse(received.toString().contains("thinking only"))
            if (partial) {
                assertTrue(error is me.rerere.ai.util.ProviderStreamInterrupted)
                assertEquals(listOf(nano), posted)
            } else {
                assertNull(error)
                assertEquals(listOf(nano, backup), posted)
            }
        }
    }
    @Test fun nonStreamingAutoPhotoRejectsToolOnlyMixedToolAndBlankReplies() = runBlocking {
        val nano = "nvidia/nemotron-3.5-super-vl-120b-a12b"
        val backup = "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning"
        val textOnly = "test/text-only"
        val tool = "\"tool_calls\":[{\"id\":\"fixture-call\",\"type\":\"function\",\"function\":{\"name\":\"fixture\",\"arguments\":\"{}\"}}]"
        for ((firstMessage, reason) in listOf(
            """{"role":"assistant","content":"",$tool}""" to "tool_calls",
            """{"role":"assistant","content":"unsafe mixed answer",$tool}""" to "tool_calls",
            """{"role":"assistant","content":"","reasoning_content":"thinking only"}""" to "stop",
            """{"role":"assistant","content":""}""" to "stop",
            "NO_CHOICES" to "stop",
            """{"role":"assistant","content":"actual photo answer"}""" to "stop",
        )) {
            val posted = mutableListOf<String>()
            val http = object : PlatformHttpClient {
                override suspend fun execute(request: PlatformHttpRequest): PlatformHttpResponse {
                    if (request.method == "GET") {
                        assertEquals("$base/models", request.url)
                        return PlatformHttpResponse(200, emptyMap(),
                            """{"data":[{"id":"$nano"},{"id":"$backup","model_type":"vlm"},{"id":"$textOnly"}]}""".encodeToByteArray())
                    }
                    assertEquals("POST", request.method)
                    assertEquals("$base/chat/completions", request.url)
                    val body = Json.parseToJsonElement(request.body!!.decodeToString()).jsonObject
                    val model = body.getValue("model").jsonPrimitive.content
                    posted += model
                    assertTrue(body.getValue("messages").toString().contains("data:image/png;base64,AA=="))
                    assertNotEquals(textOnly, model)
                    val answer = if (model == nano) firstMessage else """{"role":"assistant","content":"actual photo answer"}"""
                    val finish = if (model == nano) reason else "stop"
                    val response = if (model == nano && firstMessage == "NO_CHOICES")
                        """{"id":"fixture","model":"$model","choices":[]}"""
                    else """{"id":"fixture","model":"$model","choices":[{"index":0,"message":$answer,"finish_reason":"$finish"}]}"""
                    return PlatformHttpResponse(200, emptyMap(), response.encodeToByteArray())
                }
                override fun streamEvents(request: PlatformHttpRequest): Flow<PlatformServerEvent> = error("Nonstream test")
            }
            val image = UIMessage(role = me.rerere.ai.core.MessageRole.USER, parts = listOf(
                me.rerere.ai.ui.UIMessagePart.Text("Analyze photo"),
                me.rerere.ai.ui.UIMessagePart.Image("data:image/png;base64,AA==")))
            val p = verified()
            val result = withTimeout(3_000) { OpenAIProvider(http, media).generateText(p, listOf(image),
                TextGenerationParams(model = nvidiaAutoModel())) }
            val parts = result.choices.single().message!!.parts
            val expected = if (firstMessage.contains("actual photo answer")) nano else backup
            assertEquals(if (expected == nano) listOf(nano) else listOf(nano, backup), posted)
            assertEquals(expected, result.model)
            assertTrue(parts.any { it is me.rerere.ai.ui.UIMessagePart.Text && it.text == "actual photo answer" })
            assertFalse(parts.any { it is me.rerere.ai.ui.UIMessagePart.ToolCall })
            assertEquals(NvidiaHealth.WORKING, NvidiaModelHealth.status(p.id, expected))
        }
    }

    @Test fun failedHistoricalPhotoCannotBlockStandaloneGreeting() = runBlocking {
        val http = RecordingClient()
        val api = OpenAIProvider(http, media)
        val p = verified()
        val photo = UIMessage(role = me.rerere.ai.core.MessageRole.USER,
            parts = listOf(me.rerere.ai.ui.UIMessagePart.Text("Analyze photo"), me.rerere.ai.ui.UIMessagePart.Image("data:image/png;base64,AA==")))
        val err = runCatching { api.generateText(p, listOf(photo), TextGenerationParams(model = nvidiaAutoModel())) }.exceptionOrNull()
        assertNotNull(err)
        val history = listOf(photo, UIMessage.user("hii"))
        val answer = api.generateText(p, history, TextGenerationParams(model = nvidiaAutoModel()))
        assertTrue(answer.hasNvidiaContent())
        val post = http.requests.last()
        assertEquals("POST", post.method)
        val body = Json.parseToJsonElement(post.body!!.decodeToString()).jsonObject
        assertEquals("nvidia/nemotron-3.5-bolt-e4b", body.getValue("model").jsonPrimitive.content)
        assertTrue(body.getValue("messages").toString().contains("hii"))
        assertFalse(body.getValue("messages").toString().contains("image_url"))
        assertTrue(history.first().parts.any { it is me.rerere.ai.ui.UIMessagePart.Image })
        assertEquals(listOf(photo, UIMessage.user("What plant is this photo? ")).first(),
            nvidiaAutoRequestMessages(listOf(photo, UIMessage.user("What plant is this photo? "))).first())
    }

    @Test fun finalHiddenReasoningTransportFailureIsBeforeVisibleReply() = runBlocking {
        val candidate = "nvidia/nemotron-3-ultra-550b-a55b"
        val posts = mutableListOf<String>()
        val http = object : PlatformHttpClient {
            override suspend fun execute(request: PlatformHttpRequest): PlatformHttpResponse {
                assertEquals("GET", request.method)
                return PlatformHttpResponse(200, emptyMap(),
                    """{"data":[{"id":"$candidate"}]}""".encodeToByteArray())
            }
            override fun streamEvents(request: PlatformHttpRequest): Flow<PlatformServerEvent> = kotlinx.coroutines.flow.flow {
                val model = Json.parseToJsonElement(request.body!!.decodeToString()).jsonObject.getValue("model").jsonPrimitive.content
                posts += model
                emit(PlatformServerEvent.Open(200))
                emit(PlatformServerEvent.Event(data = """{"choices":[{"index":0,"delta":{"role":"assistant","reasoning_content":"hidden fixture"},"finish_reason":null}]}"""))
                emit(PlatformServerEvent.Failure(statusCode = 200, message = "fixture disconnect"))
            }
        }
        val received = mutableListOf<me.rerere.ai.ui.MessageChunk>()
        val error = runCatching {
            OpenAIProvider(http, media).streamText(verified(), messages,
                TextGenerationParams(model = nvidiaAutoModel())).toList(received)
        }.exceptionOrNull()
        assertTrue(error is me.rerere.ai.util.ProviderStreamInterrupted)
        assertFalse((error as me.rerere.ai.util.ProviderStreamInterrupted).hasUsableOutput)
        assertTrue(received.isEmpty())
        assertEquals(listOf(candidate), posts)
    }

    @Test fun autoStreamPreservesHindiWordWhitespaceCombiningMarksAndLineBreaks() = runBlocking {
        val candidate = "nvidia/nemotron-3.5-lightning-30b-a3b"
        val parts = listOf("नमस्ते", " ", "कि", "सान", "।", "\n", "फ", "स", "ल", " ", "ठीक", " ", "है", "।")
        val http = object : PlatformHttpClient {
            override suspend fun execute(request: PlatformHttpRequest): PlatformHttpResponse {
                assertEquals("GET", request.method)
                return PlatformHttpResponse(200, emptyMap(),
                    """{"data":[{"id":"$candidate"}]}""".encodeToByteArray())
            }
            override fun streamEvents(request: PlatformHttpRequest): Flow<PlatformServerEvent> = kotlinx.coroutines.flow.flow {
                emit(PlatformServerEvent.Open(200))
                for ((i, part) in parts.withIndex()) {
                    val finish = if (i == parts.lastIndex) "\"stop\"" else "null"
                    emit(PlatformServerEvent.Event(data =
                        """{"choices":[{"index":0,"delta":{"role":"assistant","content":${JsonPrimitive(part)}},"finish_reason":$finish}]}"""))
                }
                emit(PlatformServerEvent.Event(data = "[DONE]"))
            }
        }
        val input = listOf(UIMessage.user("हिंदी में बताओ"))
        val chunks = OpenAIProvider(http, media).streamText(verified(), input,
            TextGenerationParams(model = nvidiaAutoModel())).toList()
        val result = chunks.fold(input) { transcript, chunk -> transcript.handleMessageChunk(chunk) }
        assertEquals("नमस्ते किसान।\nफसल ठीक है।",
            result.last().parts.filterIsInstance<me.rerere.ai.ui.UIMessagePart.Text>().joinToString("") { it.text })
    }

    @Test fun autoTextReasoningOnlyFallsBackButNeverReplaysVisibleOrToolOutput() = runBlocking {
        val preferred = "nvidia/nemotron-3.5-lightning-30b-a3b"
        val backup = "nvidia/nemotron-3-ultra-550b-a55b"
        for (mode in listOf("reasoning-only", "reasoning-drop", "visible-drop", "tool-drop")) {
            val posted = mutableListOf<String>()
            val http = object : PlatformHttpClient {
                override suspend fun execute(request: PlatformHttpRequest): PlatformHttpResponse {
                    assertEquals("GET", request.method)
                    return PlatformHttpResponse(200, emptyMap(), """{"data":[{"id":"$preferred"},{"id":"$backup"}]}""".encodeToByteArray())
                }
                override fun streamEvents(request: PlatformHttpRequest): Flow<PlatformServerEvent> = kotlinx.coroutines.flow.flow {
                    val model = Json.parseToJsonElement(request.body!!.decodeToString()).jsonObject.getValue("model").jsonPrimitive.content
                    posted += model
                    emit(PlatformServerEvent.Open(200))
                    if (model == preferred) {
                        emit(PlatformServerEvent.Event(data = """{"choices":[{"index":0,"delta":{"role":"assistant","reasoning_content":"discarded only on fallback"},"finish_reason":null}]}"""))
                        when (mode) {
                            "visible-drop" -> emit(PlatformServerEvent.Event(data = """{"choices":[{"index":0,"delta":{"content":"partial"},"finish_reason":null}]}"""))
                            "tool-drop" -> emit(PlatformServerEvent.Event(data = """{"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"id":"fixture-call","type":"function","function":{"name":"fixture","arguments":"{}"}}]},"finish_reason":null}]}"""))
                        }
                        if (mode == "reasoning-only") emit(PlatformServerEvent.Event(data = "[DONE]"))
                        else emit(PlatformServerEvent.Failure(statusCode = 200, message = "fixture disconnect"))
                    } else {
                        emit(PlatformServerEvent.Event(data = """{"choices":[{"index":0,"delta":{"role":"assistant","content":"real backup answer"},"finish_reason":"stop"}]}"""))
                        emit(PlatformServerEvent.Event(data = "[DONE]"))
                    }
                }
            }
            val received = mutableListOf<me.rerere.ai.ui.MessageChunk>()
            val error = runCatching { withTimeout(3_000) { OpenAIProvider(http, media).streamText(verified(), messages, TextGenerationParams(model = nvidiaAutoModel())).toList(received) } }.exceptionOrNull()
            if (mode in listOf("reasoning-only", "reasoning-drop")) {
                assertNull(error)
                assertEquals(listOf(preferred, backup), posted)
                assertTrue(received.toString().contains("real backup answer"))
                assertFalse(received.toString().contains("discarded only on fallback"))
            } else {
                assertTrue(error is me.rerere.ai.util.ProviderStreamInterrupted)
                assertEquals(listOf(preferred), posted)
                assertTrue(received.any { it.hasNvidiaContent() })
            }
        }
    }
    @Test fun stableRuntimeCannotReuseProviderForImportedProxyOverrideOrUnverifiedEmbedding() = runBlocking {
        val http = RecordingClient()
        val signer = object : PlatformJwtSigner {
            override fun signRs256(data: ByteArray, pkcs8PrivateKeyPem: String): ByteArray = error("Unexpected signature")
        }
        val manager = ProviderManager(http, media, signer, nvidiaOnly = true)
        val p = provider()
        val api = manager.getProviderByType(p)
        val proxy = p.copy(proxy = ProviderProxy.Http(address = "external.example", port = 8080))
        assertTrue(runCatching { manager.getProviderByType(proxy) }.isFailure)
        val model = Model(modelId = "nvidia/nemotron-3.5-bolt-e4b")
        assertTrue(runCatching { api.generateText(proxy, messages, TextGenerationParams(model)) }.isFailure)
        assertTrue(runCatching { api.generateText(p, messages, TextGenerationParams(model,
            customHeaders = listOf(CustomHeader("X-Injected", "test")))) }.isFailure)
        assertTrue(runCatching { api.generateText(p, messages, TextGenerationParams(model,
            customBody = listOf(CustomBody("model", JsonPrimitive("unknown/model"))))) }.isFailure)
        assertTrue(runCatching { api.generateText(p, messages,
            TextGenerationParams(model = Model(modelId = "nvidia/nemotron-3.5-decision-8b"))) }.isFailure)
        assertFalse(api.supportsEmbeddings)
        assertTrue(runCatching { api.createEmbedding(p,listOf("local fixture"),Model(modelId = "nvidia/nemotron-3.5-embed-1b", type = ModelType.EMBEDDING)) }.isFailure)
        assertTrue("No blocked request may reach the network", http.requests.isEmpty())
    }

    private val visionPrimary = "nvidia/nemotron-3.5-super-vl-120b-a12b"
    private val visionBackup = "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning"
    private val coldImage = UIMessage(role = me.rerere.ai.core.MessageRole.USER, parts = listOf(
        me.rerere.ai.ui.UIMessagePart.Text("Private fixture question"),
        me.rerere.ai.ui.UIMessagePart.Image("data:image/png;base64,AA==")))

    private class ColdPhotoClient(
        private val proof: suspend (String) -> Pair<Int, String>,
        private val listing: List<String> = listOf("nvidia/nemotron-3.5-super-vl-120b-a12b",
            "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning"),
    ) : PlatformHttpClient {
        val calls = mutableListOf<Triple<String, String, String>>()
        override suspend fun execute(request: PlatformHttpRequest): PlatformHttpResponse {
            if (request.method == "GET") {
                synchronized(calls) { calls += Triple("GET", "", "") }
                val rows = listing.joinToString(",") { """{"id":"$it"}""" }
                return PlatformHttpResponse(200, emptyMap(), """{"data":[$rows]}""".encodeToByteArray())
            }
            val body = request.body!!.decodeToString()
            val parsed = Json.parseToJsonElement(body).jsonObject
            val model = parsed.getValue("model").jsonPrimitive.content
            val isProof = body.contains(NvidiaProbeEvidencePending.RED_PNG)
            synchronized(calls) { calls += Triple(if (isProof) "PROBE" else "ACTUAL", model, body) }
            if (isProof) {
                assertFalse(body.contains("Private fixture question"))
                assertFalse(body.contains("data:image/png;base64,AA=="))
                assertFalse(body.contains("private-session"))
                assertFalse(body.contains("private-body"))
                assertTrue(parsed.getValue("messages").toString().contains(NvidiaProbeEvidencePending.IMAGE_PROMPT))
                val (code, answer) = proof(model)
                if (code != 200) return PlatformHttpResponse(code, emptyMap(),
                    """{"error":{"message":"fixture denied"}}""".encodeToByteArray())
                return PlatformHttpResponse(200, emptyMap(), """{"id":"fixture","model":"$model","choices":[{"index":0,"message":{"role":"assistant","content":${JsonPrimitive(answer)}},"finish_reason":"stop"}]}""".encodeToByteArray())
            }
            assertTrue(body.contains("data:image/png;base64,AA=="))
            assertTrue(body.contains("Private fixture question"))
            return PlatformHttpResponse(200, emptyMap(), """{"id":"fixture","model":"$model","choices":[{"index":0,"message":{"role":"assistant","content":"actual answer"},"finish_reason":"stop"}]}""".encodeToByteArray())
        }
        override fun streamEvents(request: PlatformHttpRequest): Flow<PlatformServerEvent> = kotlinx.coroutines.flow.flow {
            val body = request.body!!.decodeToString()
            val model = Json.parseToJsonElement(body).jsonObject.getValue("model").jsonPrimitive.content
            assertTrue(body.contains("data:image/png;base64,AA=="))
            assertFalse(body.contains(NvidiaProbeEvidencePending.RED_PNG))
            synchronized(calls) { calls += Triple("STREAM", model, body) }
            emit(PlatformServerEvent.Open(200))
            emit(PlatformServerEvent.Event(data = """{"choices":[{"index":0,"delta":{"role":"assistant","content":"actual answer"},"finish_reason":"stop"}]}"""))
            emit(PlatformServerEvent.Event(data = "[DONE]"))
        }
    }

    @Test fun firstExplicitPhotoSendProbesOnlyNeededModeAndReusesEvidence() = runBlocking {
        val h = ColdPhotoClient(proof = { 200 to "red" })
        val api = OpenAIProvider(h, media, strictNvidiaOnly = true)
        val p = provider()
        val params = TextGenerationParams(nvidiaAutoModel(), sessionId = "private-session",
            customBody = listOf(CustomBody("private-body", JsonPrimitive("private-value"))))
        assertNull(NvidiaModelHealth.capabilityStatus(NvidiaModelHealth.capture(p), visionPrimary, NvidiaInferenceMode.IMAGE))
        withContext(NvidiaUserCapabilityRequest()) {
            api.streamText(p, listOf(coldImage), params).toList()
            api.generateText(p, listOf(coldImage), params)
        }
        assertEquals(listOf("GET", "PROBE", "STREAM", "ACTUAL"), h.calls.map { it.first })
        assertEquals(visionPrimary, h.calls[1].second)
        assertEquals(visionPrimary, h.calls[2].second)
        val rev = NvidiaModelHealth.capture(p)
        assertEquals(NvidiaHealth.WORKING, NvidiaModelHealth.capabilityStatus(rev, visionPrimary, NvidiaInferenceMode.IMAGE))
        assertNull(NvidiaModelHealth.capabilityStatus(rev, visionPrimary, NvidiaInferenceMode.TEXT))
        assertNull(NvidiaModelHealth.capabilityStatus(rev, visionPrimary, NvidiaInferenceMode.TOOL))
    }

    @Test fun wrongFixtureAnswerTriesCompatibleBackupWithoutSendingPhotoToFirstModel() = runBlocking {
        val h = ColdPhotoClient(proof = { 200 to if (it == visionPrimary) "blue" else "red" })
        val api = OpenAIProvider(h, media, strictNvidiaOnly = true)
        val p = provider()
        withContext(NvidiaUserCapabilityRequest()) {
            api.generateText(p, listOf(coldImage), TextGenerationParams(nvidiaAutoModel()))
        }
        assertEquals(listOf("GET", "PROBE", "PROBE", "ACTUAL"), h.calls.map { it.first })
        assertEquals(listOf(visionPrimary, visionBackup, visionBackup), h.calls.drop(1).map { it.second })
        assertNotEquals(NvidiaHealth.WORKING,
            NvidiaModelHealth.capabilityStatus(NvidiaModelHealth.capture(p), visionPrimary, NvidiaInferenceMode.IMAGE))
    }

    @Test fun wrongProofCannotSendPhotoAndRepeatedSendDoesNotHammerModels() = runBlocking {
        val h = ColdPhotoClient(proof = { 200 to "not red" })
        val api = OpenAIProvider(h, media, strictNvidiaOnly = true)
        val p = provider()
        withContext(NvidiaUserCapabilityRequest()) {
            repeat(2) {
                assertTrue(runCatching { api.generateText(p, listOf(coldImage), TextGenerationParams(nvidiaAutoModel())) }.isFailure)
            }
        }
        assertEquals(listOf("GET", "PROBE", "PROBE"), h.calls.map { it.first })
    }

    @Test fun missingKeyOrNoExplicitSendNeverBootstrapsColdPhoto() = runBlocking {
        val h = ColdPhotoClient(proof = { 200 to "red" })
        val api = OpenAIProvider(h, media, strictNvidiaOnly = true)
        withContext(NvidiaUserCapabilityRequest()) {
            assertTrue(runCatching { api.generateText(provider().copy(apiKey = ""), listOf(coldImage),
                TextGenerationParams(nvidiaAutoModel())) }.isFailure)
        }
        assertTrue(h.calls.isEmpty())
        assertTrue(runCatching { api.generateText(provider(), listOf(coldImage),
            TextGenerationParams(nvidiaAutoModel())) }.isFailure)
        assertEquals(listOf("GET"), h.calls.map { it.first })
    }

    @Test fun coldPhotoProbe401Or429StopsEntireAccountWithoutOtherProbeOrActual() = runBlocking {
        for (code in listOf(401, 429)) {
            val h = ColdPhotoClient(proof = { code to "" })
            val api = OpenAIProvider(h, media, strictNvidiaOnly = true)
            val p = provider()
            withContext(NvidiaUserCapabilityRequest()) {
                repeat(2) {
                    val failure = runCatching { api.generateText(p, listOf(coldImage),
                        TextGenerationParams(nvidiaAutoModel())) }.exceptionOrNull()
                    assertEquals(code, (failure as KeyRequestException).statusCode)
                }
            }
            assertEquals(listOf("GET", "PROBE"), h.calls.map { it.first })
        }
    }

    @Test fun simultaneousExplicitPhotoSendsShareProofButNotTheirAnswers() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val h = ColdPhotoClient(proof = { entered.complete(Unit); release.await(); 200 to "red" })
        val api = OpenAIProvider(h, media, strictNvidiaOnly = true)
        val p = provider()
        val params = TextGenerationParams(nvidiaAutoModel())
        val one = async(NvidiaUserCapabilityRequest()) { api.generateText(p, listOf(coldImage), params) }
        withTimeout(2_000) { entered.await() }
        val two = async(NvidiaUserCapabilityRequest()) { api.generateText(p, listOf(coldImage), params) }
        release.complete(Unit)
        one.await(); two.await()
        assertEquals(listOf("GET", "PROBE", "ACTUAL", "ACTUAL"), h.calls.map { it.first })
    }

    @Test fun cancellingOrEditingKeyDuringProofNeverSendsPhotoOrKeepsOldEvidence() = runBlocking {
        for (edit in listOf(false, true)) {
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val h = ColdPhotoClient(proof = { entered.complete(Unit); release.await(); 200 to "red" })
            val api = OpenAIProvider(h, media, strictNvidiaOnly = true)
            val p = provider()
            val rev = NvidiaModelHealth.capture(p)
            val job = async(NvidiaUserCapabilityRequest()) { runCatching {
                api.generateText(p, listOf(coldImage), TextGenerationParams(nvidiaAutoModel()))
            } }
            withTimeout(2_000L) { entered.await() }
            if (edit) {
                NvidiaModelHealth.connectionChanged(p, p.copy(apiKey = "replacement-fixture-key"))
                release.complete(Unit)
            } else job.cancel()
            runCatching { job.await() }
            assertEquals(listOf("GET", "PROBE"), h.calls.map { it.first })
            assertNull(NvidiaModelHealth.capabilityStatus(rev, visionPrimary, NvidiaInferenceMode.IMAGE))
        }
    }

    @Test fun concurrentAccountDenialDuringAutoImageEncodingStopsPostAndStream() = runBlocking {
        for (stream in listOf(false, true)) for (code in listOf(401, 429)) {
            val p = verified()
            val revision = NvidiaModelHealth.capture(p)
            val http = ColdPhotoClient(proof = { error("Already verified; do not probe") })
            val blockingEncoder = object : PlatformMediaEncoder {
                override fun encodeImage(url: String, withPrefix: Boolean): Result<String> {
                    NvidiaModelHealth.update(revision, visionPrimary,
                        if (code == 401) NvidiaHealth.AUTH_ERROR else NvidiaHealth.RATE_LIMITED,
                        NvidiaInferenceMode.IMAGE, retryAfterMs = 120_000L, httpStatus = code)
                    return Result.success("data:image/png;base64,AA==")
                }
                override fun encodeVideo(url: String, withPrefix: Boolean) = error("Not needed")
                override fun encodeAudio(url: String, withPrefix: Boolean) = error("Not needed")
            }
            val api = OpenAIProvider(http, blockingEncoder, strictNvidiaOnly = true)
            val image = UIMessage(role = me.rerere.ai.core.MessageRole.USER,
                parts = listOf(me.rerere.ai.ui.UIMessagePart.Image("synthetic-fixture")))
            val params = TextGenerationParams(nvidiaAutoModel())
            val failure = runCatching {
                withTimeout(3_000) {
                    if (stream) api.streamText(p, listOf(image), params).toList()
                    else api.generateText(p, listOf(image), params)
                }
            }.exceptionOrNull()
            assertTrue(failure is KeyRequestException)
            assertEquals(code, (failure as KeyRequestException).statusCode)
            assertEquals(listOf("GET"), http.calls.map { it.first })
        }
    }

    @Test fun catalogueAloneCannotSendUnverifiedFarmerPromptOrUnknownImageModel() = runBlocking {
        val http = RecordingClient()
        val p = provider()
        val api = OpenAIProvider(http,media)
        assertTrue(runCatching { api.generateText(p,messages,TextGenerationParams(nvidiaAutoModel())) }.isFailure)
        assertEquals(listOf("GET"),http.requests.map { it.method })
    }

    @Test fun ordinaryTextOmitsOptionalUnverifiedToolsButExplicitSearchNeedsVerifiedToolMode() = runBlocking {
        val http = RecordingClient()
        val p = provider()
        val model = "nvidia/nemotron-3.5-bolt-e4b"
        val rev = NvidiaModelHealth.capture(p)
        NvidiaModelHealth.update(rev, model, NvidiaHealth.WORKING, NvidiaInferenceMode.TEXT)
        val api = OpenAIProvider(http, media)
        val tool = me.rerere.ai.core.Tool(name = "search", description = "test",
            execute = { kotlinx.serialization.json.JsonNull })
        val params = TextGenerationParams(nvidiaAutoModel(), tools = listOf(tool))
        api.generateText(p, messages, params)
        val first = Json.parseToJsonElement(http.requests.last().body!!.decodeToString()).jsonObject
        assertFalse(first.containsKey("tools"))
        assertTrue(runCatching { api.generateText(p, listOf(UIMessage.user("Search weather today")), params) }.isFailure)
        assertEquals(1, http.requests.count { it.method == "POST" })
        NvidiaModelHealth.update(rev, model, NvidiaHealth.WORKING, NvidiaInferenceMode.TOOL)
        api.generateText(p, listOf(UIMessage.user("Search weather today")), params)
        val last = Json.parseToJsonElement(http.requests.last().body!!.decodeToString()).jsonObject
        assertTrue(last.getValue("tools").toString().contains("search"))
    }

    @Test fun streamingRateLimitPreservesRetryAfterAndDoesNotRetryAccount() = runBlocking {
        val p = verified()
        val posted = mutableListOf<PlatformHttpRequest>()
        val http = object : PlatformHttpClient {
            override suspend fun execute(request: PlatformHttpRequest): PlatformHttpResponse {
                return PlatformHttpResponse(200, emptyMap(),
                    """{"data":[{"id":"nvidia/nemotron-3.5-bolt-e4b"},{"id":"nvidia/nemotron-3.5-lightning-30b-a3b"}]}""".encodeToByteArray())
            }
            override fun streamEvents(request: PlatformHttpRequest): Flow<PlatformServerEvent> {
                posted += request
                return flowOf(PlatformServerEvent.Failure(statusCode = 429, retryAfter = "120"))
            }
        }
        val api = OpenAIProvider(http, media)
        val params = TextGenerationParams(nvidiaAutoModel())
        val err = runCatching { api.streamText(p,messages,params).toList() }.exceptionOrNull() as KeyRequestException
        assertEquals(429, err.statusCode)
        assertEquals(120_000L, err.retryAfterMs)
        assertFalse(NvidiaModelHealth.probeRetryAllowed(NvidiaModelHealth.capture(p)))
        assertTrue(runCatching { api.streamText(p,messages,params).toList() }.isFailure)
        assertEquals(1, posted.size)
    }

    @Test fun stableExplicitModelMustBeRequestedAndVerifiedUnlessSyntheticProbeContext() = runBlocking {
        val http = RecordingClient()
        val api = OpenAIProvider(http, media, strictNvidiaOnly = true)
        val p = provider()
        val mode = TextGenerationParams(Model(modelId = "nvidia/nemotron-3.5-bolt-e4b"))
        assertTrue(runCatching { api.generateText(p,messages,mode) }.isFailure)
        assertTrue(runCatching { api.generateText(p,messages,TextGenerationParams(Model(modelId="unknown/model"))) }.isFailure)
        assertTrue(http.requests.isEmpty())
        assertTrue(runCatching { withContext(NvidiaProbeEvidencePending()) { api.generateText(p, messages, mode) } }.isFailure)
        assertTrue(http.requests.isEmpty())
        withContext(NvidiaProbeEvidencePending()) {
            api.generateText(p, listOf(UIMessage.user(NvidiaProbeEvidencePending.TEXT_PROMPT)), mode)
        }
        val rev = NvidiaModelHealth.capture(p)
        assertNull(NvidiaModelHealth.capabilityStatus(rev,mode.model.modelId,NvidiaInferenceMode.TEXT))
        NvidiaModelHealth.update(rev,mode.model.modelId,NvidiaHealth.WORKING)
        api.generateText(p,messages,mode)
        assertEquals(2, http.requests.size)
    }

    @Test fun hostedStructuredStreamErrorStopsAccountAndNeverEchoesRemoteBody() = runBlocking {
        val p = verified()
        val posted = mutableListOf<PlatformHttpRequest>()
        val http = object : PlatformHttpClient {
            override suspend fun execute(request: PlatformHttpRequest): PlatformHttpResponse =
                PlatformHttpResponse(200, emptyMap(),
                    """{"data":[{"id":"nvidia/nemotron-3.5-bolt-e4b"},{"id":"nvidia/nemotron-3.5-lightning-30b-a3b"}]}""".encodeToByteArray())
            override fun streamEvents(request: PlatformHttpRequest): Flow<PlatformServerEvent> {
                posted += request
                return flowOf(PlatformServerEvent.Open(200), PlatformServerEvent.Event(event = "error",
                    data = """{"error":{"status":429,"message":"private-remote-fixture","retry_after":120}}"""))
            }
        }
        val err = runCatching { OpenAIProvider(http,media).streamText(p,messages,
            TextGenerationParams(nvidiaAutoModel())).toList() }.exceptionOrNull() as KeyRequestException
        assertEquals(429,err.statusCode)
        assertEquals(120_000L,err.retryAfterMs)
        assertFalse(err.message.orEmpty().contains("private-remote-fixture"))
        assertEquals(1,posted.size)
    }

}
