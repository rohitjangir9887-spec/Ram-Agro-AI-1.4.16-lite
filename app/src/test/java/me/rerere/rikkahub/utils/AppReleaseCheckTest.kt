package me.rerere.rikkahub.utils

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import kotlinx.serialization.json.Json
import me.rerere.common.platform.PlatformHttpClient
import me.rerere.common.platform.PlatformHttpRequest
import me.rerere.common.platform.PlatformHttpResponse
import me.rerere.common.platform.PlatformServerEvent
import me.rerere.rikkahub.data.datastore.DisplaySetting
import org.junit.Assert.*
import org.junit.Test

class AppReleaseCheckTest {
    private val tag = "v1.4.16-lite-v53"
    private val name = "RamAgroAI_1.4.16-lite_stable-arm64-v8a-release.apk"
    private val url = "${AppReleasePolicy.RELEASE_HISTORY}/download/$tag/$name"
    private val digest = "sha256:" + "a".repeat(64)

    @Test fun strictVersionsAndMetadata() {
        assertEquals(53, AppReleasePolicy.versionCodeOrInvalid(tag))
        listOf("v1.4.16-lite", "1.4.16", "v53", "v1.4.16-lite-v00053", "v1.4.16-lite-v9999999999",
            "v1.4.16-lite-v53-beta", "v1.4.16-lite-v0").forEach {
            assertEquals(it, -1, AppReleasePolicy.versionCodeOrInvalid(it))
        }
        assertTrue(AppReleasePolicy.isEligibleAsset(tag, name, url, 41_000_000L, digest, "arm64-v8a"))
        assertFalse(AppReleasePolicy.isEligibleAsset(tag, name, url, 41_000_000L, digest, "x86_64"))
        assertFalse(AppReleasePolicy.isEligibleAsset(tag, name, url + "?redirect=bad", 41_000_000L, digest, "arm64-v8a"))
        assertFalse(AppReleasePolicy.isEligibleAsset(tag, name, url, 110_000_001L, digest, "arm64-v8a"))
        assertFalse(AppReleasePolicy.isEligibleAsset(tag, name, url, 41_000_000L, null, "arm64-v8a"))
        assertFalse(AppReleasePolicy.isEligibleAsset(tag, name, url.replace("https://", "http://"), 41_000_000L, digest, "arm64-v8a"))
        assertFalse(AppReleasePolicy.isEligibleAsset(tag, name, url.replace("github.com/", "github.com.attacker.invalid/"), 41_000_000L, digest, "arm64-v8a"))
        assertFalse(AppReleasePolicy.isEligibleAsset(tag, "../$name", url, 41_000_000L, digest, "arm64-v8a"))
        assertFalse(AppReleasePolicy.isDue(20_000L, 15_000L, 10_000L))
        assertTrue(AppReleasePolicy.isDue(15_000L, 20_000L, 10_000L))
    }

    @Test fun legacyDefaultDoesNotGrantAutomaticConsent() {
        val old = Json.decodeFromString(DisplaySetting.serializer(), """{"checkForUpdates":true}""")
        assertFalse(old.farmerUpdateCheckOptIn)
        val enabled = old.copy(farmerUpdateCheckOptIn = true)
        val roundTrip = Json.decodeFromString(DisplaySetting.serializer(), Json.encodeToString(DisplaySetting.serializer(), enabled))
        assertTrue(roundTrip.farmerUpdateCheckOptIn)
        assertFalse(DisplaySetting().farmerUpdateCheckOptIn)
    }

    private fun release(tag: String = this.tag, assetUrl: String = url, draft: Boolean = false) =
        """{"tag_name":"$tag","draft":$draft,"prerelease":false,"assets":[{"name":"$name","browser_download_url":"$assetUrl","size":41000000,"digest":"$digest"}]}"""

    private class FakeClient(var response: PlatformHttpResponse) : PlatformHttpClient {
        var count = 0
        var delayMs = 0L
        override suspend fun execute(request: PlatformHttpRequest): PlatformHttpResponse {
            count++
            if (delayMs > 0) delay(delayMs)
            assertEquals(AppReleasePolicy.LATEST_API, request.url)
            assertEquals("GET", request.method)
            assertNull(request.body)
            assertFalse(request.headers.keys.any { it.equals("Authorization", ignoreCase = true) })
            return response
        }
        override fun streamEvents(request: PlatformHttpRequest): Flow<PlatformServerEvent> = emptyFlow()
    }

    @Test fun consentManualCheckAndBoundedAutomaticCadence() = runTest {
        val client = FakeClient(PlatformHttpResponse(200, body = release().encodeToByteArray()))
        var now = 1_000_000L
        var lastAutomatic = 0L
        val checker = AppReleaseChecker(client, 52, listOf("arm64-v8a"), { lastAutomatic }, { lastAutomatic = it }, { now })
        assertNull(checker.checkAutomatically(false))
        assertEquals(0, client.count)
        assertEquals(AppReleaseReadiness.Listed(53), checker.checkManually())
        assertEquals(1, client.count)
        assertNull(checker.checkManually())
        assertEquals(0L, lastAutomatic)
        assertEquals(AppReleaseReadiness.Listed(53), checker.checkAutomatically(true))
        assertEquals(2, client.count)
        assertEquals(now, lastAutomatic)
        assertNull(checker.checkAutomatically(true))
        now += 86_400_000L
        assertEquals(AppReleaseReadiness.Listed(53), checker.checkAutomatically(true))
        assertEquals(3, client.count)
    }

    @Test fun noReleaseInvalidMetadataOrNetworkErrorNeverClaimUpdate() = runTest {
        val client = FakeClient(PlatformHttpResponse(404))
        var now = 1_000_000L
        val checker = AppReleaseChecker(client, 52, listOf("arm64-v8a"), { 0L }, {}, { now })
        assertEquals(AppReleaseReadiness.NoPublicRelease, checker.checkManually())
        fun response(code: Int, body: String = "") { now += 10_000L; client.response = PlatformHttpResponse(code, body = body.encodeToByteArray()) }
        response(200, release(draft = true))
        assertEquals(AppReleaseReadiness.Unverified, checker.checkManually())
        response(200, release(assetUrl = "https://other.invalid/app.apk"))
        assertEquals(AppReleaseReadiness.Unverified, checker.checkManually())
        response(200, release(tag = "v1.4.16-lite-v52"))
        assertEquals(AppReleaseReadiness.Current, checker.checkManually())
        response(429)
        assertEquals(AppReleaseReadiness.Unavailable, checker.checkManually())
        response(200, "{malformed")
        assertEquals(AppReleaseReadiness.Unavailable, checker.checkManually())
    }
    @Test fun timeoutAndCancelledRequestLeaveNoSpinnerOrDuplicate() = runTest {
        val client = FakeClient(PlatformHttpResponse(200, body = release().encodeToByteArray()))
        var now = 1_000_000L
        val checker = AppReleaseChecker(client, 52, listOf("arm64-v8a"), { 0L }, {}, { now })
        client.delayMs = 30_000L
        assertEquals(AppReleaseReadiness.Unavailable, checker.checkManually())
        assertEquals(AppReleaseReadiness.Unavailable, checker.state.value)
        now += 10_000L
        val pending = launch { checker.checkManually() }
        runCurrent()
        assertEquals(AppReleaseReadiness.Checking, checker.state.value)
        assertNull(checker.checkManually())
        pending.cancelAndJoin()
        assertEquals(AppReleaseReadiness.Unavailable, checker.state.value)
        assertEquals(2, client.count)
    }
}
