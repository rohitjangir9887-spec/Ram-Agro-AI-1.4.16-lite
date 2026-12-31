package com.ramagro.ai

import java.util.Locale

/** User-supplied arithmetic only: no ingredient ratios, dosage or field recommendation. */
internal data class NaturalQuantity(val acres: Double, val rate: Double, val unit: String) {
    val total: Double get() = acres * rate
    fun summary(): String = "Current on-device natural farming calculation, user-selected inputs: " +
        String.format(Locale.US, "%.6f acres × %.6f %s/acre = %.6f %s.", acres, rate, unit, total, unit) +
        " Arithmetic only, not a recommended dose. No farm name, boundary, exact location or notes shared."
    companion object {
        fun parse(area: String, rate: String, unit: String): NaturalQuantity? {
            val acres = area.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 && it <= 100000 } ?: return null
            val amount = rate.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 && it <= 100000 } ?: return null
            if (unit !in setOf("L", "kg")) return null
            return NaturalQuantity(acres, amount, unit)
        }
    }
}
