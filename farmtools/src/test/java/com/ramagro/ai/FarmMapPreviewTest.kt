package com.ramagro.ai

import com.ramagro.ai.data.local.FarmEntity
import com.ramagro.ai.data.model.GeoPoint
import com.ramagro.ai.ui.screens.latestSavedFieldPreview
import com.ramagro.ai.util.GeoMath
import org.junit.Assert.*
import org.junit.Test

class FarmMapPreviewTest {
    private fun farm(id: Long, polygon: String = "") = FarmEntity(
        id = id, name = "Plot $id", crop = "Wheat", areaBigha = 2.0,
        areaAcre = 1.0, areaHectare = 0.4, polygonJson = polygon, createdAt = ""
    )
    @Test fun emptyManualAndMalformedFarmsNeverDrawInventedPolygon() {
        assertNull(latestSavedFieldPreview(emptyList()))
        assertNull(latestSavedFieldPreview(listOf(farm(1), farm(2, "{not geojson}"))))
    }
    @Test fun latestValidBoundaryIsDrawnWithUniformAspectAndNoAddedPoints() {
        val valid = listOf(GeoPoint(27.5,75.0), GeoPoint(27.5,75.004),
            GeoPoint(27.501,75.004),GeoPoint(27.501,75.0))
        val older = farm(1, GeoMath.exportGeoJson("old", "Wheat", valid))
        val newest = farm(2, GeoMath.exportGeoJson("new", "Wheat", valid))
        val preview = requireNotNull(latestSavedFieldPreview(listOf(older, newest, farm(3,"bad"))))
        assertEquals("Plot 2", preview.name)
        assertEquals(4, preview.points.size)
        assertTrue(preview.points.all { it.x in 0f..1f && it.y in 0f..1f })
        val width = preview.points.maxOf { it.x } - preview.points.minOf { it.x }
        val height = preview.points.maxOf { it.y } - preview.points.minOf { it.y }
        assertTrue(width > 2 * height)
    }
}
