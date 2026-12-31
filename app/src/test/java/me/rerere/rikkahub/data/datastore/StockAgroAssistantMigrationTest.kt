package me.rerere.rikkahub.data.datastore

import android.app.Application
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.Avatar
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.uuid.Uuid

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class StockAgroAssistantMigrationTest {
    private val current = DEFAULT_ASSISTANTS.single()
    private val stock = current.copy(name = "Generical", systemPrompt = LEGACY_GENERICAL_SYSTEM_PROMPT,
        avatar = Avatar.Animated.defaultGenerical(), enableMemory = true, enableGenerativeUi = true)
    @Test fun stockProfileChangesOnlyIdentityFieldsAndKeepsStableId() {
        val before = Settings(assistantId = stock.id, assistants = listOf(stock))
        val after = before.migrateStockAgroAssistant()
        assertEquals(DEFAULT_ASSISTANT_ID, after.assistantId)
        assertEquals(stock.copy(name = AGRO_ASSISTANT_NAME, systemPrompt = AGRO_ASSISTANT_PROMPT, avatar = AGRO_ASSISTANT_AVATAR), after.assistants.single())
        assertTrue(after.assistants.single().enableMemory)
        assertEquals(after, after.migrateStockAgroAssistant())
    }
    @Test fun customizedOrNonBuiltInProfilesAreNotMigrated() {
        val custom = listOf(stock.copy(id = Uuid.random()), stock.copy(name = "My farmer"),
            stock.copy(systemPrompt = "My own instructions"), stock.copy(avatar = Avatar.Emoji("🌱")),
            stock.copy(avatar = Avatar.Animated.defaultGenerical("heart")))
        for (assistant in custom) {
            val before = Settings(assistants = listOf(assistant))
            assertSame(before, before.migrateStockAgroAssistant())
        }
    }
    @Test fun exactPriorAgroPromptGetsConciseAnswerGuidanceWithoutChangingUserProfiles() {
        val previous = current.copy(systemPrompt = LEGACY_AGRO_ASSISTANT_PROMPT,
            enableMemory = true)
        val before = Settings(assistants = listOf(previous))
        val migrated = before.migrateStockAgroAssistant()
        assertEquals(previous.copy(systemPrompt = AGRO_ASSISTANT_PROMPT), migrated.assistants.single())
        assertTrue(migrated.assistants.single().systemPrompt.contains("Start with the direct useful answer"))
        assertSame(migrated, migrated.migrateStockAgroAssistant())
        for (custom in listOf(previous.copy(systemPrompt = "My own instructions"),
            previous.copy(name = "My farmer"), previous.copy(avatar = Avatar.Emoji("🌱")),
            previous.copy(id = Uuid.random()))) {
            val settings = Settings(assistants = listOf(custom))
            assertSame(settings, settings.migrateStockAgroAssistant())
        }
    }
    @Test fun newDefaultAndLegacyStockPictureUseExistingAppArtwork() {
        assertEquals("AGRO AI", current.name)
        assertEquals(DEFAULT_ASSISTANT_ID, current.id)
        assertEquals(Avatar.Resource(R.mipmap.ic_launcher_lastchat_foreground), current.avatar)
        assertFalse(current.systemPrompt.contains("LastChat"))
        assertFalse(current.systemPrompt.contains("{{user}}"))
        val old = stock.copy(avatar = Avatar.Resource(R.drawable.default_generical_pfp))
        assertEquals(AGRO_ASSISTANT_AVATAR, Settings(assistants = listOf(old)).migrateStockAgroAssistant().assistants.single().avatar)
        val dummy = Settings(init = true, assistants = listOf(stock))
        assertSame(dummy, dummy.migrateStockAgroAssistant())
    }
}
