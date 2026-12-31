package com.offlinemaps.phone

import com.offlinemaps.core.model.BoundingBox
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.Waypoint
import com.offlinemaps.data.repository.LocalRoadGraphStore
import com.offlinemaps.phone.places.AlongRouteCategory
import com.offlinemaps.phone.places.MapPlace
import com.offlinemaps.phone.places.NominatimPlaceSearcher
import com.offlinemaps.phone.places.OverpassPoiLoader
import com.offlinemaps.phone.places.PlaceCategoryMapper
import com.offlinemaps.phone.places.PlaceDetails
import com.offlinemaps.phone.places.PlaceDetailsCodec
import com.offlinemaps.phone.places.PlaceExtractor
import com.offlinemaps.phone.places.PlaceFilterGroup
import com.offlinemaps.phone.places.PlacePhotoResolver
import com.offlinemaps.phone.places.RouteSpeedCameraLoader
import com.offlinemaps.phone.places.TapPlaceResolver
import com.offlinemaps.phone.traffic.TrafficConfig
import com.offlinemaps.phone.traffic.TrafficProviderMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    @Test
    fun osmMapApiParserHandlesNodesAndWayCentroidsWithRichTags() {
        val sampleOsmJson = """
            {
              "elements": [
                { "type": "node", "id": 1, "lat": 56.3200, "lon": 44.0000 },
                { "type": "node", "id": 2, "lat": 56.3200, "lon": 44.0020 },
                { "type": "node", "id": 3, "lat": 56.3220, "lon": 44.0020 },
                { "type": "node", "id": 4, "lat": 56.3220, "lon": 44.0000 },
                {
                  "type": "node",
                  "id": 10,
                  "lat": 56.3210,
                  "lon": 44.0010,
                  "tags": {
                    "name": "Coffee Like",
                    "amenity": "cafe",
                    "opening_hours": "Mo-Su 08:00-22:00",
                    "phone": "+7 831 200-00-01",
                    "website": "https://coffee-like.com",
                    "cuisine": "coffee_shop",
                    "payment:credit_cards": "yes"
                  }
                },
                {
                  "type": "way",
                  "id": 20,
                  "nodes": [1, 2, 3, 4],
                  "tags": {
                    "name": "ТЦ Небо",
                    "shop": "mall",
                    "addr:street": "Большая Покровская улица",
                    "addr:housenumber": "82",
                    "opening_hours": "Mo-Su 10:00-22:00"
                  }
                }
              ]
            }
        """.trimIndent()

        val places = OverpassPoiLoader.parseOsmMapJson(sampleOsmJson)
        assertEquals(2, places.size)

        val cafe = places.first { it.name == "Coffee Like" }
        assertEquals(PlaceFilterGroup.FOOD, cafe.filterGroup)
        val cafeDetails = PlaceDetailsCodec.decodeFromSubtitle(cafe.subtitle)
        assertEquals("Ежедневно 08:00-22:00", cafeDetails.openingHours)
        assertEquals("+7 831 200-00-01", cafeDetails.phone)
        assertEquals("https://coffee-like.com", cafeDetails.website)
        assertTrue(cafeDetails.extra?.contains("Оплата картой") == true)

        val mall = places.first { it.name == "ТЦ Небо" }
        assertEquals(PlaceFilterGroup.SHOP, mall.filterGroup)
        assertEquals(56.3210, mall.point.latitude, 0.0001)
        assertEquals(44.0010, mall.point.longitude, 0.0001)
        val mallDetails = PlaceDetailsCodec.decodeFromSubtitle(mall.subtitle)
        assertEquals("Большая Покровская улица, 82", mallDetails.address)
    }

    @Test
    fun nominatimReverseParserExtractsRussianAddressAndExtras() {
        val sampleReverse = """
            {
              "place_id": 198496628,
              "osm_type": "node",
              "osm_id": 12958904730,
              "lat": "56.3212441",
              "lon": "44.0007911",
              "category": "shop",
              "type": "clothes",
              "name": "Called a garment",
              "address": {
                "house_number": "20Б",
                "road": "Большая Покровская улица",
                "city": "Нижний Новгород"
              },
              "extratags": {
                "opening_hours": "Mo-Su 10:00-21:00",
                "phone": "+7 831 111-22-33",
                "website": "https://example.ru"
              },
              "namedetails": {
                "name:ru": "Одежда"
              }
            }
        """.trimIndent()

        val place = NominatimPlaceSearcher.parseNominatimReverseJson(
            rawJson = sampleReverse,
            fallbackPoint = GeoPoint(56.3212, 44.0008)
        )
        assertNotNull(place)
        assertEquals("Одежда", place!!.name)
        assertEquals(PlaceFilterGroup.SHOP, place.filterGroup)
        val details = PlaceDetailsCodec.decodeFromSubtitle(place.subtitle)
        assertEquals("Большая Покровская улица, 20Б, Нижний Новгород", details.address)
        assertEquals("Ежедневно 10:00-21:00", details.openingHours)
        assertEquals("+7 831 111-22-33", details.phone)
        assertEquals("https://example.ru", details.website)
    }

    @Test
    fun placeDetailsCodecSupportsRoundTripAndLegacySubtitles() {
        val encoded = PlaceDetailsCodec.encodeToSubtitle(
            PlaceDetails(
                address = "ул. Минина, 10",
                openingHours = "Круглосуточно",
                phone = "+7 831 000-00-00",
                website = "https://site.ru",
                extra = "Оплата картой"
            )
        )
        val decoded = PlaceDetailsCodec.decodeFromSubtitle(encoded)
        assertEquals("ул. Минина, 10", decoded.address)
        assertEquals("Круглосуточно", decoded.openingHours)
        assertEquals("+7 831 000-00-00", decoded.phone)
        assertEquals("https://site.ru", decoded.website)
        assertEquals("Оплата картой", decoded.extra)

        val legacy = PlaceDetailsCodec.decodeFromSubtitle(
            "Большая Покровская, 12 • Круглосуточно • +7 831 555-01-01"
        )
        assertEquals("Большая Покровская, 12", legacy.address)
        assertEquals("Круглосуточно", legacy.openingHours)
        assertEquals("+7 831 555-01-01", legacy.phone)
    }

    @Test
    fun photonParserHandlesAddressWithoutNameAndShopWithName() {
        val samplePhoton = """
            {
              "type": "FeatureCollection",
              "features": [
                {
                  "type": "Feature",
                  "geometry": { "type": "Point", "coordinates": [44.0005, 56.3215] },
                  "properties": {
                    "osm_type": "W",
                    "osm_id": 5001,
                    "osm_key": "building",
                    "osm_value": "yes",
                    "street": "Большая Покровская улица",
                    "housenumber": "20",
                    "city": "Нижний Новгород"
                  }
                },
                {
                  "type": "Feature",
                  "geometry": { "type": "Point", "coordinates": [44.0102, 56.3108] },
                  "properties": {
                    "osm_type": "N",
                    "osm_id": 5002,
                    "osm_key": "shop",
                    "osm_value": "supermarket",
                    "name": "Пятёрочка",
                    "street": "Полтавская улица",
                    "housenumber": "35 к2",
                    "city": "Нижний Новгород"
                  }
                }
              ]
            }
        """.trimIndent()

        val results = NominatimPlaceSearcher.parsePhotonJson(samplePhoton)
        assertEquals(2, results.size)

        val address = results[0]
        assertEquals("Большая Покровская улица, 20", address.name)
        assertEquals("Адрес", address.categoryLabelRu)
        assertEquals(56.3215, address.point.latitude, 0.0001)
        assertEquals(44.0005, address.point.longitude, 0.0001)
        assertEquals("Нижний Новгород", PlaceDetailsCodec.decodeFromSubtitle(address.subtitle).address)

        val shop = results[1]
        assertEquals("Пятёрочка", shop.name)
        assertEquals(PlaceFilterGroup.SHOP, shop.filterGroup)
        assertEquals(
            "Полтавская улица, 35 к2, Нижний Новгород",
            PlaceDetailsCodec.decodeFromSubtitle(shop.subtitle).address
        )
    }

    @Test
    fun nominatimSearchParserBuildsStreetAndHouseWhenNameIsEmpty() {
        val sampleNominatim = """
            [
              {
                "place_id": 111,
                "osm_type": "way",
                "osm_id": 222,
                "lat": "56.3215",
                "lon": "44.0005",
                "category": "historic",
                "type": "building",
                "name": "",
                "display_name": "20, Большая Покровская улица, Нижний Новгород, Россия",
                "address": {
                  "road": "Большая Покровская улица",
                  "house_number": "20",
                  "city": "Нижний Новгород"
                },
                "extratags": {},
                "namedetails": {}
              }
            ]
        """.trimIndent()

        val results = NominatimPlaceSearcher.parseNominatimJson(sampleNominatim)
        assertEquals(1, results.size)
        assertEquals("Большая Покровская улица, 20", results[0].name)
        assertEquals("Адрес", results[0].categoryLabelRu)
    }

    @Test
    fun filterAndSortMatchesMultiTokenAddressInsideSubtitle() {
        val cafe = MapPlace(
            id = "c1",
            name = "Бенье",
            categoryKey = "bakery",
            categoryLabelRu = "Пекарня",
            filterGroup = PlaceFilterGroup.FOOD,
            point = GeoPoint(56.3215, 44.0005),
            subtitle = "Адрес: Большая Покровская улица, 20, Нижний Новгород"
        )
        val other = MapPlace(
            id = "c2",
            name = "Кофе",
            categoryKey = "cafe",
            categoryLabelRu = "Кафе",
            filterGroup = PlaceFilterGroup.FOOD,
            point = GeoPoint(56.3100, 44.0100),
            subtitle = "Адрес: ул. Минина, 5"
        )

        val matched = PlaceExtractor.filterAndSort(
            places = listOf(cafe, other),
            group = PlaceFilterGroup.ALL,
            query = "покровская 20",
            referencePoint = GeoPoint(56.3210, 44.0000)
        )
        assertEquals(1, matched.size)
        assertEquals("Бенье", matched[0].name)
    }

    @Test
    fun placeDetailsCodecNormalizesWebsiteVkAndPhotoUrls() {
        assertEquals("https://example.ru", PlaceDetailsCodec.normalizeWebsiteUrl("example.ru"))
        assertEquals("https://vk.com/berlogannov", PlaceDetailsCodec.normalizeWebsiteUrl(null, "berlogannov"))
        assertEquals("https://t.me/my_cafe_nn", PlaceDetailsCodec.normalizeWebsiteUrl(null, null, "@my_cafe_nn"))
        assertEquals("https://t.me/my_cafe_nn", PlaceDetailsCodec.normalizeWebsiteUrl(null, null, "t.me/my_cafe_nn"))
        assertEquals("example.ru/menu", PlaceDetailsCodec.formatWebsiteDisplay("https://www.example.ru/menu/"))

        assertEquals(
            "https://img.example.ru/cafe.jpg",
            PlaceDetailsCodec.resolveOsmImageUrl("https://img.example.ru/cafe.jpg", null)
        )
        val commons = PlaceDetailsCodec.resolveOsmImageUrl(null, "File:Kremlin NN.jpg")
        assertNotNull(commons)
        assertTrue(commons!!.startsWith("https://commons.wikimedia.org/wiki/Special:FilePath/"))
        assertTrue(commons.contains("Kremlin_NN.jpg"))
        assertTrue(commons.endsWith("?width=500"))

        val encoded = PlaceDetailsCodec.encodeToSubtitle(
            PlaceDetails(
                address = "Кремль, 1",
                website = "https://kremlin.example.ru",
                photoUrl = "https://img.example.ru/kremlin.jpg"
            )
        )
        val decoded = PlaceDetailsCodec.decodeFromSubtitle(encoded)
        assertEquals("Кремль, 1", decoded.address)
        assertEquals("https://kremlin.example.ru", decoded.website)
        assertEquals("https://img.example.ru/kremlin.jpg", decoded.photoUrl)
    }

    @Test
    fun photoResolverExtractsOgImageAndWikipediaThumbnail() {
        val htmlRelative = """
            <html><head>
              <meta content="/assets/banner.jpg" property="og:image" />
            </head></html>
        """.trimIndent()
        assertEquals(
            "https://cafe.example.ru/assets/banner.jpg",
            PlacePhotoResolver.extractOgImageUrl(htmlRelative, "https://cafe.example.ru/about")
        )

        val htmlTwitter = """
            <html><head>
              <meta name="twitter:image" content="https://cdn.example.ru/pic.png">
            </head></html>
        """.trimIndent()
        assertEquals(
            "https://cdn.example.ru/pic.png",
            PlacePhotoResolver.extractOgImageUrl(htmlTwitter, "https://cafe.example.ru")
        )

        val wikiJson = """
            {
              "type": "standard",
              "title": "Нижегородский кремль",
              "thumbnail": { "source": "https://upload.wikimedia.org/kremlin_330px.jpg" }
            }
        """.trimIndent()
        assertEquals(
            "https://upload.wikimedia.org/kremlin_330px.jpg",
            PlacePhotoResolver.extractWikipediaThumbnail(wikiJson)
        )

        val disambigJson = """
            {
              "type": "disambiguation",
              "thumbnail": { "source": "https://upload.wikimedia.org/skip.jpg" }
            }
        """.trimIndent()
        assertEquals(null, PlacePhotoResolver.extractWikipediaThumbnail(disambigJson))
    }

    @Test
    fun osmMapParserExtractsVkWebsiteAndWikimediaPhoto() {
        val json = """
            {
              "elements": [
                {
                  "type": "node",
                  "id": 999,
                  "lat": 56.3228,
                  "lon": 44.0009,
                  "tags": {
                    "name": "Берлога",
                    "amenity": "pub",
                    "contact:vk": "berlogannov",
                    "wikimedia_commons": "File:Berloga NN.jpg"
                  }
                }
              ]
            }
        """.trimIndent()
        val places = OverpassPoiLoader.parseOsmMapJson(json)
        assertEquals(1, places.size)
        val details = PlaceDetailsCodec.decodeFromSubtitle(places[0].subtitle)
        assertEquals("https://vk.com/berlogannov", details.website)
        assertTrue(details.photoUrl?.contains("Berloga_NN.jpg") == true)
    }

    @Test
    fun routeSpeedCameraParserExtractsCamerasAndSpeedLimits() {
        val json = """
            {
              "elements": [
                {
                  "type": "node",
                  "id": 777,
                  "lat": 56.3250,
                  "lon": 44.0050,
                  "tags": { "highway": "speed_camera", "maxspeed": "60" }
                },
                {
                  "type": "node",
                  "id": 778,
                  "lat": 56.3260,
                  "lon": 44.0060,
                  "tags": { "highway": "traffic_signals" }
                }
              ]
            }
        """.trimIndent()
        val cameras = RouteSpeedCameraLoader.parseSpeedCamerasJson(json)
        assertEquals(1, cameras.size)
        assertEquals("speed_camera", cameras[0].category)
        assertEquals("Камера (60 км/ч)", cameras[0].name)
        assertEquals(-777L, cameras[0].id)
    }

    @Test
    fun wikidataExtractorHandlesWebsiteAndOptionalPhoto() {
        val jsonWebsiteOnly = """
            {
              "entities": {
                "Q55662627": {
                  "claims": {
                    "P856": [
                      {
                        "mainsnak": {
                          "datavalue": { "value": "https://coffee-like.com/en/franshiza" }
                        }
                      }
                    ]
                  }
                }
              }
            }
        """.trimIndent()
        val (siteOnly, photoOnly) = PlacePhotoResolver.extractWikidataWebsiteAndPhoto(jsonWebsiteOnly, "Q55662627")
        assertEquals("https://coffee-like.com/en/franshiza", siteOnly)
        assertEquals(null, photoOnly)

        val jsonBoth = """
            {
              "entities": {
                "Q12345": {
                  "claims": {
                    "P856": [{ "mainsnak": { "datavalue": { "value": "example.ru" } } }],
                    "P18": [{ "mainsnak": { "datavalue": { "value": "Nizhny Kremlin.jpg" } } }]
                  }
                }
              }
            }
        """.trimIndent()
        val (site, photo) = PlacePhotoResolver.extractWikidataWebsiteAndPhoto(jsonBoth, "Q12345")
        assertEquals("https://example.ru", site)
        assertTrue(photo?.contains("Nizhny_Kremlin.jpg?width=500") == true)
    }

    @Test
    fun commonsGeosearchExtractorReturnsThumbUrl() {
        val json = """
            {
              "query": {
                "pages": {
                  "1234": {
                    "title": "File:Pokrovskaya.jpg",
                    "imageinfo": [
                      {
                        "thumburl": "https://upload.wikimedia.org/wikipedia/commons/thumb/a/ab/Pokrovskaya.jpg/500px-Pokrovskaya.jpg",
                        "url": "https://upload.wikimedia.org/wikipedia/commons/a/ab/Pokrovskaya.jpg"
                      }
                    ]
                  }
                }
              }
            }
        """.trimIndent()
        assertEquals(
            "https://upload.wikimedia.org/wikipedia/commons/thumb/a/ab/Pokrovskaya.jpg/500px-Pokrovskaya.jpg",
            PlacePhotoResolver.extractCommonsGeosearchThumbnail(json)
        )
    }

    @Test
    fun findBestMatchInOsmJsonMatchesNameHintAndExtractsWikidataAndTelegram() {
        val json = """
            {
              "elements": [
                {
                  "type": "node",
                  "id": 1,
                  "lat": 56.32200,
                  "lon": 44.00050,
                  "tags": {
                    "name": "Камера скорости",
                    "highway": "speed_camera"
                  }
                },
                {
                  "type": "node",
                  "id": 2,
                  "lat": 56.32205,
                  "lon": 44.00055,
                  "tags": {
                    "name": "Соседнее кафе",
                    "amenity": "cafe"
                  }
                },
                {
                  "type": "node",
                  "id": 3,
                  "lat": 56.32225,
                  "lon": 44.00060,
                  "tags": {
                    "name": "Coffee Like",
                    "amenity": "cafe",
                    "contact:telegram": "@coffeelike_nn",
                    "brand:wikidata": "Q55662627"
                  }
                }
              ]
            }
        """.trimIndent()

        val match = OverpassPoiLoader.findBestMatchInOsmJson(
            rawJson = json,
            point = GeoPoint(56.32202, 44.00052),
            nameHint = "Coffee Like"
        )
        assertNotNull(match)
        assertEquals("Coffee Like", match!!.place.name)
        assertEquals(null, match.wikidataId)
        assertEquals("Q55662627", match.brandWikidataId)
        val details = PlaceDetailsCodec.decodeFromSubtitle(match.place.subtitle)
        assertEquals("https://t.me/coffeelike_nn", details.website)

        val fallbackMatch = OverpassPoiLoader.findBestMatchInOsmJson(
            rawJson = json,
            point = GeoPoint(56.32202, 44.00052),
            nameHint = "Точка на карте"
        )
        assertNotNull(fallbackMatch)
        assertEquals("Соседнее кафе", fallbackMatch!!.place.name)
    }

    @Test
    fun landmarkCategoryCheckPreventsWrongShopWikipediaPhotos() {
        assertFalse(PlacePhotoResolver.isLandmarkCategory("supermarket"))
        assertFalse(PlacePhotoResolver.isLandmarkCategory("shop"))
        assertFalse(PlacePhotoResolver.isLandmarkCategory("convenience"))
        assertFalse(PlacePhotoResolver.isLandmarkCategory("cafe"))
        assertFalse(PlacePhotoResolver.isLandmarkCategory("pharmacy"))

        assertTrue(PlacePhotoResolver.isLandmarkCategory("museum"))
        assertTrue(PlacePhotoResolver.isLandmarkCategory("monument"))
        assertTrue(PlacePhotoResolver.isLandmarkCategory("park"))
        assertTrue(PlacePhotoResolver.isLandmarkCategory("church"))
    }

    @Test
    fun trafficConfigResolvesTomTomDayNightFlowAndIncidentsUrls() {
        val cfg = TrafficConfig(
            isEnabled = true,
            providerMode = TrafficProviderMode.TOMTOM_FREE_KEY,
            tomTomApiKey = "my_key_123"
        )
        assertEquals(
            "https://api.tomtom.com/traffic/map/4/tile/flow/relative0/{z}/{x}/{y}.png?key=my_key_123&thickness=8&tileSize=256",
            cfg.resolveTileUrlTemplate(isNightMap = false)
        )
        assertEquals(
            "https://api.tomtom.com/traffic/map/4/tile/flow/relative0-dark/{z}/{x}/{y}.png?key=my_key_123&thickness=8&tileSize=256",
            cfg.resolveTileUrlTemplate(isNightMap = true)
        )
        assertEquals(
            "https://api.tomtom.com/traffic/map/4/tile/incidents/s3/{z}/{x}/{y}.png?key=my_key_123",
            cfg.resolveIncidentTileUrlTemplate()
        )
        assertNull(TrafficConfig(providerMode = TrafficProviderMode.LOCAL_ONLY).resolveIncidentTileUrlTemplate())
    }

    @Test
    fun parseRussianMaxSpeedHandlesTagsAndFallbacks() {
        assertEquals(0, LocalRoadGraphStore.parseRussianMaxSpeed("60", "footway"))
        assertEquals(110, LocalRoadGraphStore.parseRussianMaxSpeed("RU:motorway", "primary"))
        assertEquals(90, LocalRoadGraphStore.parseRussianMaxSpeed("RU:rural", "secondary"))
        assertEquals(60, LocalRoadGraphStore.parseRussianMaxSpeed("RU:urban", "residential"))
        assertEquals(20, LocalRoadGraphStore.parseRussianMaxSpeed("RU:living_zone", "residential"))
        assertEquals(40, LocalRoadGraphStore.parseRussianMaxSpeed("40 km/h", "tertiary"))
        assertEquals(110, LocalRoadGraphStore.parseRussianMaxSpeed(null, "motorway"))
        assertEquals(90, LocalRoadGraphStore.parseRussianMaxSpeed(null, "trunk"))
        assertEquals(20, LocalRoadGraphStore.parseRussianMaxSpeed(null, "living_street"))
        assertEquals(60, LocalRoadGraphStore.parseRussianMaxSpeed(null, "primary"))
    }

    @Test
    fun alongRouteAndCityRoadOverpassQueriesAreWellFormed() {
        val fuelQuery = OverpassPoiLoader.buildAlongRouteQuery("56.30,43.95,56.35,44.05", AlongRouteCategory.FUEL)
        assertTrue(fuelQuery.contains("""["amenity"="fuel"]"""))
        assertTrue(fuelQuery.contains("out center 80;"))

        val foodQuery = OverpassPoiLoader.buildAlongRouteQuery("56.30,43.95,56.35,44.05", AlongRouteCategory.FOOD)
        assertTrue(foodQuery.contains("cafe|restaurant|fast_food"))

        val cityQuery = OverpassPoiLoader.buildCityRoadsOverpassQuery(
            BoundingBox(56.28, 43.94, 56.36, 44.06)
        )
        assertTrue(cityQuery.contains("way[\"highway\"~"))
        assertTrue(cityQuery.contains("out body;>;out skel qt;"))
    }
}
