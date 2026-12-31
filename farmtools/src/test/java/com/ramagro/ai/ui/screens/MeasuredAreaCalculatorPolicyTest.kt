package com.ramagro.ai.ui.screens

import com.ramagro.ai.data.model.FieldAreaResult
import com.ramagro.ai.data.model.GeoPoint
import com.ramagro.ai.util.GeoMath
import org.junit.Assert.*
import org.junit.Test

class MeasuredAreaCalculatorPolicyTest {
    @Test fun validFieldCanTransferAreaButInvalidCrossingCannot() {
        val valid = listOf(GeoPoint(27.0, 75.0), GeoPoint(27.0, 75.001),
            GeoPoint(27.001, 75.001), GeoPoint(27.001, 75.0))
        val crossed = listOf(valid[0], valid[2], valid[1], valid[3])
        val actual = GeoMath.validatePolygon(valid, "en")
        val crossing = GeoMath.validatePolygon(crossed, "en")
        assertTrue(actual.isValid)
        assertFalse(crossing.isValid)
        val positive = FieldAreaResult(1000, 1000 / 4046.8564, .1, .4)
        assertTrue(canUseMeasuredAreaForCalculator(actual, positive))
        // Even a nonzero estimated area must never route if the polygon is invalid.
        assertFalse(canUseMeasuredAreaForCalculator(crossing, positive))
        assertFalse(canUseMeasuredAreaForCalculator(actual, positive.copy(sqm = 0)))
        assertFalse(canUseMeasuredAreaForCalculator(actual, positive.copy(acre = Double.NaN)))
    }
}
