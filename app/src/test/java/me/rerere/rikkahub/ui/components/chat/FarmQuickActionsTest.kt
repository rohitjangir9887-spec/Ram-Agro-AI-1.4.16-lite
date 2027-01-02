package me.rerere.rikkahub.ui.components.chat

import org.junit.Assert.*
import org.junit.Test

class FarmQuickActionsTest {
    @Test fun ratesArePerQuintalAndDeductionsAreTotals() {
        assertEquals("24650.00", netSale("10", "2500", "350"))
        assertEquals("1249.51", netSale("0.5", "2500.01", "0.50"))
        assertEquals("-5.00", netSale("1", "10", "15"))
        for (bad in listOf("", "0", "-1", "NaN", "3e9", "1,000")) {
            assertNull(netSale(bad, "10", "0"))
        }
        assertNull(netSale("10", "3", "-1"))
    }

    @Test fun matchesOnlyOnePublicCropWithoutUsingUserTextAsQuery() {
        assertEquals("Triticum aestivum", pictureTopic("सीकर में गेहूँ की पत्तियाँ"))
        assertEquals("Oryza sativa", pictureTopic("Paddy crop"))
        assertNull(pictureTopic("wheat or rice"))
        assertEquals("Spodoptera frugiperda", pictureTopic("Possible Spodoptera frugiperda"))
        assertNull(pictureTopic("Wheat or Spodoptera frugiperda"))
        assertNull(pictureTopic("Possible Aloe vera or Spodoptera frugiperda"))
        assertNull(pictureTopic("Wheat or Aloe vera or Spodoptera frugiperda"))
        assertNull(pictureTopic("price data"))
        assertNull(pictureTopic("private address"))
    }
}
