package com.ramagro.ai

import com.ramagro.ai.ui.screens.DirectoryChoices
import com.ramagro.ai.ui.screens.FarmToolCatalog
import org.junit.Assert.*
import org.junit.Test

class FarmDirectoryChoicesTest {
    @Test fun localNamesDoNotChangeTargetsOrOriginalSearchTerms() {
        val list = DirectoryChoices(setOf("token"), mapOf("natural" to "My crops")).visible(true)
        assertFalse(list.any { it.route == "token" })
        val renamed = list.single { it.route == "natural" }
        assertTrue(renamed.matches("my crops"))
        assertTrue(renamed.matches("natural"))
        assertEquals(FarmToolCatalog.items, DirectoryChoices().visible(false))
    }
}
