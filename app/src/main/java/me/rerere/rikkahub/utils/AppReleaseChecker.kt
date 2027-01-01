package me.rerere.rikkahub.utils

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import me.rerere.common.platform.PlatformHttpClient
import me.rerere.common.platform.PlatformHttpRequest

internal sealed interface AppReleaseReadiness {
    data object Idle : AppReleaseReadiness
    data object Checking : AppReleaseReadiness
    data object Current : AppReleaseReadiness
    data object NoPublicRelease : AppReleaseReadiness
    data object Unavailable : AppReleaseReadiness
    data object Unverified : AppReleaseReadiness
    data class Listed(val versionCode: Int) : AppReleaseReadiness
}

/** Metadata-only. No browser URL from a response is ever opened, downloaded or installed. */
internal class AppReleaseChecker(
    private val client: PlatformHttpClient,
    private val installedVersionCode: Int,
    private val deviceAbis: List<String>,
    private val readLastAutomaticAttempt: () -> Long,
    private val writeLastAutomaticAttempt: (Long) -> Unit,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    private val lock = Mutex()
    private val mutableState = MutableStateFlow<AppReleaseReadiness>(AppReleaseReadiness.Idle)
    val state = mutableState.asStateFlow()
    private var lastManualAttempt = 0L

    suspend fun checkManually(): AppReleaseReadiness? = check(manual = true)

    suspend fun checkAutomatically(optedIn: Boolean): AppReleaseReadiness? =
        if (optedIn) check(manual = false) else null

    /** Return null on a duplicate or throttled check; never queue multiple requests. */
    private suspend fun check(manual: Boolean): AppReleaseReadiness? {
        if (!lock.tryLock()) return null
        val previous = mutableState.value
        try {
            val now = nowMillis()
            if (manual) {
                if (!AppReleasePolicy.isDue(now, lastManualAttempt, 10_000L)) return null
                lastManualAttempt = now
            } else {
                if (!AppReleasePolicy.isDue(now, readLastAutomaticAttempt(), 24 * 60 * 60_000L)) return null
                writeLastAutomaticAttempt(now)
            }
            mutableState.value = AppReleaseReadiness.Checking
            val result = withTimeoutOrNull(10_000L) { fetchRelease() } ?: AppReleaseReadiness.Unavailable
            mutableState.value = result
            return result
        } catch (cancelled: CancellationException) {
            mutableState.value = previous
            throw cancelled
        } catch (_: Exception) {
            mutableState.value = AppReleaseReadiness.Unavailable
            return AppReleaseReadiness.Unavailable
        } finally {
            lock.unlock()
        }
    }

    private suspend fun fetchRelease(): AppReleaseReadiness {
        val response = client.execute(
            PlatformHttpRequest(
                method = "GET",
                url = AppReleasePolicy.LATEST_API,
                headers = mapOf("Accept" to "application/vnd.github+json", "User-Agent" to "RamAgroAI-release-check"),
            ),
        )
        if (response.statusCode == 404) return AppReleaseReadiness.NoPublicRelease
        if (response.statusCode != 200) return AppReleaseReadiness.Unavailable
        if (response.body.size !in 2..1_000_000) return AppReleaseReadiness.Unverified

        val release = JsonInstant.decodeFromString(ListedRelease.serializer(), response.body.decodeToString())
        val code = AppReleasePolicy.versionCodeOrInvalid(release.tag)
        if (code < 1 || release.draft || release.prerelease) return AppReleaseReadiness.Unverified
        if (code <= installedVersionCode) return AppReleaseReadiness.Current
        val compatible = release.assets.any { asset ->
            deviceAbis.any { abi ->
                AppReleasePolicy.isEligibleAsset(release.tag, asset.name, asset.url, asset.size, asset.digest, abi)
            }
        }
        return if (compatible) AppReleaseReadiness.Listed(code) else AppReleaseReadiness.Unverified
    }

    @Serializable
    private data class ListedRelease(
        @SerialName("tag_name") val tag: String? = null,
        val draft: Boolean = true,
        val prerelease: Boolean = true,
        val assets: List<ListedAsset> = emptyList(),
    )

    @Serializable
    private data class ListedAsset(
        val name: String? = null,
        @SerialName("browser_download_url") val url: String? = null,
        val size: Long = 0L,
        val digest: String? = null,
    )
}
