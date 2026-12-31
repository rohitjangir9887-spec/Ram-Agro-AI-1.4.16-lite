package com.ramagro.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class FarmPermissionRoutingTest {
    @Test fun actualAndroidGrantAlwaysTakesDirectPath() {
        for (embedded in listOf(false, true)) {
            for (attempted in listOf(false, true)) {
                assertEquals(FarmPermissionAction.USE_GRANTED, farmPermissionAction(true, embedded, attempted))
            }
        }
    }

    @Test fun skippedEmbeddedPermissionCanBeRequestedOnExplicitFeatureTap() {
        assertEquals(FarmPermissionAction.REQUEST_RUNTIME, farmPermissionAction(false, true, false))
        assertEquals(FarmPermissionAction.OPEN_SETTINGS, farmPermissionAction(false, true, true))
        assertEquals(FarmPermissionAction.REQUEST_RUNTIME, farmPermissionAction(false, true, true, canRequestAgain = true))
    }

    @Test fun standaloneExplicitFirstRequestRemainsAvailable() {
        assertEquals(FarmPermissionAction.REQUEST_RUNTIME, farmPermissionAction(false, false, false))
        assertEquals(FarmPermissionAction.OPEN_SETTINGS, farmPermissionAction(false, false, true))
    }
    @Test fun preciseLocationUsesItsOwnLedgerAndNeverTreatsApproximateAsPrecise() {
        org.junit.Assert.assertNotEquals("location", PRECISE_FIELD_LOCATION_LEDGER_KEY)
        // Coarse-only permission is represented by preciseGranted=false, even if weather works.
        assertEquals(FarmPermissionAction.REQUEST_RUNTIME, preciseFieldPermissionAction(false, false, false))
        assertEquals(FarmPermissionAction.REQUEST_RUNTIME, preciseFieldPermissionAction(false, true, true))
        assertEquals(FarmPermissionAction.OPEN_SETTINGS, preciseFieldPermissionAction(false, true, false))
        assertEquals(FarmPermissionAction.USE_GRANTED, preciseFieldPermissionAction(true, true, false))
    }
}
