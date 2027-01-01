package com.ramagro.ai

import org.junit.Assert.*
import org.junit.Test

class FarmInlineReplyStateTest {
    @Test fun hiddenReplyBecomesUnreadOnlyWhenItSettles() {
        val hidden = FarmInlineReplyState(FarmInlinePhase.Replying, "accepted", "question", collapsed = true)
        val streaming = hidden.showContent(FarmInlineContent("question", "partial", true))
        assertEquals(FarmInlinePhase.Replying, streaming.phase)
        assertFalse(streaming.unread)
        val complete = streaming.showContent(FarmInlineContent("question", "reply", false))
        assertEquals("accepted", complete.acceptedId)
        assertEquals(FarmInlinePhase.Available, complete.phase)
        assertTrue(complete.collapsed)
        assertTrue(complete.unread)
    }

    @Test fun visibleReplyDoesNotClaimUnreadAndEmptyCompletionIsHonest() {
        val visible = FarmInlineReplyState(FarmInlinePhase.Replying, "accepted", "question")
        val complete = visible.showContent(FarmInlineContent("question", "", false))
        assertEquals(FarmInlinePhase.NoReply, complete.phase)
        assertFalse(complete.unread)
        assertEquals("accepted", complete.acceptedId)
    }

    @Test fun lateStreamingEmissionCannotUndoExplicitStop() {
        val stopped = FarmInlineReplyState(FarmInlinePhase.Stopped, "accepted", "question", collapsed = true)
        val late = stopped.showContent(FarmInlineContent("question", "partial", true))
        assertEquals(FarmInlinePhase.Stopped, late.phase)
        assertFalse(late.busy)
        assertFalse(late.unread)
        assertEquals(stopped, late)
        assertEquals(stopped, late.showContent(FarmInlineContent("question", "late completion", false)))
    }

    @Test fun bubbleClampedToActualViewportEvenAfterResize() {
        assertEquals(0, farmBubblePosition(-.1f, 100f))
        assertEquals(100, farmBubblePosition(1.1f, 100f))
        assertEquals(20, farmBubblePosition(.5f, 40f))
        assertEquals(0, farmBubblePosition(1f, -20f))
        assertEquals(0, farmBubblePosition(Float.NaN, 100f))
        assertEquals(0, farmBubblePosition(.5f, Float.NaN))
    }
}
