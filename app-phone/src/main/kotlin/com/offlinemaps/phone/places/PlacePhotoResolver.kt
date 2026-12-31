package com.offlinemaps.phone.places

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resolves and caches place photographs (zero paid API keys):
 * 1. Explicit OSM `image` / `wikimedia_commons` URL already stored in [PlaceDetails.photoUrl].
 * 2. Wikidata `P856` (website) and `P18` (image) claims when `wikidata`/`brand:wikidata` is present.
 * 3. OpenGraph `og:image` / `twitter:image` meta tag from the place's own website.
 * 4. Russian Wikipedia REST summary thumbnail for named places/landmarks.
 * 5. Wikimedia Commons Geosearch (nearby geotagged photo, 500px thumbnail).
 *
 * Downloaded bitmaps are stored in memory ([LruCache]) and on disk (`cacheDir/place_photos`)
 * so previously viewed photos continue showing 100% offline.
 */
@Singleton
class PlacePhotoResolver @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val memoryCache = LruCache<String, Bitmap>(24)
    private val diskCacheDir: File by lazy {
        File(context.cacheDir, "place_photos").apply { mkdirs() }
    }

    suspend fun resolvePhotoUrl(
        place: MapPlace,
        details: PlaceDetails,
        allowWebsiteOgImage: Boolean = true
    ): String? = withContext(Dispatchers.IO) {
        details.photoUrl?.takeIf { it.isNotBlank() }?.let { return@withContext it }

        if (allowWebsiteOgImage) {
            details.website?.let { rawSite ->
                val normalized = PlaceDetailsCodec.normalizeWebsiteUrl(rawSite)
                if (normalized != null) {
                    val og = fetchOgImage(normalized)
                    if (!og.isNullOrBlank()) return@withContext og
                }
            }
        }

        // Only query Wikipedia / Commons geosearch for genuine landmarks & geography
        // (avoids absurd collisions like "Магнит" -> physics magnet or "Бристоль" -> UK city).
        if (!isLandmarkCategory(place.categoryKey)) return@withContext null

        val name = place.name.trim()
        if (name.length >= 3 &&
            name != "Точка на карте" &&
            !name.startsWith("Дом ") &&
            place.categoryLabelRu != "Адрес"
        ) {
            fetchWikipediaThumbnail(name)?.let { return@withContext it }
        }

        fetchCommonsGeosearchThumbnail(place.point.latitude, place.point.longitude)
    }

    suspend fun resolveWikidataWebsiteOnly(wikidataId: String): String? =
        resolveWikidataWebsiteAndPhoto(wikidataId).first

    suspend fun resolveWikidataWebsiteAndPhoto(wikidataId: String): Pair<String?, String?> =
        withContext(Dispatchers.IO) {
            val cleanId = wikidataId.trim()
            if (!cleanId.matches(Regex("""Q\d+"""))) return@withContext null to null
            var connection: HttpURLConnection? = null
            try {
                val endpoint = "https://www.wikidata.org/w/api.php?action=wbgetentities" +
                    "&ids=$cleanId&props=claims&format=json"
                connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 3_500
                    readTimeout = 4_500
                    setRequestProperty("User-Agent", USER_AGENT)
                    setRequestProperty("Accept", "application/json")
                }
                if (connection.responseCode !in 200..299) return@withContext null to null
                val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                extractWikidataWebsiteAndPhoto(body, cleanId)
            } catch (_: Throwable) {
                null to null
            } finally {
                connection?.disconnect()
            }
        }

    suspend fun loadBitmap(url: String): Bitmap? = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
            return@withContext null
        }

        memoryCache.get(cleanUrl)?.let { return@withContext it }

        val cacheFile = File(diskCacheDir, sha256Hex(cleanUrl) + ".img")
        if (cacheFile.exists() && cacheFile.length() > 0L) {
            decodeSampled(cacheFile.readBytes())?.let { bmp ->
                memoryCache.put(cleanUrl, bmp)
                return@withContext bmp
            }
        }

        val bytes = downloadBytesLimited(cleanUrl, MAX_IMAGE_BYTES) ?: return@withContext null
        val bitmap = decodeSampled(bytes) ?: return@withContext null
        runCatching { cacheFile.writeBytes(bytes) }
        memoryCache.put(cleanUrl, bitmap)
        bitmap
    }

    private fun fetchOgImage(siteUrl: String): String? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(siteUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 3_000
                readTimeout = 4_000
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "text/html,application/xhtml+xml")
            }
            if (connection.responseCode !in 200..299) return null
            val htmlBytes = connection.inputStream.use { readUpTo(it, MAX_HTML_PREVIEW_BYTES) }
            val html = htmlBytes.toString(Charsets.UTF_8)
            extractOgImageUrl(html, siteUrl)
        } catch (_: Throwable) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun fetchWikipediaThumbnail(title: String): String? {
        var connection: HttpURLConnection? = null
        return try {
            val encoded = URLEncoder.encode(title.replace(' ', '_'), "UTF-8")
            val endpoint = "https://ru.wikipedia.org/api/rest_v1/page/summary/$encoded"
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3_000
                readTimeout = 4_000
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode !in 200..299) return null
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            extractWikipediaThumbnail(body)
        } catch (_: Throwable) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun fetchCommonsGeosearchThumbnail(lat: Double, lon: Double): String? {
        var connection: HttpURLConnection? = null
        return try {
            val endpoint = "https://commons.wikimedia.org/w/api.php?action=query" +
                "&generator=geosearch&ggsprimary=all&ggsnamespace=6&ggsradius=45" +
                "&ggscoord=$lat|$lon&ggslimit=3&prop=imageinfo&iiprop=url&iiurlwidth=500&format=json"
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3_500
                readTimeout = 5_000
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode !in 200..299) return null
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            extractCommonsGeosearchThumbnail(body)
        } catch (_: Throwable) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun downloadBytesLimited(url: String, maxBytes: Int): ByteArray? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 4_000
                readTimeout = 6_000
                setRequestProperty("User-Agent", USER_AGENT)
            }
            if (connection.responseCode !in 200..299) return null
            val contentLength = connection.contentLength
            if (contentLength > maxBytes) return null
            connection.inputStream.use { stream ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) return null
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            }
        } catch (_: Throwable) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun readUpTo(stream: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4 * 1024)
        var total = 0
        while (total < maxBytes) {
            val read = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (read <= 0) break
            out.write(buf, 0, read)
            total += read
        }
        return out.toByteArray()
    }

    private fun decodeSampled(bytes: ByteArray, maxWidthPx: Int = 800): Bitmap? = runCatching {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        var sampleSize = 1
        while (boundsOpts.outWidth / sampleSize > maxWidthPx) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
    }.getOrNull()

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    @Serializable
    private data class WikiSummaryDto(
        val type: String? = null,
        val thumbnail: WikiThumbnailDto? = null
    )

    @Serializable
    private data class WikiThumbnailDto(
        val source: String? = null
    )

    companion object {
        private const val USER_AGENT = "OfflineMapsAndroid/1.0 (https://github.com/Timofeymelehin/offline-maps)"
        private const val MAX_HTML_PREVIEW_BYTES = 64 * 1024
        private const val MAX_IMAGE_BYTES = 3 * 1024 * 1024
        private val json = Json { ignoreUnknownKeys = true }

        private val LANDMARK_CATEGORIES = setOf(
            "museum", "attraction", "monument", "memorial", "viewpoint",
            "theatre", "cinema", "library", "art_gallery",
            "place_of_worship", "church", "mosque",
            "park", "garden", "castle", "palace", "bridge",
            "station", "railway", "aerodrome", "airport",
            "university", "city", "town", "village", "river", "lake", "peak", "water"
        )

        fun isLandmarkCategory(categoryKey: String): Boolean =
            categoryKey.trim().lowercase() in LANDMARK_CATEGORIES

        private val META_TAG_REGEX = Regex("""<meta\s+[^>]*>""", RegexOption.IGNORE_CASE)
        private val PROP_OR_NAME_REGEX = Regex("""(?:property|name)\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        private val CONTENT_REGEX = Regex("""content\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

        fun extractWikidataWebsiteAndPhoto(rawJson: String, wikidataId: String): Pair<String?, String?> {
            val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
                ?: return null to null
            val claims = (root["entities"] as? JsonObject)
                ?.get(wikidataId)?.let { it as? JsonObject }
                ?.get("claims")?.let { it as? JsonObject }
                ?: return null to null

            val website = firstStringClaimValue(claims, "P856")?.let {
                PlaceDetailsCodec.normalizeWebsiteUrl(it)
            }
            val photoUrl = firstStringClaimValue(claims, "P18")?.let { fileName ->
                PlaceDetailsCodec.resolveOsmImageUrl(null, "File:$fileName")
            }
            return website to photoUrl
        }

        private fun firstStringClaimValue(claims: JsonObject, prop: String): String? {
            val arr = claims[prop] as? JsonArray ?: return null
            val first = arr.firstOrNull() as? JsonObject ?: return null
            val mainsnak = first["mainsnak"] as? JsonObject ?: return null
            val datavalue = mainsnak["datavalue"] as? JsonObject ?: return null
            return datavalue["value"]?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotEmpty() }
        }

        fun extractCommonsGeosearchThumbnail(rawJson: String): String? {
            val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
                ?: return null
            val pages = (root["query"] as? JsonObject)
                ?.get("pages") as? JsonObject
                ?: return null

            for ((_, pageEl) in pages) {
                val page = pageEl as? JsonObject ?: continue
                val infoArr = page["imageinfo"] as? JsonArray ?: continue
                val info = infoArr.firstOrNull() as? JsonObject ?: continue
                val thumbUrl = info["thumburl"]?.jsonPrimitive?.content?.trim()
                    ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                if (thumbUrl != null) return thumbUrl
                val fallbackUrl = info["url"]?.jsonPrimitive?.content?.trim()
                    ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                if (fallbackUrl != null) return fallbackUrl
            }
            return null
        }

        fun extractOgImageUrl(html: String, baseUrl: String): String? {
            var twitterFallback: String? = null
            for (match in META_TAG_REGEX.findAll(html)) {
                val tag = match.value
                val key = PROP_OR_NAME_REGEX.find(tag)?.groupValues?.getOrNull(1)?.lowercase() ?: continue
                if (key != "og:image" && key != "twitter:image") continue
                val rawContent = CONTENT_REGEX.find(tag)?.groupValues?.getOrNull(1)?.trim() ?: continue
                if (rawContent.isEmpty()) continue
                val resolved = resolveUrl(baseUrl, rawContent) ?: continue
                if (key == "og:image") return resolved
                if (twitterFallback == null) twitterFallback = resolved
            }
            return twitterFallback
        }

        fun extractWikipediaThumbnail(rawJson: String): String? {
            val dto = runCatching { json.decodeFromString<WikiSummaryDto>(rawJson) }.getOrNull() ?: return null
            if (dto.type == "disambiguation") return null
            return dto.thumbnail?.source?.trim()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        }

        private fun resolveUrl(baseUrl: String, candidate: String): String? = runCatching {
            val resolved = URI(baseUrl).resolve(candidate).toString()
            if (resolved.startsWith("http://") || resolved.startsWith("https://")) resolved else null
        }.getOrNull()
    }
}
