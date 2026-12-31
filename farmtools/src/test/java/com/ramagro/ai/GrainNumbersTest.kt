package com.ramagro.ai

import com.ramagro.ai.util.GrainNumbers
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.roundToInt

class GrainNumbersTest {
    private val bigha = 2529.285

    @Test fun seedWaterAndAreaPreserveExistingValidatedFormulas() {
        val result = GrainNumbers.seed(2.0, 40.0, 25.0, 85.0, bigha)
        val kg = 2 * bigha / 4046.8564 * 40
        val seeds = kg * 1000 * 25
        assertEquals(kg, requireNotNull(result.kg), 0.000001)
        assertEquals(seeds.roundToInt(), result.seeds)
        assertEquals((seeds * 0.85).roundToInt(), result.expectedPlants)
        assertEquals(60702.84, requireNotNull(GrainNumbers.water(2.0, 12.0, bigha).litres), 0.001)
        assertEquals(5058.57, requireNotNull(GrainNumbers.area(2.0, bigha).sqm), 0.001)
        assertEquals(0.0, requireNotNull(GrainNumbers.water(2.0, 0.0, bigha).litres), 0.0)
        assertEquals(0.0, requireNotNull(GrainNumbers.area(0.0, bigha).sqm), 0.0)
    }

    @Test fun invalidOrOverflowingInputsDoNotFabricateOutputsAndChartIsBounded() {
        assertNull(GrainNumbers.area(-1.0, bigha).sqm)
        assertNull(GrainNumbers.area(Double.NaN, bigha).sqm)
        assertNull(GrainNumbers.area(210001.0, bigha).sqm)
        assertNull(GrainNumbers.water(2.0, 1001.0, bigha).litres)
        assertNull(GrainNumbers.water(2.0, 1.0, Double.NaN).litres)
        assertNull(GrainNumbers.seed(2.0, -1.0, 25.0, 85.0, bigha).kg)
        assertNull(GrainNumbers.seed(210000.0, 1000.0, 10000.0, 85.0, bigha).seeds)
        assertNull(GrainNumbers.seed(2.0, 40.0, 25.0, 100.1, bigha).expectedPlants)
        assertNull(GrainNumbers.soilPh(14.1))
        assertEquals(0.5f, requireNotNull(GrainNumbers.fraction(5.0, 10.0)), 0.0f)
        assertNull(GrainNumbers.fraction(1.0, 0.0))
        assertNull(GrainNumbers.fraction(2.0, 1.0))
        assertNull(GrainNumbers.fraction(Double.NaN, 1.0))
    }
}
