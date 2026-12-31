package me.rerere.rikkahub.data.ai.tools

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
class LocalToolsHelperTest {
    // Scheduled message and notification tool json tests

    @Test
    fun `own active notification selection excludes other apps and sorts newest first`() {
        data class Entry(val pkg: String, val time: Long)
        val entries = listOf(Entry("own", 1), Entry("outside", 5), Entry("own", 3))
        assertEquals(listOf(Entry("own", 3), Entry("own", 1)),
            ownActiveNotificationItems(entries, "own", 20, { it.pkg }, { it.time }))
        assertEquals(listOf(Entry("own", 3)),
            ownActiveNotificationItems(entries, "own", -5, { it.pkg }, { it.time }))
        assertEquals(emptyList<Entry>(),
            ownActiveNotificationItems(entries, "unrelated", 100, { it.pkg }, { it.time }))
        val many = (1L..50L).map { Entry("own", it) }
        assertEquals((50L downTo 31L).map { Entry("own", it) },
            ownActiveNotificationItems(many, "own", 1000, { it.pkg }, { it.time }))
    }


    @Test
    fun `scheduledMessageToolJson preserves success response shape`() {
        val json = scheduledMessageToolJson(
            ScheduledLocalToolMessage(
                status = "success",
                scheduledAt = "2026-06-18T10:15:30Z",
                workName = "scheduled-message-work",
            )
        )

        assertEquals("success", json["status"]?.jsonPrimitive?.content)
        assertEquals("2026-06-18T10:15:30Z", json["scheduled_at"]?.jsonPrimitive?.content)
        assertEquals("scheduled-message-work", json["work_name"]?.jsonPrimitive?.content)
    }

    @Test
    fun `notificationsToolJson preserves notification list response shape`() {
        val json = notificationsToolJson(
            listOf(
                LocalToolNotificationSnapshot(
                    packageName = "com.example",
                    title = "Title",
                    content = "Content",
                    postTime = 123L,
                )
            )
        )
        val first = json["notifications"]?.jsonArray?.first()

        assertEquals("com.example", first?.jsonObject?.get("package")?.jsonPrimitive?.content)
        assertEquals("Title", first?.jsonObject?.get("title")?.jsonPrimitive?.content)
        assertEquals("Content", first?.jsonObject?.get("content")?.jsonPrimitive?.content)
        assertEquals("123", first?.jsonObject?.get("time")?.jsonPrimitive?.content)
    }
}
