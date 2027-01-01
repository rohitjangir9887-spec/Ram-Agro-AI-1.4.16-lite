package com.ramagro.ai

import kotlin.math.roundToInt

data class FarmInlineContent(
    val question: String,
    val reply: String,
    val generating: Boolean,
)

enum class FarmInlinePhase { Idle, Preparing, Replying, Available, NoReply, NeedsSetup, Failed, Stopped }

data class FarmInlineReplyState(
    val phase: FarmInlinePhase = FarmInlinePhase.Idle,
    val acceptedId: String? = null,
    val question: String = "",
    val reply: String = "",
    val collapsed: Boolean = false,
    val unread: Boolean = false,
) {
    val active get() = phase != FarmInlinePhase.Idle
    val busy get() = phase == FarmInlinePhase.Preparing || phase == FarmInlinePhase.Replying
    val hasThread get() = acceptedId != null

    internal fun showContent(content: FarmInlineContent): FarmInlineReplyState {
        // Ignore late provider emissions after the user explicitly stopped this turn.
        if (phase == FarmInlinePhase.Stopped) return this
        val next = when {
            content.generating -> FarmInlinePhase.Replying
            content.reply.isNotBlank() -> FarmInlinePhase.Available
            else -> FarmInlinePhase.NoReply
        }
        return copy(
            question = content.question.ifBlank { question },
            reply = content.reply,
            phase = next,
            unread = collapsed && (unread || (busy && !content.generating)),
        )
    }
}

/** Pure placement bounds in normalized screen coordinates; survives rotation without off-screen drift. */
internal fun farmBubblePosition(fraction: Float, roomPx: Float): Int =
    ((fraction.takeIf { it.isFinite() } ?: 0f).coerceIn(0f, 1f) *
        (roomPx.takeIf { it.isFinite() } ?: 0f).coerceAtLeast(0f)).roundToInt()
