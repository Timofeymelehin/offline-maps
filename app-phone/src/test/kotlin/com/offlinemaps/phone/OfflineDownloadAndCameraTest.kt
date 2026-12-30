package com.offlinemaps.phone

import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.RegionStatus
import com.offlinemaps.phone.map.HeadingConeBuilder
import com.offlinemaps.phone.map.OfflineDownloadCompletionGuard
import com.offlinemaps.phone.places.MapPlace
import com.offlinemaps.phone.places.NominatimPlaceSearcher
import com.offlinemaps.phone.places.PlaceCategoryMapper
import com.offlinemaps.phone.places.PlaceExtractor
import com.offlinemaps.phone.places.PlaceFilterGroup
import com.offlinemaps.phone.traffic.TrafficConfig
import com.offlinemaps.phone.traffic.TrafficProviderMode
import com.offlinemaps.phone.ui.map.CameraZoomHelper
import com.offlinemaps.phone.ui.regions.RegionActionResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineDownloadAndCameraTest {

    @Test
    fun completionGuardBlocksMapLibreZeroZeroAndImpreciseTrap() {
        // Initial 0/0 callback where MapLibre's isComplete() returns true
        assertFalse(
            OfflineDownloadCompletionGuard.isTrulyComplete(
                isComplete = true,
                isRequiredResourceCountPrecise = false,
                requiredResourceCount = 0L,
                completedResourceCount = 0L,
                completedTileCount = 0L
            )
        )
        // Initial 1/1 style.json callback before TileJSON is parsed
        assertFalse(
            OfflineDownloadCompletionGuard.isTrulyComplete(
                isComplete = true,
                isRequiredResourceCountPrecise = false,
                requiredResourceCount = 1L,
                completedResourceCount = 1L,
                completedTileCount = 0L
            )
        )
        // Precise but zero required
        assertFalse(
            OfflineDownloadCompletionGuard.isTrulyComplete(
                isComplete = true,
                isRequiredResourceCountPrecise = true,
                requiredResourceCount = 0L,
                completedResourceCount = 0L,
                completedTileCount = 0L
            )
        )
        // Still downloading
        assertFalse(
            OfflineDownloadCompletionGuard.isTrulyComplete(
                isComplete = false,
                isRequiredResourceCountPrecise = true,
                requiredResourceCount = 500L,
                completedResourceCount = 499L,
                completedTileCount = 490L
            )
        )
        // Truly completed
        assertTrue(
            OfflineDownloadCompletionGuard.isTrulyComplete(
                isComplete = true,
                isRequiredResourceCountPrecise = true,
                requiredResourceCount = 500L,
                completedResourceCount = 500L,
                completedTileCount = 492L
            )
        )
    }

    @Test
    fun cameraZoomHelperAlwaysZoomsInToStreetLevel() {
        assertEquals(15.5, CameraZoomHelper.targetZoomForRecenter(2.0), 0.001)
        assertEquals(15.5, CameraZoomHelper.targetZoomForRecenter(12.0), 0.001)
        assertEquals(15.5, CameraZoomHelper.targetZoomForRecenter(13.5), 0.001)
        // Preserves deeper zoom if user already zoomed in closer
        assertEquals(17.2, CameraZoomHelper.targetZoomForRecenter(17.2), 0.001)
    }

    @Test
    fun trafficConfigResolvesTileTemplatesCorrectly() {
        val local = TrafficConfig(providerMode = TrafficProviderMode.LOCAL_ONLY)
        assertNull(local.resolveTileUrlTemplate())

        val tomtomEmpty = TrafficConfig(providerMode = TrafficProviderMode.TOMTOM_FREE_KEY, tomTomApiKey = "  ")
        assertNull(tomtomEmpty.resolveTileUrlTemplate())

        val tomtomValid = TrafficConfig(providerMode = TrafficProviderMode.TOMTOM_FREE_KEY, tomTomApiKey = "abc123")
        val url = tomtomValid.resolveTileUrlTemplate()
        assertNotNull(url)
        assertTrue(url!!.contains("key=abc123"))
        assertTrue(url.contains("{z}/{x}/{y}"))

        val customValid = TrafficConfig(
            providerMode = TrafficProviderMode.CUSTOM_XYZ_URL,
            customTileUrl = "https://example.com/traffic/{z}/{x}/{y}.png"
        )
        assertEquals("https://example.com/traffic/{z}/{x}/{y}.png", customValid.resolveTileUrlTemplate())
    }

    @Test
    fun regionActionResolverAllowsRetryingStaleDownloadingState() {
        assertTrue(RegionActionResolver.canStartDownload(RegionStatus.AVAILABLE, hasActiveProgress = false))
        assertTrue(RegionActionResolver.canStartDownload(RegionStatus.CORRUPTED, hasActiveProgress = false))
        assertTrue(RegionActionResolver.canStartDownload(RegionStatus.UPDATE_AVAILABLE, hasActiveProgress = false))
        // Crucial regression test: zombie DOWNLOADING left after cancel/crash MUST stay downloadable!
        assertTrue(RegionActionResolver.canStartDownload(RegionStatus.DOWNLOADING, hasActiveProgress = false))

        assertFalse(RegionActionResolver.canStartDownload(RegionStatus.DOWNLOADING, hasActiveProgress = true))
        assertFalse(RegionActionResolver.canStartDownload(RegionStatus.AVAILABLE, hasActiveProgress = true))
        assertFalse(RegionActionResolver.canStartDownload(RegionStatus.INSTALLED, hasActiveProgress = false))
    }

    @Test
    fun offlineModeTrafficNeverAttemptsNetworkTileFetch() {
        val offlineConfig = TrafficConfig(
            isEnabled = true,
            providerMode = TrafficProviderMode.LOCAL_ONLY,
            tomTomApiKey = "should_be_ignored",
            customTileUrl = "https://example.com/{z}/{x}/{y}.png"
        )
        assertNull(offlineConfig.resolveTileUrlTemplate())
    }

    @Test
    fun placeCategoryMapperPrioritizesRussianNamesAndMapsCategories() {
        assertEquals("Кремль", PlaceCategoryMapper.pickLocalizedName("Кремль", "Kremlin", "Kremlin"))
        assertEquals("Café", PlaceCategoryMapper.pickLocalizedName(null, "Café", "Cafe"))
        assertEquals("Moscow", PlaceCategoryMapper.pickLocalizedName("", " ", "Moscow"))
        assertNull(PlaceCategoryMapper.pickLocalizedName(null, "", null))

        assertEquals("Аптека", PlaceCategoryMapper.labelRu("poi", "pharmacy"))
        assertEquals(PlaceFilterGroup.HEALTH, PlaceCategoryMapper.filterGroup("poi", "pharmacy"))
        assertEquals("АЗС", PlaceCategoryMapper.labelRu("amenity", "fuel"))
        assertEquals(PlaceFilterGroup.FUEL, PlaceCategoryMapper.filterGroup("amenity", "fuel"))
        assertEquals("Кафе", PlaceCategoryMapper.labelRu("poi", "cafe"))
        assertEquals(PlaceFilterGroup.FOOD, PlaceCategoryMapper.filterGroup("poi", "cafe"))
    }

    @Test
    fun placeExtractorFiltersAndSortsByDistance() {
        val origin = GeoPoint(56.3269, 44.0059)
        val places = listOf(
            MapPlace("1", "Дальнее кафе", "cafe", "Кафе", PlaceFilterGroup.FOOD, GeoPoint(56.3400, 44.0059)),
            MapPlace("2", "Близкое кафе", "cafe", "Кафе", PlaceFilterGroup.FOOD, GeoPoint(56.3275, 44.0059)),
            MapPlace("3", "Парк", "park", "Парк / сквер", PlaceFilterGroup.PARK, GeoPoint(56.3270, 44.0060))
        )
        val food = PlaceExtractor.filterAndSort(places, PlaceFilterGroup.FOOD, "", origin)
        assertEquals(2, food.size)
        assertEquals("Близкое кафе", food.first().name)

        val searched = PlaceExtractor.filterAndSort(places, PlaceFilterGroup.ALL, "парк", origin)
        assertEquals(1, searched.size)
        assertEquals("Парк", searched.first().name)
    }

    @Test
    fun headingConeBuilderFormsClosedDirectionalSector() {
        val center = GeoPoint(56.3269, 44.0059)
        val northCone = HeadingConeBuilder.buildSectorPoints(center, headingDegrees = 0f, radiusMeters = 120.0)
        assertEquals(center, northCone.first())
        assertEquals(center, northCone.last())
        assertTrue(northCone.size >= 10)
        // Midpoint of north cone must lie strictly north of center.
        val mid = northCone[northCone.size / 2]
        assertTrue(mid.latitude > center.latitude)
        assertEquals(center.longitude, mid.longitude, 0.0002)

        val eastCone = HeadingConeBuilder.buildSectorPoints(center, headingDegrees = 90f, radiusMeters = 120.0)
        val eastMid = eastCone[eastCone.size / 2]
        assertTrue(eastMid.longitude > center.longitude)
    }

    @Test
    fun nominatimParserExtractsLocalizedPlaces() {
        val sample = """
            [
              {
                "place_id": 101,
                "lat": "56.3245",
                "lon": "44.0012",
                "name": "Кафе Счастье",
                "display_name": "Кафе Счастье, Большая Покровская улица, Нижний Новгород",
                "category": "amenity",
                "type": "cafe"
              }
            ]
        """.trimIndent()
        val parsed = NominatimPlaceSearcher.parseNominatimJson(sample)
        assertEquals(1, parsed.size)
        assertEquals("Кафе Счастье", parsed.first().name)
        assertEquals("Кафе", parsed.first().categoryLabelRu)
        assertEquals(PlaceFilterGroup.FOOD, parsed.first().filterGroup)
    }
}
