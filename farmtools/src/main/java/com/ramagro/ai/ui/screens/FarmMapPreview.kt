package com.ramagro.ai.ui.screens

import com.ramagro.ai.data.local.FarmEntity
import com.ramagro.ai.util.GeoMath
import kotlin.math.abs
import kotlin.math.cos

internal data class FieldPreviewPoint(val x: Float, val y: Float)
internal data class SavedFieldPreview(val name: String, val areaBigha: Double, val points: List<FieldPreviewPoint>)

/** Pure local projection. Use the newest valid saved outline; no private coordinates leave the device. */
internal fun latestSavedFieldPreview(farms: List<FarmEntity>): SavedFieldPreview? {
    for (farm in farms.sortedByDescending { it.id }) {
        if (farm.polygonJson.isBlank() || !farm.areaBigha.isFinite() || farm.areaBigha <= 0) continue
        val points = GeoMath.importGeoJsonPolygon(farm.polygonJson)?.third ?: continue
        if (!GeoMath.validatePolygon(points).isValid) continue
        // Fit one actual outline to the preview using a locally equirectangular aspect ratio.
        val minLat = points.minOf { it.lat }
        val maxLat = points.maxOf { it.lat }
        val minLng = points.minOf { it.lng }
        val maxLng = points.maxOf { it.lng }
        if (maxLng - minLng > 180.0) continue
        val longitudeFactor = cos(Math.toRadians((minLat + maxLat) / 2.0)).coerceAtLeast(0.000001)
        val width = (maxLng - minLng) * longitudeFactor
        val height = maxLat - minLat
        val span = maxOf(width, height)
        if (!span.isFinite() || span <= 0.0) continue
        val normalized = points.map {
            FieldPreviewPoint((((it.lng - minLng) * longitudeFactor + (span - width) / 2.0) / span).toFloat(),
                (((maxLat - it.lat) + (span - height) / 2.0) / span).toFloat())
        }
        // A collinear or collapsed ring cannot depict a field.
        val area = normalized.indices.sumOf { i ->
            val a = normalized[i]; val b = normalized[(i + 1) % normalized.size]
            a.x.toDouble() * b.y.toDouble() - b.x.toDouble() * a.y.toDouble()
        }
        if (abs(area) <= 1e-7) continue
        return SavedFieldPreview(farm.name, farm.areaBigha, normalized)
    }
    return null
}
