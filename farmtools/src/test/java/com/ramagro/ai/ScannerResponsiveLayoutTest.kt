package com.ramagro.ai

import com.ramagro.ai.ui.screens.scannerViewfinderHeight
import com.ramagro.ai.ui.screens.stackScannerActions
import org.junit.Assert.*
import org.junit.Test

class ScannerResponsiveLayoutTest {
    @Test fun compactAndLargeFontLayoutsStackActions() {
        assertTrue(stackScannerActions(280f, 1f))
        assertTrue(stackScannerActions(360f, 1.5f))
        assertFalse(stackScannerActions(360f, 1f))
        assertFalse(stackScannerActions(720f, 1.5f))
    }
    @Test fun previewConstrainedAndResponsive() {
        assertEquals(236f, scannerViewfinderHeight(160f, 1f), 0.01f)
        assertEquals(420f, scannerViewfinderHeight(720f, 1f), 0.01f)
        assertTrue(scannerViewfinderHeight(320f, 1.8f) > scannerViewfinderHeight(320f, 1f))
    }
}
