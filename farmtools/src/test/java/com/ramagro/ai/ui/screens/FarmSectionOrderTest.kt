package com.ramagro.ai.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class FarmSectionOrderTest {
    @Test fun directMapKeepsOneStableFirstSectionEvenAfterFarmOrDiaryHydrates() {
        assertEquals(FarmSectionOrder(2, 6, 1), FarmSectionOrder.of(true, false, 0, 0))
        assertEquals(1, FarmSectionOrder.of(true, false, 48, 32).map)
        assertEquals(1, FarmSectionOrder.of(true, true, 48, 32).map)
    }

    @Test fun mapStaysLastOnFarmsAndDiaryEntryButSectionIndicesRemainCorrect() {
        assertEquals(FarmSectionOrder(1, 8, 15), FarmSectionOrder.of(false, false, 4, 5))
        assertEquals(FarmSectionOrder(8, 1, 15), FarmSectionOrder.of(false, true, 4, 5))
    }
}
