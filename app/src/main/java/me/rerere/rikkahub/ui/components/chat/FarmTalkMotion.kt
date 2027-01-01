package me.rerere.rikkahub.ui.components.chat

/** Cosmetic speech-button motion only; disabling it never hides the button or waveform. */
internal fun farmTalkMotionAllowed(
    parentMotion: Boolean,
    visible: Boolean,
    windowFocused: Boolean,
    powerSaver: Boolean,
): Boolean = parentMotion && visible && windowFocused && !powerSaver
