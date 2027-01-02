package com.ramagro.ai

import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.ramagro.ai.ui.screens.*
import com.ramagro.ai.ui.theme.RamAgroTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class NaturalDashboardTest {
    @get:Rule val ui = createComposeRule()
    private val runner = InstrumentationRegistry.getInstrumentation()

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("farmEvidence") != "true") return
        ui.waitForIdle()
        val folder = File(runner.targetContext.cacheDir, "lastchat-farm-previews")
        folder.mkdirs()
        val image = requireNotNull(runner.uiAutomation.takeScreenshot())
        try {
            File(folder, "$name.png").outputStream().use {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { image.recycle() }
    }

    @Test fun bilingualEditorSavesOnlyTheSelectedVersion() {
        val prefs = runner.targetContext.getSharedPreferences("lesson_test", 0)
        prefs.edit().clear().commit()
        ui.setContent {
            var edits by remember { mutableStateOf(readLessons(prefs)) }
            RamAgroTheme { NaturalDashboard(prefs, edits, false, { edits = it }, {}) }
        }
        ui.onNodeWithTag("edit_Jeevamrit").assertIsDisplayed()
        capture("natural-admin")
        ui.onNodeWithTag("edit_Jeevamrit").performClick()
        ui.onNodeWithTag("lesson_field_0").assertIsDisplayed()
        capture("natural-editor")
        ui.onNodeWithTag("lesson_field_0").performTextReplacement("जीवामृत परिचय")
        ui.onNodeWithText("देखें").performClick()
        ui.onNodeWithText("जीवामृत परिचय").assertIsDisplayed()
        assertTrue(readLessons(prefs).isEmpty())
        ui.onNodeWithTag("lesson_save").performClick()
        ui.waitUntil(5000) { readLessons(prefs).isNotEmpty() }
        ui.waitForIdle()
        assertEquals(setOf("hi.Jeevamrit"), readLessons(prefs).keys)
        assertEquals("जीवामृत परिचय", readLessons(prefs).values.single().fields.first())
    }
}
