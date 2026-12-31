package me.rerere.rikkahub.ui.pages.onboarding

import android.app.Application
import me.rerere.ai.provider.ApiKeyEntry
import me.rerere.ai.provider.SubscriptionAccountType
import me.rerere.ai.provider.buildEffectiveApiKeyPool
import me.rerere.ai.util.SmartKeyRoulette
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.isNvidiaAuto
import me.rerere.ai.provider.isNvidiaNim
import me.rerere.rikkahub.data.datastore.DEFAULT_PROVIDERS
import me.rerere.rikkahub.data.datastore.Settings
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NvidiaDirectOnboardingTest {
    @Test fun savesKeyOnExistingSeedWithoutChangingVirtualModelId() {
        val seed = DEFAULT_PROVIDERS.filterIsInstance<ProviderSetting.OpenAI>().first { it.isNvidiaNim() }
        val old = ApiKeyEntry(name = "Existing", key = "synthetic-old")
        val current = Settings(providers = listOf(seed.copy(apiKeyPool = listOf(old))))
        val saved = current.withOnboardingNvidiaKey("synthetic-test")
        val provider = saved.providers.single() as ProviderSetting.OpenAI
        assertTrue(saved.setupCompleted)
        assertEquals(seed.id, provider.id)
        assertEquals(seed.models.first { it.isNvidiaAuto() }.id, saved.chatModelId)
        assertEquals(old.copy(enabled = false), provider.apiKeyPool[1])
        assertEquals("synthetic-test", provider.apiKeyPool[0].key)
        assertFalse(provider.apiKeyPool[0].exportable)
        assertEquals(saved.chatModelId, saved.titleModelId)
    }

    @Test fun aNewKeyDoesNotDeleteExistingProviderRecords() {
        val legacy = ProviderSetting.OpenAI(name = "Legacy stored record")
        val current = Settings(providers = listOf(legacy))
        val saved = current.withOnboardingNvidiaKey("synthetic-test")
        assertEquals(legacy, saved.providers.first())
        assertTrue(saved.providers.last().isNvidiaNim())
        assertTrue(saved.setupCompleted)
    }

    @Test fun retainedSubscriptionCannotReceiveOrdinaryNvidiaKeyOrBeOverwritten() {
        val seed = DEFAULT_PROVIDERS.filterIsInstance<ProviderSetting.OpenAI>().first { it.isNvidiaNim() }
        val legacy = seed.copy(subscriptionAccount = SubscriptionAccountType.CHATGPT, apiKeyPool = listOf(ApiKeyEntry(name = "Legacy", key = "fixture-legacy")))
        val saved = Settings(providers = listOf(legacy)).withOnboardingNvidiaKey("fixture-new")
        assertEquals(legacy, saved.providers.first())
        assertEquals(2, saved.providers.size)
        val actual = saved.providers.last() as ProviderSetting.OpenAI
        assertNull(actual.subscriptionAccount)
        assertTrue(actual.isNvidiaNim())
        assertNotEquals(legacy.id, actual.id)
        assertEquals("fixture-new", actual.apiKeyPool.single().key)
        assertEquals(actual.models.single { it.isNvidiaAuto() }.id, saved.chatModelId)
        assertFalse(legacy.models.any { it.id == saved.chatModelId })
    }
    @Test fun newDirectKeyReplacesStickySelectionButRetainsExistingPoolRecords() {
        val seed = DEFAULT_PROVIDERS.filterIsInstance<ProviderSetting.OpenAI>().first { it.isNvidiaNim() }
        val old = ApiKeyEntry(name = "Old active entry", key = "synthetic-old", exportable = false)
        val other = ApiKeyEntry(name = "Old secondary entry", key = "synthetic-secondary")
        val before = seed.copy(apiKeyPool = listOf(old, other))
        val router = SmartKeyRoulette()
        // Establish a sticky selected key before the explicit replacement.
        assertEquals(old.id, router.next(before.buildEffectiveApiKeyPool(), before.id, before.keyPoolConfig).id)
        val saved = Settings(providers = listOf(before)).withOnboardingNvidiaKey("synthetic-test")
        val after = saved.providers.single() as ProviderSetting.OpenAI
        assertEquals(listOf(old.copy(enabled = false), other.copy(enabled = false)), after.apiKeyPool.drop(1))
        assertEquals(listOf(old, other), before.apiKeyPool)
        assertEquals(1, after.apiKeyPool.count { it.enabled })
        val candidates = after.buildEffectiveApiKeyPool()
        assertEquals(1, candidates.size)
        assertEquals(after.apiKeyPool.first().id, candidates.single().id)
        repeat(3) {
            assertEquals(after.apiKeyPool.first().id, router.next(candidates, after.id, after.keyPoolConfig).id)
        }
    }

    @Test fun savingFirstLaunchKeyCanDeferCompletionUntilPermissionSummary() {
        val seed = DEFAULT_PROVIDERS.filterIsInstance<ProviderSetting.OpenAI>().first { it.isNvidiaNim() }
        val saved = Settings(setupCompleted = false, providers = listOf(seed))
            .withOnboardingNvidiaKey("synthetic-test", completeSetup = false)
        assertFalse(saved.setupCompleted)
        assertEquals("synthetic-test", (saved.providers.single() as ProviderSetting.OpenAI).apiKeyPool.first().key)
        assertTrue(saved.copy(setupCompleted = true)
            .withOnboardingNvidiaKey("another-test", completeSetup = false).setupCompleted)
    }
}
