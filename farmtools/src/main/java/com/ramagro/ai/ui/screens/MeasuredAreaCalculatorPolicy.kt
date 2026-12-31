package com.ramagro.ai.ui.screens

import com.ramagro.ai.data.model.FieldAreaResult
import com.ramagro.ai.data.model.PolygonValidationResult

/** A positive arithmetic estimate does not make an invalid polygon usable for fertilizer advice. */
internal fun canUseMeasuredAreaForCalculator(validation: PolygonValidationResult, area: FieldAreaResult): Boolean =
    validation.isValid && area.sqm > 0 && area.acre.isFinite() && area.acre > 0.0
