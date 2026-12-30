package com.offlinemaps.core.gpx

import com.offlinemaps.core.geo.GeoMath
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.Track
import com.offlinemaps.core.model.TrackPoint
import com.offlinemaps.core.model.Waypoint
import java.time.Instant
import java.time.format.DateTimeParseException

/**
 * Pure Kotlin GPX 1.1 encoder and tolerant parser.
 * Zero dependency on Android XmlPullParser so it works identically in :core JVM tests.
 */
object GpxCodec {
    private val WPT_REGEX = Regex("""<wpt\b([^>]*)>(.*?)</wpt>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val TRKPT_REGEX = Regex("""<trkpt\b([^>]*?)(?:/>|>(.*?)</trkpt>)""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val TRK_NAME_REGEX = Regex("""<trk>.*?<name>(.*?)</name>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val ATTR_LAT_REGEX = Regex("""\blat\s*=\s*["']([-+]?\d+(?:\.\d+)?)["']""", RegexOption.IGNORE_CASE)
    private val ATTR_LON_REGEX = Regex("""\blon\s*=\s*["']([-+]?\d+(?:\.\d+)?)["']""", RegexOption.IGNORE_CASE)
    private val ELE_REGEX = Regex("""<ele>\s*([-+]?\d+(?:\.\d+)?)\s*</ele>""", RegexOption.IGNORE_CASE)
    private val TIME_REGEX = Regex("""<time>\s*([^<\s]+)\s*</time>""", RegexOption.IGNORE_CASE)
    private val NAME_REGEX = Regex("""<name>(.*?)</name>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val DESC_REGEX = Regex("""<desc>(.*?)</desc>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

    fun encode(track: Track, extraWaypoints: List<Waypoint> = emptyList()): String {
        val sb = StringBuilder(4096)
        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine(
            """<gpx version="1.1" creator="OfflineMaps" xmlns="http://www.topografix.com/GPX/1/1">"""
        )
        sb.appendLine("  <metadata>")
        sb.appendLine("    <name>${escapeXml(track.name)}</name>")
        sb.appendLine("    <time>${Instant.ofEpochMilli(track.startedAtMs)}</time>")
        sb.appendLine("  </metadata>")

        val allWaypoints = (track.waypoints + extraWaypoints).distinctBy { "${it.name}|${it.point.latitude}|${it.point.longitude}" }
        for (wpt in allWaypoints) {
            sb.appendLine("""  <wpt lat="${wpt.point.latitude}" lon="${wpt.point.longitude}">""")
            wpt.point.altitudeMeters?.let { sb.appendLine("    <ele>$it</ele>") }
            sb.appendLine("    <time>${Instant.ofEpochMilli(wpt.createdAtMs)}</time>")
            sb.appendLine("    <name>${escapeXml(wpt.name)}</name>")
            wpt.description?.let { sb.appendLine("    <desc>${escapeXml(it)}</desc>") }
            sb.appendLine("    <type>${escapeXml(wpt.category)}</type>")
            sb.appendLine("  </wpt>")
        }

        sb.appendLine("  <trk>")
        sb.appendLine("    <name>${escapeXml(track.name)}</name>")
        sb.appendLine("    <trkseg>")
        for (pt in track.points) {
            sb.appendLine("""      <trkpt lat="${pt.point.latitude}" lon="${pt.point.longitude}">""")
            pt.point.altitudeMeters?.let { sb.appendLine("        <ele>$it</ele>") }
            sb.appendLine("        <time>${Instant.ofEpochMilli(pt.timestampMs)}</time>")
            sb.appendLine("      </trkpt>")
        }
        sb.appendLine("    </trkseg>")
        sb.appendLine("  </trk>")
        sb.appendLine("</gpx>")
        return sb.toString()
    }

    fun decode(xml: String): Result<Track> = runCatching {
        require(xml.isNotBlank()) { "GPX content is empty" }
        require(xml.contains("<gpx", ignoreCase = true)) { "Missing <gpx> root element" }

        val now = System.currentTimeMillis()
        val trackName = TRK_NAME_REGEX.find(xml)?.groupValues?.get(1)?.let(::unescapeXml)?.trim()
            ?.takeIf { it.isNotEmpty() } ?: "Imported Track"

        val points = mutableListOf<TrackPoint>()
        var totalDistance = 0.0
        var elevationGain = 0.0

        for (match in TRKPT_REGEX.findAll(xml)) {
            val attrs = match.groupValues[1]
            val body = match.groupValues.getOrNull(2).orEmpty()
            val lat = ATTR_LAT_REGEX.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
            val lon = ATTR_LON_REGEX.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) continue

            val ele = ELE_REGEX.find(body)?.groupValues?.get(1)?.toDoubleOrNull()
            val timestamp = TIME_REGEX.find(body)?.groupValues?.get(1)?.let(::parseIsoTime) ?: now

            val geoPoint = GeoPoint(lat, lon, ele)
            points.lastOrNull()?.let { prev ->
                totalDistance += GeoMath.distanceMeters(prev.point, geoPoint)
                val prevEle = prev.point.altitudeMeters
                if (prevEle != null && ele != null && ele > prevEle) {
                    elevationGain += (ele - prevEle)
                }
            }
            points.add(
                TrackPoint(
                    point = geoPoint,
                    accuracyMeters = 10f,
                    timestampMs = timestamp
                )
            )
        }

        val waypoints = WPT_REGEX.findAll(xml).mapNotNull { match ->
            val attrs = match.groupValues[1]
            val body = match.groupValues[2]
            val lat = ATTR_LAT_REGEX.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: return@mapNotNull null
            val lon = ATTR_LON_REGEX.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: return@mapNotNull null
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return@mapNotNull null

            val ele = ELE_REGEX.find(body)?.groupValues?.get(1)?.toDoubleOrNull()
            val time = TIME_REGEX.find(body)?.groupValues?.get(1)?.let(::parseIsoTime) ?: now
            val name = NAME_REGEX.find(body)?.groupValues?.get(1)?.let(::unescapeXml)?.trim() ?: "Waypoint"
            val desc = DESC_REGEX.find(body)?.groupValues?.get(1)?.let(::unescapeXml)?.trim()

            Waypoint(
                name = name,
                description = desc,
                point = GeoPoint(lat, lon, ele),
                createdAtMs = time
            )
        }.toList()

        require(points.isNotEmpty() || waypoints.isNotEmpty()) {
            "GPX contains no valid track points or waypoints"
        }

        Track(
            name = trackName,
            startedAtMs = points.firstOrNull()?.timestampMs ?: waypoints.firstOrNull()?.createdAtMs ?: now,
            endedAtMs = points.lastOrNull()?.timestampMs,
            distanceMeters = totalDistance,
            elevationGainMeters = elevationGain,
            pointCount = points.size,
            isActive = false,
            points = points,
            waypoints = waypoints
        )
    }

    private fun parseIsoTime(raw: String): Long? = try {
        Instant.parse(raw).toEpochMilli()
    } catch (_: DateTimeParseException) {
        null
    }

    private fun escapeXml(input: String): String = buildString(input.length) {
        for (ch in input) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }

    private fun unescapeXml(input: String): String = input
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
}
