package com.offlinemaps.phone.places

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
 * Free, keyless OpenStreetMap Nominatim place search with Russian localization.
 * Used strictly as an optional online enhancement — offline vector POI browsing and saved
 * Room waypoints continue working with zero internet access.
 */
@Singleton
class NominatimPlaceSearcher @Inject constructor() {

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
                "https://nominatim.openstreetmap.org/search?format=jsonv2&accept-language=ru&limit=$limit$viewboxParam&q=$encoded"

            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6_000
                readTimeout = 8_000
                setRequestProperty("User-Agent", "OfflineMaps-Android/1.0")
            }
            if (connection.responseCode !in 200..299) return@withContext emptyList()
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            parseNominatimJson(body)
        } catch (_: Throwable) {
            // Gracefully degrade when offline / in airplane mode.
            emptyList()
        } finally {
            connection?.disconnect()
        }
    }

    @Serializable
    private data class NominatimResultDto(
        @SerialName("place_id") val placeId: Long = 0L,
        val lat: String,
        val lon: String,
        val name: String? = null,
        @SerialName("display_name") val displayName: String? = null,
        val category: String? = null,
        val type: String? = null
    )

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parseNominatimJson(rawJson: String): List<MapPlace> {
            val dtos = runCatching {
                json.decodeFromString<List<NominatimResultDto>>(rawJson)
            }.getOrDefault(emptyList())

            return dtos.mapNotNull { dto ->
                val lat = dto.lat.toDoubleOrNull() ?: return@mapNotNull null
                val lon = dto.lon.toDoubleOrNull() ?: return@mapNotNull null
                val full = dto.displayName.orEmpty()
                val shortName = dto.name?.takeIf { it.isNotBlank() }
                    ?: full.substringBefore(',').trim().takeIf { it.isNotEmpty() }
                    ?: return@mapNotNull null
                val subtitle = full.substringAfter(',', "").trim().takeIf { it.isNotEmpty() }
                val rawClass = dto.category
                val rawSub = dto.type
                MapPlace(
                    id = "osm_${dto.placeId}_${lat}_${lon}",
                    name = shortName,
                    categoryKey = (rawSub ?: rawClass ?: "place").lowercase(),
                    categoryLabelRu = PlaceCategoryMapper.labelRu(rawClass, rawSub),
                    filterGroup = PlaceCategoryMapper.filterGroup(rawClass, rawSub, isSaved = false),
                    point = GeoPoint(lat, lon),
                    subtitle = subtitle,
                    isSavedWaypoint = false
                )
            }
        }
    }
}
