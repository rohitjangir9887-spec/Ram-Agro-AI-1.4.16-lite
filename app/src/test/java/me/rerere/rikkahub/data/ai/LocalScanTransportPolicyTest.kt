package me.rerere.rikkahub.data.ai

import org.junit.Assert.*
import org.junit.Test

class LocalScanTransportPolicyTest {
    private val original = "11111111-1111-1111-1111-111111111111"
    private val fork = "22222222-2222-2222-2222-222222222222"

    @Test fun explicitSameReceiptAndOwnerAreRequiredForMarkedImage() {
        assertFalse(localScanTransportAllowed(setOf(original), original, true, false, true))
        assertFalse(localScanTransportAllowed(setOf(original), original, false, true, true))
        assertFalse(localScanTransportAllowed(setOf(original), fork, true, true, true))
        assertFalse(localScanTransportAllowed(setOf(original), null, false, true, true))
        assertFalse(localScanTransportAllowed(setOf(original), original, true, true, false))
        assertTrue(localScanTransportAllowed(setOf(original), original, true, true, true))
        assertFalse(localScanTransportAllowed(setOf(original, fork), fork, true, false, true))
        assertTrue(localScanTransportAllowed(setOf(original, fork), fork, true, true, true))
    }

    @Test fun durableGateCoversMissingMarkerAndRejectsCopiedAttachment() {
        assertFalse(localScanTransportAllowed(emptySet(), original, true, false, true))
        assertFalse(localScanTransportAllowed(emptySet(), fork, false, true, false))
        assertTrue(localScanTransportAllowed(emptySet(), original, true, true, true))
        assertTrue(localScanTransportAllowed(emptySet(), fork, false, true, true))
    }
}
