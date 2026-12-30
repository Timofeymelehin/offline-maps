package com.offlinemaps.core

import com.offlinemaps.core.catalog.RussianRegionsCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RussianRegionsCatalogTest {

    @Test
    fun allRegionsHaveUniqueIdsValidBoundsAndBoundedTileCount() {
        val regions = RussianRegionsCatalog.regions
        assertTrue("Expected at least 40 RF regions, got ${regions.size}", regions.size >= 40)

        val uniqueIds = regions.map { it.id }.toSet()
        assertEquals("Duplicate region IDs found", regions.size, uniqueIds.size)

        for (region in regions) {
            assertTrue("${region.id}: minLat < maxLat", region.bounds.minLat < region.bounds.maxLat)
            assertTrue("${region.id}: minLon < maxLon", region.bounds.minLon < region.bounds.maxLon)
            assertTrue("${region.id}: valid styleUrl", !region.styleUrl.isNullOrBlank())
            assertTrue("${region.id}: minZoom <= maxZoom", region.minZoom <= region.maxZoom)

            val estTiles = RussianRegionsCatalog.estimateTileCount(
                bounds = region.bounds,
                minZoom = region.minZoom,
                maxZoom = region.maxZoom
            )
            assertTrue(
                "${region.id} (${region.name}) estimated $estTiles tiles (> 7500)",
                estTiles in 1..7_500
            )
        }
    }

    @Test
    fun nizhnyNovgorodIsPresentAndReasonable() {
        val nn = RussianRegionsCatalog.regions.firstOrNull { it.id == "rf_nizhny_novgorod" }
        assertTrue("Nizhny Novgorod missing from catalog", nn != null)
        assertTrue(nn!!.bounds.contains(com.offlinemaps.core.model.GeoPoint(56.3269, 44.0059)))
    }
}
