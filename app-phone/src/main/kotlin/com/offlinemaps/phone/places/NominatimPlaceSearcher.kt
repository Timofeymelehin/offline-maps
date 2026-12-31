package com.offlinemaps.phone.places

import com.offlinemaps.core.geo.GeoMath
import com.offlinemaps.core.model.BoundingBox
import com.offlinemaps.core.model.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Free, keyless address & place search combining fast Photon autocomplete (`photon.komoot.io`)
 * with Nominatim full Russian address search and reverse geocoding.
 * Used strictly as an online enhancement — offline Room search keeps working without internet.
 */
@Singleton
class NominatimPlaceSearcher @Inject constructor() {

    /**
     * Fast live autocomplete for addresses (streets, houses) and places (shops, cafes, banks).
     * Queries Photon first (~0.2–0.6s) and enriches/falls back with Nominatim when needed.
     */
    suspend fun autocomplete(
        query: String,
        biasPoint: GeoPoint? = null,
        viewBounds: BoundingBox? = null,
        limit: Int = 10
    ): List<MapPlace> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return@withContext emptyList()

        val photonResults = fetchPhoton(trimmed, biasPoint, limit)
        if (photonResults.size >= 4) return@withContext photonResults

        val nominatimResults = search(trimmed, viewBounds, limit)
        if (photonResults.isEmpty()) return@withContext nominatimResults

        // Merge & deduplicate by lowercase name + proximity (< 35m).
        val merged = photonResults.toMutableList()
        for (cand in nominatimResults) {
            val duplicate = merged.any { existing ->
                existing.name.equals(cand.name, ignoreCase = true) &&
                    GeoMath.distanceMeters(existing.point, cand.point) < 35.0
            }
            if (!duplicate) merged.add(cand)
        }
        merged.take(limit)
    }

    private fun fetchPhoton(query: String, biasPoint: GeoPoint?, limit: Int): List<MapPlace> {
        var connection: HttpURLConnection? = null
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val biasParam = biasPoint?.let { "&lat=${it.latitude}&lon=${it.longitude}" }.orEmpty()
            val endpoint = "https://photon.komoot.io/api/?q=$encoded$biasParam&limit=$limit"
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4_000
                readTimeout = 5_500
                setRequestProperty("User-Agent", "OfflineMaps-Android/1.0")
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode !in 200..299) return emptyList()
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            parsePhotonJson(body)
        } catch (_: Throwable) {
            emptyList()
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun search(
        query: String,
        viewBounds: BoundingBox? = null,
        limit: Int = 12
    ): List<MapPlace> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return@withContext emptyList()

        var connection: HttpURLConnection? = null
        try {
            val encoded = URLEncoder.encode(trimmed, "UTF-8")
            val viewboxParam = viewBounds?.let { b ->
                "&viewbox=${b.minLon},${b.maxLat},${b.maxLon},${b.minLat}&bounded=0"
            }.orEmpty()
            val endpoint =
                "https://nominatim.openstreetmap.org/search?format=jsonv2&accept-language=ru" +
                    "&addressdetails=1&extratags=1&namedetails=1&limit=$limit$viewboxParam&q=$encoded"

            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6_000
                readTimeout = 8_000
                setRequestProperty("User-Agent", "OfflineMaps-Android/1.0")
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode !in 200..299) return@withContext emptyList()
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseNominatimJson(body)
        } catch (_: Throwable) {
            emptyList()
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Reverse-geocodes a tapped map point via free keyless Nominatim API to enrich place cards
     * with a Russian street address, real name, phone, website, and opening hours.
     */
    suspend fun reverseLookup(point: GeoPoint): MapPlace? = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            val endpoint = "https://nominatim.openstreetmap.org/reverse?format=jsonv2" +
                "&lat=${point.latitude}&lon=${point.longitude}" +
                "&accept-language=ru&extratags=1&namedetails=1&addressdetails=1"
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4_500
                readTimeout = 6_000
                setRequestProperty("User-Agent", "OfflineMaps-Android/1.0")
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode !in 200..299) return@withContext null
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseNominatimReverseJson(body, point)
        } catch (_: Throwable) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    @Serializable
    private data class PhotonCollectionDto(
        val features: List<PhotonFeatureDto> = emptyList()
    )

    @Serializable
    private data class PhotonFeatureDto(
        val geometry: PhotonGeometryDto? = null,
        val properties: PhotonPropsDto? = null
    )

    @Serializable
    private data class PhotonGeometryDto(
        val coordinates: List<Double> = emptyList()
    )

    @Serializable
    private data class PhotonPropsDto(
        @SerialName("osm_type") val osmType: String = "",
        @SerialName("osm_id") val osmId: Long = 0L,
        @SerialName("osm_key") val osmKey: String? = null,
        @SerialName("osm_value") val osmValue: String? = null,
        val name: String? = null,
        val street: String? = null,
        val housenumber: String? = null,
        val district: String? = null,
        val city: String? = null,
        val state: String? = null,
        val country: String? = null
    )

    @Serializable
    private data class NominatimReverseDto(
        @SerialName("place_id") val placeId: Long = 0L,
        @SerialName("osm_type") val osmType: String = "",
        @SerialName("osm_id") val osmId: Long = 0L,
        val lat: String? = null,
        val lon: String? = null,
        val category: String? = null,
        val type: String? = null,
        val name: String? = null,
        @SerialName("display_name") val displayName: String? = null,
        val address: Map<String, String> = emptyMap(),
        val extratags: Map<String, String> = emptyMap(),
        val namedetails: Map<String, String> = emptyMap()
    )

    @Serializable
    private data class NominatimResultDto(
        @SerialName("place_id") val placeId: Long = 0L,
        @SerialName("osm_type") val osmType: String = "",
        @SerialName("osm_id") val osmId: Long = 0L,
        val lat: String,
        val lon: String,
        val name: String? = null,
        @SerialName("display_name") val displayName: String? = null,
        val category: String? = null,
        val type: String? = null,
        val address: Map<String, String> = emptyMap(),
        val extratags: Map<String, String> = emptyMap(),
        val namedetails: Map<String, String> = emptyMap()
    )

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parsePhotonJson(rawJson: String): List<MapPlace> {
            val dto = runCatching {
                json.decodeFromString<PhotonCollectionDto>(rawJson)
            }.getOrNull() ?: return emptyList()

            return dto.features.mapNotNull { feature ->
                val coords = feature.geometry?.coordinates ?: return@mapNotNull null
                if (coords.size < 2) return@mapNotNull null
                val lon = coords[0]
                val lat = coords[1]
                val props = feature.properties ?: return@mapNotNull null

                val street = props.street?.trim().orEmpty()
                val house = props.housenumber?.trim().orEmpty()
                val streetAddr = listOf(street, house).filter { it.isNotEmpty() }.joinToString(", ")
                val city = props.city?.trim().orEmpty()
                val state = props.state?.trim().orEmpty()
                val areaSuffix = listOf(city, state).filter { it.isNotEmpty() && !it.equals(props.name, true) }
                    .distinct()
                    .joinToString(", ")

                val rawName = props.name?.trim()?.takeIf { it.isNotEmpty() }
                val isAddressOnly = rawName == null
                val title = rawName
                    ?: streetAddr.takeIf { it.isNotEmpty() }
                    ?: areaSuffix.takeIf { it.isNotEmpty() }
                    ?: return@mapNotNull null

                val addressLine = when {
                    rawName != null && streetAddr.isNotEmpty() ->
                        listOf(streetAddr, city).filter { it.isNotEmpty() }.joinToString(", ")
                    rawName != null -> areaSuffix
                    else -> areaSuffix
                }.takeIf { it.isNotEmpty() }

                val rawClass = props.osmKey
                val rawSub = props.osmValue
                val catKey = when {
                    isAddressOnly && house.isNotEmpty() -> "building"
                    isAddressOnly && street.isNotEmpty() -> "street"
                    else -> (rawSub ?: rawClass ?: "place").lowercase()
                }
                val catLabel = when {
                    isAddressOnly && (house.isNotEmpty() || street.isNotEmpty()) -> "Адрес"
                    else -> PlaceCategoryMapper.labelRu(rawClass, rawSub)
                }

                val encoded = PlaceDetailsCodec.encodeToSubtitle(PlaceDetails(address = addressLine))
                val id = if (props.osmId > 0L) "ph_${props.osmType}_${props.osmId}" else "ph_${lat}_${lon}"
                MapPlace(
                    id = id,
                    name = title,
                    categoryKey = catKey,
                    categoryLabelRu = catLabel,
                    filterGroup = PlaceCategoryMapper.filterGroup(rawClass, rawSub, isSaved = false),
                    point = GeoPoint(lat, lon),
                    subtitle = encoded,
                    isSavedWaypoint = false
                )
            }
        }

        fun parseNominatimJson(rawJson: String): List<MapPlace> {
            val dtos = runCatching {
                json.decodeFromString<List<NominatimResultDto>>(rawJson)
            }.getOrDefault(emptyList())

            return dtos.mapNotNull { dto ->
                val lat = dto.lat.toDoubleOrNull() ?: return@mapNotNull null
                val lon = dto.lon.toDoubleOrNull() ?: return@mapNotNull null

                val road = dto.address["road"]?.trim().orEmpty()
                val house = dto.address["house_number"]?.trim().orEmpty()
                val city = (dto.address["city"] ?: dto.address["town"] ?: dto.address["village"])?.trim().orEmpty()
                val streetAddr = listOf(road, house).filter { it.isNotEmpty() }.joinToString(", ")
                val fullDisplay = dto.displayName.orEmpty().trim()

                val explicitName = PlaceCategoryMapper.pickLocalizedName(
                    nameRu = dto.namedetails["name:ru"],
                    nameDefault = dto.name,
                    nameEn = dto.namedetails["name:en"]
                )
                val isAddressOnly = explicitName == null && streetAddr.isNotEmpty()
                val shortName = explicitName
                    ?: streetAddr.takeIf { it.isNotEmpty() }
                    ?: fullDisplay.substringBefore(',').trim().takeIf { it.isNotEmpty() }
                    ?: return@mapNotNull null

                val addrValue = when {
                    explicitName != null && streetAddr.isNotEmpty() ->
                        listOf(streetAddr, city).filter { it.isNotEmpty() }.joinToString(", ")
                    city.isNotEmpty() -> city
                    else -> fullDisplay.substringAfter(',', "").trim()
                }.takeIf { it.isNotEmpty() }

                val extra = dto.extratags
                val hours = extra["opening_hours"]?.trim()?.takeIf { it.isNotEmpty() }
                    ?.let(OverpassPoiLoader::localizeOpeningHours)
                val phone = (extra["phone"] ?: extra["contact:phone"])?.trim()?.takeIf { it.isNotEmpty() }
                val website = PlaceDetailsCodec.normalizeWebsiteUrl(
                    raw = extra["website"] ?: extra["contact:website"] ?: extra["url"],
                    vkTag = extra["contact:vk"]
                )
                val photoUrl = PlaceDetailsCodec.resolveOsmImageUrl(
                    imageTag = extra["image"],
                    commonsTag = extra["wikimedia_commons"]
                )
                val encoded = PlaceDetailsCodec.encodeToSubtitle(
                    PlaceDetails(
                        address = addrValue,
                        openingHours = hours,
                        phone = phone,
                        website = website,
                        photoUrl = photoUrl
                    )
                )

                val rawClass = dto.category
                val rawSub = dto.type
                val catLabel = if (isAddressOnly) "Адрес" else PlaceCategoryMapper.labelRu(rawClass, rawSub)
                MapPlace(
                    id = if (dto.osmId > 0L) "osm_${dto.osmType}_${dto.osmId}" else "osm_${dto.placeId}_${lat}_${lon}",
                    name = shortName,
                    categoryKey = if (isAddressOnly) "building" else (rawSub ?: rawClass ?: "place").lowercase(),
                    categoryLabelRu = catLabel,
                    filterGroup = PlaceCategoryMapper.filterGroup(rawClass, rawSub, isSaved = false),
                    point = GeoPoint(lat, lon),
                    subtitle = encoded,
                    isSavedWaypoint = false
                )
            }
        }

        fun parseNominatimReverseJson(rawJson: String, fallbackPoint: GeoPoint): MapPlace? {
            val dto = runCatching {
                json.decodeFromString<NominatimReverseDto>(rawJson)
            }.getOrNull() ?: return null

            val lat = dto.lat?.toDoubleOrNull() ?: fallbackPoint.latitude
            val lon = dto.lon?.toDoubleOrNull() ?: fallbackPoint.longitude
            val road = dto.address["road"]?.trim().orEmpty()
            val house = dto.address["house_number"]?.trim().orEmpty()
            val city = (dto.address["city"] ?: dto.address["town"] ?: dto.address["village"])?.trim().orEmpty()
            val streetAddr = listOf(road, house).filter { it.isNotEmpty() }.joinToString(", ")
            val fullAddr = listOf(streetAddr, city).filter { it.isNotEmpty() }.joinToString(", ")
                .ifEmpty { dto.displayName.orEmpty().trim() }
                .takeIf { it.isNotEmpty() }

            val displayName = PlaceCategoryMapper.pickLocalizedName(
                nameRu = dto.namedetails["name:ru"],
                nameDefault = dto.name,
                nameEn = dto.namedetails["name:en"]
            ) ?: streetAddr.takeIf { it.isNotEmpty() }
                ?: fullAddr?.substringBefore(',')?.trim()?.takeIf { it.isNotEmpty() }
                ?: return null

            val extra = dto.extratags
            val hours = extra["opening_hours"]?.trim()?.takeIf { it.isNotEmpty() }
                ?.let(OverpassPoiLoader::localizeOpeningHours)
            val phone = (extra["phone"] ?: extra["contact:phone"])?.trim()?.takeIf { it.isNotEmpty() }
            val website = PlaceDetailsCodec.normalizeWebsiteUrl(
                raw = extra["website"] ?: extra["contact:website"] ?: extra["url"],
                vkTag = extra["contact:vk"]
            )
            val photoUrl = PlaceDetailsCodec.resolveOsmImageUrl(
                imageTag = extra["image"],
                commonsTag = extra["wikimedia_commons"]
            )
            val encoded = PlaceDetailsCodec.encodeToSubtitle(
                PlaceDetails(
                    address = fullAddr,
                    openingHours = hours,
                    phone = phone,
                    website = website,
                    photoUrl = photoUrl
                )
            )
            val rawClass = dto.category
            val rawSub = dto.type
            val idPrefix = if (dto.osmId > 0L) "osm_${dto.osmType}_${dto.osmId}" else "osm_${dto.placeId}"
            return MapPlace(
                id = idPrefix,
                name = displayName,
                categoryKey = (rawSub ?: rawClass ?: "place").lowercase(),
                categoryLabelRu = PlaceCategoryMapper.labelRu(rawClass, rawSub),
                filterGroup = PlaceCategoryMapper.filterGroup(rawClass, rawSub, isSaved = false),
                point = GeoPoint(lat, lon),
                subtitle = encoded,
                isSavedWaypoint = false
            )
        }
    }
}
