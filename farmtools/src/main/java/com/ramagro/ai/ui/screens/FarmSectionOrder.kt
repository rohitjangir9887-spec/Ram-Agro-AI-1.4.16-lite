package com.ramagro.ai.ui.screens

/**
 * All Farm aliases open one lazy list. A direct map launch places that *same* map
 * first rather than presenting the farms form followed by asynchronous scrolling.
 * The row counts include the section header and the existing empty/form rows.
 */
internal data class FarmSectionOrder(val farms: Int, val diary: Int, val map: Int) {
    companion object {
        fun of(mapFirst: Boolean, diaryFirst: Boolean, farmCount: Int, diaryCount: Int): FarmSectionOrder {
            val farmRows = 3 + farmCount.coerceAtLeast(1)
            val diaryRows = 2 + diaryCount.coerceAtLeast(1)
            val first = 1 + if (mapFirst) 1 else 0 // section navigation + optional first map
            return FarmSectionOrder(
                farms = first + if (diaryFirst) diaryRows else 0,
                diary = first + if (diaryFirst) 0 else farmRows,
                map = if (mapFirst) 1 else 1 + farmRows + diaryRows,
            )
        }
    }
}
