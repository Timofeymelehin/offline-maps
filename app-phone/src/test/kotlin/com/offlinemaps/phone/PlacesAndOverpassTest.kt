package com.offlinemaps.phone

import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.Waypoint
import com.offlinemaps.phone.places.MapPlace
import com.offlinemaps.phone.places.OverpassPoiLoader
import com.offlinemaps.phone.places.PlaceCategoryMapper
import com.offlinemaps.phone.places.PlaceExtractor
import com.offlinemaps.phone.places.PlaceFilterGroup
import com.offlinemaps.phone.places.TapPlaceResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.maplibre.geojson.Feature
import org.maplibre.geojson.MultiPoint
import org.maplibre.geojson.Point

class PlacesAndOverpassTest {

    @Test
    fun pickLocalizedNamePrefersRussianAndNonLatin() {
        assertEquals(
            "Кофейня",
            PlaceCategoryMapper.pickLocalizedName(
                nameRu = "Кофейня",
                nameDefault = "Coffee",
                nameEn = "Coffee Shop",
                nameNonLatin = "Кофе",
                nameLatin = "Kofe"
            )
        )
        assertEquals(
            "Большая Покровская",
            PlaceCategoryMapper.pickLocalizedName(
                nameRu = null,
                nameDefault = null,
                nameEn = "Bolshaya Pokrovskaya",
                nameNonLatin = "Большая Покровская",
                nameLatin = "Bolshaya Pokrovskaya"
            )
        )
        assertEquals(
            "Zarya",
            PlaceCategoryMapper.pickLocalizedName(
                nameRu = null,
                nameDefault = null,
                nameEn = "Zarya",
                nameNonLatin = "   ",
                nameLatin = null
            )
        )
    }

    @Test
    fun placeExtractorSupportsMultiPointNonLatinAndHouseNumber() {
        val multiPointFeature = Feature.fromGeometry(
            MultiPoint.fromLngLats(listOf(Point.fromLngLat(44.001, 56.321)))
        ).apply {
            addStringProperty("class", "cafe")
            addStringProperty("name:nonlatin", "Штолле")
            addStringProperty("name:latin", "Shtolle")
        }

        val cafe = PlaceExtractor.fromFeatures(
            features = listOf(multiPointFeature),
            fallbackPoint = GeoPoint(56.320, 44.000)
        )
        assertEquals("Штолле", cafe.name)
        assertEquals(PlaceFilterGroup.FOOD, cafe.filterGroup)
        assertEquals(56.321, cafe.point.latitude, 0.0001)
        assertEquals(44.001, cafe.point.longitude, 0.0001)

        val houseFeature = Feature.fromGeometry(Point.fromLngLat(44.002, 56.322)).apply {
            addStringProperty("housenumber", "15А")
        }
        val house = PlaceExtractor.fromFeatures(
            features = listOf(houseFeature),
            fallbackPoint = GeoPoint(56.320, 44.000)
        )
        assertEquals("Дом 15А", house.name)
        assertEquals("building", house.categoryKey)

        val fallback = PlaceExtractor.fromFeatures(
            features = emptyList(),
            fallbackPoint = GeoPoint(56.320, 44.000)
        )
        assertEquals("Точка на карте", fallback.name)
        assertTrue(fallback.subtitle?.contains("56.32000") == true)
    }

    @Test
    fun overpassParserHandlesNodesWaysAddressHoursAndPhone() {
        val sampleJson = """
            {
              "elements": [
                {
                  "type": "node",
                  "id": 101,
                  "lat": 56.3215,
                  "lon": 44.0012,
                  "tags": {
                    "name": "Moloko",
                    "name:ru": "Молоко",
                    "amenity": "cafe",
                    "addr:street": "Большая Покровская",
                    "addr:housenumber": "12",
                    "opening_hours": "24/7",
                    "phone": "+7 831 555-01-01"
                  }
                },
                {
                  "type": "way",
                  "id": 202,
                  "center": { "lat": 56.3220, "lon": 44.0025 },
                  "tags": {
                    "name": "Аптека Здоровье",
                    "amenity": "pharmacy",
                    "opening_hours": "Mo-Fr 08:00-21:00; Sa-Su 09:00-20:00",
                    "contact:phone": "+7 831 555-02-02"
                  }
                }
              ]
            }
        """.trimIndent()

        val places = OverpassPoiLoader.parseOverpassJson(sampleJson)
        assertEquals(2, places.size)

        val cafe = places[0]
        assertEquals("ovp_node_101", cafe.id)
        assertEquals("Молоко", cafe.name)
        assertEquals(PlaceFilterGroup.FOOD, cafe.filterGroup)
        assertNotNull(cafe.subtitle)
        assertTrue(cafe.subtitle!!.contains("Большая Покровская, 12"))
        assertTrue(cafe.subtitle!!.contains("Круглосуточно"))
        assertTrue(cafe.subtitle!!.contains("+7 831 555-01-01"))

        val pharmacy = places[1]
        assertEquals("ovp_way_202", pharmacy.id)
        assertEquals("Аптека Здоровье", pharmacy.name)
        assertEquals(PlaceFilterGroup.HEALTH, pharmacy.filterGroup)
        assertEquals(56.3220, pharmacy.point.latitude, 0.0001)
        assertTrue(pharmacy.subtitle!!.contains("Пн–Пт 08:00-21:00"))
        assertTrue(pharmacy.subtitle!!.contains("Сб–Вс 09:00-20:00"))
    }

    @Test
    fun tapPlaceResolverPrioritizesWaypointThenCachedPoiThenFeature() {
        val tap = GeoPoint(56.3200, 44.0000)
        val waypoint = Waypoint(
            id = 7L,
            name = "Моя парковка",
            description = "У входа",
            category = "parking",
            point = GeoPoint(56.3201, 44.0000),
            createdAtMs = 1L
        )
        val cachedPoi = MapPlace(
            id = "ovp_node_1",
            name = "Хуторок",
            categoryKey = "cafe",
            categoryLabelRu = "Кафе",
            filterGroup = PlaceFilterGroup.FOOD,
            point = GeoPoint(56.32015, 44.0000),
            subtitle = "Алексеевская ул., 15"
        )
        val tileFeature = Feature.fromGeometry(Point.fromLngLat(44.0000, 56.3200)).apply {
            addStringProperty("class", "shop")
            addStringProperty("name", "Пятёрочка")
        }

        val resolvedWaypoint = TapPlaceResolver.resolveTap(
            tapPoint = tap,
            currentZoom = 16.0,
            density = 2.75f,
            cachedMapPois = listOf(cachedPoi),
            waypoints = listOf(waypoint),
            renderedFeatures = listOf(tileFeature)
        )
        assertEquals("Моя парковка", resolvedWaypoint.name)
        assertTrue(resolvedWaypoint.isSavedWaypoint)
        assertEquals(7L, resolvedWaypoint.waypointId)

        val resolvedPoi = TapPlaceResolver.resolveTap(
            tapPoint = tap,
            currentZoom = 16.0,
            density = 2.75f,
            cachedMapPois = listOf(cachedPoi),
            waypoints = emptyList(),
            renderedFeatures = listOf(tileFeature)
        )
        assertEquals("Хуторок", resolvedPoi.name)
        assertEquals("Алексеевская ул., 15", resolvedPoi.subtitle)

        val resolvedTile = TapPlaceResolver.resolveTap(
            tapPoint = tap,
            currentZoom = 16.0,
            density = 2.75f,
            cachedMapPois = emptyList(),
            waypoints = emptyList(),
            renderedFeatures = listOf(tileFeature)
        )
        assertEquals("Пятёрочка", resolvedTile.name)
    }
}
