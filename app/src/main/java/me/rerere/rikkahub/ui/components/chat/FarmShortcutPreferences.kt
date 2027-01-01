package me.rerere.rikkahub.ui.components.chat

private val farmShortcutKeys = setOf("market", "natural", "notice", "remind", "photo")

/** Old or damaged cosmetic preferences must never prevent opening Home. */
internal fun readHiddenFarmShortcuts(read: () -> Set<String>?): Set<String> = try {
    read().orEmpty().filterTo(mutableSetOf()) { it in farmShortcutKeys }
} catch (_: RuntimeException) {
    emptySet()
}

/** Return actual persistence success, without clearing unrelated preferences. */
internal fun saveHiddenFarmShortcuts(hidden: Set<String>, write: (Set<String>) -> Boolean): Boolean = try {
    write(hidden.filterTo(mutableSetOf()) { it in farmShortcutKeys })
} catch (_: RuntimeException) {
    false
}
