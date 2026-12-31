package com.offlinemaps.core.geo

import com.offlinemaps.core.model.ConstellationCounts

/**
 * Lightweight parser for NMEA `$xxGSV` sentences (satellites in view per constellation).
 * Acts as a fallback when Android's `GnssStatus.Callback` lags or reports 0 on OEM HALs.
 */
class NmeaGsvParser(
    private val staleMs: Long = 8_000L
) {
    private val counts = HashMap<Constellation, Int>()
    private val timestamps = HashMap<Constellation, Long>()

    enum class Constellation {
        GPS, GLONASS, GALILEO, BEIDOU, OTHER
    }

    fun ingest(sentence: String, nowMs: Long): ConstellationCounts? {
        val trimmed = sentence.trim()
        if (!trimmed.startsWith("$")) return null
        val payload = trimmed.substringBefore('*')
        val parts = payload.split(',')
        if (parts.size < 4) return null

        val header = parts[0].uppercase()
        if (!header.endsWith("GSV") || header.length < 6) return null
        val talker = header.substring(1, 3)
        val constellation = when (talker) {
            "GP" -> Constellation.GPS
            "GL" -> Constellation.GLONASS
            "GA" -> Constellation.GALILEO
            "GB", "BD" -> Constellation.BEIDOU
            "GQ", "GI" -> Constellation.OTHER
            else -> return null
        }

        val parsed = parts[3].trim().toIntOrNull()?.coerceIn(0, 64) ?: return null
        val prevTs = timestamps[constellation]
        val prevCount = counts[constellation] ?: 0
        // Within a 1 Hz burst (e.g. dual-frequency L1 + L5 sentences), preserve the larger count.
        counts[constellation] = if (prevTs != null && nowMs - prevTs < 900L) {
            maxOf(prevCount, parsed)
        } else {
            parsed
        }
        timestamps[constellation] = nowMs

        expireStale(nowMs)
        return snapshot()
    }

    fun reset() {
        counts.clear()
        timestamps.clear()
    }

    private fun expireStale(nowMs: Long) {
        val iterator = timestamps.entries.iterator()
        while (iterator.hasNext()) {
            val (key, ts) = iterator.next()
            if (nowMs - ts > staleMs) {
                iterator.remove()
                counts.remove(key)
            }
        }
    }

    private fun snapshot(): ConstellationCounts = ConstellationCounts(
        gps = counts[Constellation.GPS] ?: 0,
        glonass = counts[Constellation.GLONASS] ?: 0,
        galileo = counts[Constellation.GALILEO] ?: 0,
        beidou = counts[Constellation.BEIDOU] ?: 0,
        other = counts[Constellation.OTHER] ?: 0
    )
}
