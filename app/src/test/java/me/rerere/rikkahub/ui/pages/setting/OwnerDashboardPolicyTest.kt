package me.rerere.rikkahub.ui.pages.setting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import me.rerere.ai.provider.NvidiaAttemptEntry
import me.rerere.ai.provider.NvidiaAttemptOutcome
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.ProviderProxy
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.CustomHeader
import me.rerere.ai.provider.CustomBody
import me.rerere.ai.provider.ApiKeyEntry
import kotlinx.serialization.json.JsonPrimitive
import me.rerere.rikkahub.data.datastore.Settings
import org.junit.Test
import me.rerere.rikkahub.service.nvidia.ProbeRow
import me.rerere.rikkahub.service.nvidia.ProbeScan
import me.rerere.rikkahub.service.nvidia.ProbeStatus

class OwnerDashboardPolicyTest {
    @Test fun onlyExactHttpsAdminRootOnPublicDomainIsAccepted() {
        val url = "https://owner.ram-agro.example.com/admin/"
        assertEquals(url, OwnerDashboardPolicy.approvedUrl(url))
        assertEquals("owner.ram-agro.example.com", OwnerDashboardPolicy.host(url))
    }

    @Test fun blankOrUnsafeDestinationCannotOpen() {
        val unsafe = listOf(
            "", " ", "https://owner.example.com/admin", "http://owner.example.com/admin/",
            "https://owner.example.com/", "https://owner.example.com/admin/login",
            "https://owner.example.com/admin/?access_token=fixture",
            "https://owner.example.com/admin/#fixture",
            "https://user:pass@owner.example.com/admin/",
            "https://owner.example.com:443/admin/",
            "https://127.0.0.1/admin/", "https://192.168.1.1/admin/", "https://[::1]/admin/",
            "https://2130706433/admin/", "https://127.1/admin/",
            "https://localhost/admin/", "https://local.lan/admin/", "https://owner.internal/admin/",
            "https://localhost.example.com/admin/", "https://owner.example.com./admin/",
            "https://owner..example.com/admin/", "https://-owner.example.com/admin/",
            "https://owner-.example.com/admin/", "https://owner_example.com/admin/",
            "https://owner.example.com/%61dmin/", "https://owner.example.com//admin/",
            "https://owner.example.com\\@evil.example.com/admin/",
            "https://owner.example.com/admin/\n", " https://owner.example.com/admin/",
            "https://owner.example.com/admin/ ",
            "https://${"a".repeat(64)}.example.com/admin/",
            "intent://owner.example.com/admin/",
        )
        for (url in unsafe) {
            assertNull(url, OwnerDashboardPolicy.approvedUrl(url))
            assertNull(url, OwnerDashboardPolicy.host(url))
        }
    }

    @Test fun legacyProviderCannotBeSelectedOrRepurposedAsNvidiaConnection() {
        val nvidia = ProviderSetting.OpenAI(baseUrl = "https://integrate.api.nvidia.com/v1")
        val other = ProviderSetting.OpenAI(baseUrl = "https://api.openai.com/v1")
        val settings = Settings(providers = listOf(other, nvidia))
        assertEquals(nvidia.id, preferredNvidiaManagementProvider(settings)?.id)
        assertNull(preferredNvidiaManagementProvider(Settings(providers = listOf(other))))
        assertTrue(isAllowedNvidiaConnectionEdit(nvidia, nvidia.copy(name = "RAM")))
        assertFalse(isAllowedNvidiaConnectionEdit(nvidia, other))
        assertFalse(isAllowedNvidiaConnectionEdit(nvidia, nvidia.copy(baseUrl = other.baseUrl)))
        assertFalse(isAllowedNvidiaConnectionEdit(nvidia, nvidia.copy(chatCompletionsPath = "/another")))
        assertFalse(isAllowedNvidiaConnectionEdit(nvidia, nvidia.copy(useResponseApi = !nvidia.useResponseApi)))
        assertNull(allowedPendingNvidiaManagementEdit(settings, other.copy(id = nvidia.id)))
        assertNull(allowedPendingNvidiaManagementEdit(Settings(providers = listOf(other)), nvidia))
        assertEquals(nvidia.id, allowedPendingNvidiaManagementEdit(settings, nvidia)?.id)
        assertFalse(isAllowedNvidiaConnectionEdit(nvidia, nvidia.copy(proxy = ProviderProxy.Http("example.invalid", 8080))))
        val model = Model(modelId = "fixture")
        val unsafe = listOf(
            model.copy(providerOverwrite = other),
            model.copy(customHeaders = listOf(CustomHeader("Authorization", "fixture"))),
            model.copy(customBodies = listOf(CustomBody("model", JsonPrimitive("fixture")))),
        )
        for (entry in unsafe) {
            assertNull(allowedPendingNvidiaManagementEdit(settings, nvidia.copy(models = listOf(entry))))
            assertNull(allowedPendingNvidiaManagementEdit(settings, nvidia.copy(nvidiaAutoCandidates = listOf(entry))))
        }
    }

    @Test fun ownerLatencyUsesOnlyGenuineCompletedSuccesses() {
        fun row(id: String, duration: Long, outcome: NvidiaAttemptOutcome) =
            NvidiaAttemptEntry(id, "provider", "model", 100L, 100L + duration, outcome, true)
        val failed = row("failed", 200_000L, NvidiaAttemptOutcome.FAILED)
        val cancelled = row("cancel", 100_000L, NvidiaAttemptOutcome.CANCELLED)
        assertNull(ownerObservedLatency(listOf(failed, cancelled)))
        val actual = listOf(row("a", 100, NvidiaAttemptOutcome.SUCCEEDED),
            row("b", 300, NvidiaAttemptOutcome.SUCCEEDED),
            row("bad-clock", -1, NvidiaAttemptOutcome.SUCCEEDED), failed, cancelled)
        assertEquals(OwnerObservedLatency(2, 200L, 300L), ownerObservedLatency(actual))
    }

    @Test fun farmerConnectionCheckUsesAggregateActualProbeStateOnly() {
        assertEquals(FarmerConnectionSummary(FarmerConnectionPhase.NOT_CHECKED), farmerConnectionSummary(null))
        val discovering = ProbeScan<String>(running = true, discovering = true)
        assertEquals(FarmerConnectionPhase.DISCOVERING, farmerConnectionSummary(discovering).phase)
        val progress = ProbeScan(rows = listOf(ProbeRow("private-model", ProbeStatus.WORKING),
            ProbeRow("another-model", ProbeStatus.TESTING)), running = true)
        assertEquals(FarmerConnectionSummary(FarmerConnectionPhase.RUNNING, 1, 2), farmerConnectionSummary(progress))
        assertEquals(FarmerConnectionPhase.CANCELLED, farmerConnectionSummary(progress.copy(running = false, cancelled = true)).phase)
        assertEquals(FarmerConnectionPhase.AUTH_DENIED, farmerConnectionSummary(progress.copy(running = false,
            stopReason = ProbeStatus.AUTH_ERROR)).phase)
        assertEquals(FarmerConnectionPhase.RATE_LIMITED, farmerConnectionSummary(progress.copy(running = false,
            stopReason = ProbeStatus.RATE_LIMITED)).phase)
        assertEquals(FarmerConnectionPhase.DISCOVERY_FAILED, farmerConnectionSummary(discovering.copy(running = false,
            discovering = false, discoveryFailed = true)).phase)
        assertEquals(FarmerConnectionPhase.FINISHED, farmerConnectionSummary(ProbeScan<String>()).phase)
    }

    @Test fun explicitTransportRepairPreservesProviderCredentialsAndModelIdentities() {
        val foreign = ProviderSetting.OpenAI(baseUrl = "https://api.openai.com/v1")
        val model = Model(modelId = "fixture", providerOverwrite = foreign,
            customHeaders = listOf(CustomHeader("X-fixture", "fixture")),
            customBodies = listOf(CustomBody("model", JsonPrimitive("fixture"))))
        val nvidia = ProviderSetting.OpenAI(
            baseUrl = "https://integrate.api.nvidia.com/v1/chat/completions",
            chatCompletionsPath = "/legacy",
            useResponseApi = true,
            proxy = ProviderProxy.Http("example.invalid", 8080),
            apiKey = "fixture",
            apiKeyPool = listOf(ApiKeyEntry(key = "fixture-pool")),
            models = listOf(model),
            nvidiaAutoCandidates = listOf(model),
        )
        val settings = Settings(providers = listOf(foreign, nvidia))
        assertTrue(needsNvidiaTransportRepair(nvidia))
        assertNull(repairPreferredNvidiaTransport(settings, foreign.id))
        val repairedSettings = requireNotNull(repairPreferredNvidiaTransport(settings, nvidia.id))
        assertEquals(foreign, repairedSettings.providers[0])
        val repaired = repairedSettings.providers[1] as ProviderSetting.OpenAI
        assertEquals(nvidia.id, repaired.id)
        assertEquals(nvidia.apiKey, repaired.apiKey)
        assertEquals(nvidia.apiKeyPool, repaired.apiKeyPool)
        assertEquals(nvidia.models.map { it.id }, repaired.models.map { it.id })
        assertEquals(nvidia.nvidiaAutoCandidates.map { it.id }, repaired.nvidiaAutoCandidates.map { it.id })
        assertEquals("https://integrate.api.nvidia.com/v1", repaired.baseUrl)
        assertEquals(ProviderProxy.None, repaired.proxy)
        assertFalse(needsNvidiaTransportRepair(repaired))
        assertTrue(isAllowedNvidiaConnectionEdit(repaired, repaired.copy(name = "Ram Agro")))
    }
}
