package com.ramagro.ai.util

import kotlin.math.roundToInt

/** The calculators use only entered values and the user's configured local bigha size. */
internal object GrainNumbers {
    data class Seed(val area: Double?, val rate: Double?, val perGram: Double?, val germination: Double?,
                    val kg: Double?, val seeds: Int?, val expectedPlants: Int?)
    data class Water(val area: Double?, val depthMm: Double?, val litres: Double?)
    data class Area(val bigha: Double?, val sqm: Double?)

    private fun unit(value: Double): Double? = value.takeIf { it.isFinite() && it in 500.0..10000.0 }
    private fun field(value: Double?): Double? = value?.takeIf { it.isFinite() && it > 0 && it <= 210000 }

    fun seed(bigha: Double?, kgPerAcre: Double?, seedsPerGram: Double?, germination: Double?, sqmPerBigha: Double): Seed {
        val area = field(bigha)
        val rate = kgPerAcre?.takeIf { it.isFinite() && it > 0 && it <= 1000 }
        val perGram = seedsPerGram?.takeIf { it.isFinite() && it > 0 && it <= 10000 }
        val germ = germination?.takeIf { it.isFinite() && it in 0.0..100.0 }
        val acres = area?.let { a -> unit(sqmPerBigha)?.let { a * it / 4046.8564 } }
        val kg = acres?.let { a -> rate?.let { a * it } }
        val count = kg?.let { k -> perGram?.let { k * 1000.0 * it } }
            ?.takeIf { it.isFinite() && it in 0.0..Int.MAX_VALUE.toDouble() }
        return Seed(area, rate, perGram, germ, kg, count?.roundToInt(),
            count?.let { n -> germ?.let { (n * it / 100.0).roundToInt() } })
    }

    fun water(bigha: Double?, depthMm: Double?, sqmPerBigha: Double): Water {
        val area = field(bigha)
        val depth = depthMm?.takeIf { it.isFinite() && it in 0.0..1000.0 }
        val litres = area?.let { a -> depth?.let { d -> unit(sqmPerBigha)?.let { d * it * a } } }
        return Water(area, depth, litres)
    }

    fun area(bigha: Double?, sqmPerBigha: Double): Area {
        val input = bigha?.takeIf { it.isFinite() && it in 0.0..210000.0 }
        return Area(input, input?.let { b -> unit(sqmPerBigha)?.let { b * it } })
    }

    fun soilPh(value: Double?): Double? = value?.takeIf { it.isFinite() && it in 0.0..14.0 }

    /** Use only comparable quantities in the same unit; labels retain exact actual values. */
    fun fraction(value: Double, scale: Double): Float? =
        if (value.isFinite() && scale.isFinite() && value >= 0 && scale > 0 && value <= scale)
            (value / scale).toFloat() else null
}
