package com.ramagro.ai

import com.ramagro.ai.data.seed.NaturalFarmingData
import com.ramagro.ai.ui.screens.LessonEdit
import com.ramagro.ai.ui.screens.lessonKey
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class LessonEditTest {
    @Test fun allLanguagesAndSectionsAreValid() {
        val keys = mutableSetOf<String>()
        for (topic in NaturalFarmingData.TOPICS) for (en in listOf(true, false)) {
            val draft = LessonEdit.original(topic, en).copy(hidden = true)
            assertTrue(keys.add(lessonKey(topic, en)))
            assertTrue(draft.valid())
            assertTrue(draft.matches(draft.fields.last()))
            assertEquals(draft, LessonEdit.decode(Json.encodeToString(draft)))
        }
    }
    @Test fun invalidRecordsCannotReplaceTheGuide() {
        assertNull(LessonEdit.decode("invalid"))
        assertNull(LessonEdit.decode("""{"fields":[]}"""))
        assertFalse(LessonEdit(List(6) { " " }).valid())
        assertFalse(LessonEdit(List(6) { "a".repeat(61) }).valid())
    }
}
