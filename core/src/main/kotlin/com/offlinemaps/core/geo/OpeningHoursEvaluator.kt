package com.offlinemaps.core.geo

import java.util.Calendar

enum class OpenState {
    OPEN_24_7,
    OPEN,
    CLOSED,
    UNKNOWN
}

data class OpenStatus(
    val state: OpenState,
    val labelRu: String
)

/**
 * Pure Kotlin offline evaluator for OSM `opening_hours` strings (including localized Russian labels).
 * Handles 24/7, day ranges (Mo-Fr / Пн–Пт), overnight shifts (16:00-03:00), and closed/off rules.
 */
object OpeningHoursEvaluator {

    private val DAY_TOKENS = mapOf(
        "mo" to 1, "mon" to 1, "пн" to 1,
        "tu" to 2, "tue" to 2, "вт" to 2,
        "we" to 3, "wed" to 3, "ср" to 3,
        "th" to 4, "thu" to 4, "чт" to 4,
        "fr" to 5, "fri" to 5, "пт" to 5,
        "sa" to 6, "sat" to 6, "сб" to 6,
        "su" to 7, "sun" to 7, "вс" to 7
    )

    private val TIME_RANGE_REGEX = Regex("""(\d{1,2}):(\d{2})\s*[-–]\s*(\d{1,2}):(\d{2})""")
    private val DAY_RANGE_REGEX = Regex("""([a-zа-яё]{2,3})\s*[-–]\s*([a-zа-яё]{2,3})""", RegexOption.IGNORE_CASE)
    private val SINGLE_DAY_REGEX = Regex("""\b([a-zа-яё]{2,3})\b""", RegexOption.IGNORE_CASE)

    fun evaluateNow(rawHours: String?): OpenStatus {
        val cal = Calendar.getInstance()
        val calDay = cal.get(Calendar.DAY_OF_WEEK)
        val isoDay = when (calDay) {
            Calendar.MONDAY -> 1
            Calendar.TUESDAY -> 2
            Calendar.WEDNESDAY -> 3
            Calendar.THURSDAY -> 4
            Calendar.FRIDAY -> 5
            Calendar.SATURDAY -> 6
            else -> 7
        }
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return evaluate(rawHours, isoDay, minuteOfDay)
    }

    /**
     * @param dayOfWeekIso 1 = Monday .. 7 = Sunday
     * @param minuteOfDay 0..1439
     */
    fun evaluate(rawHours: String?, dayOfWeekIso: Int, minuteOfDay: Int): OpenStatus {
        val clean = rawHours?.trim().orEmpty()
        if (clean.isEmpty()) return OpenStatus(OpenState.UNKNOWN, "")

        val lower = clean.lowercase()
        if (lower == "24/7" || lower.contains("круглосуточно")) {
            return OpenStatus(OpenState.OPEN_24_7, "Круглосуточно")
        }

        val normalized = lower
            .replace("ежедневно", "mo-su")
            .replace("–", "-")
            .replace("—", "-")
            .replace("ph,", "")
            .replace("ph ", "")

        val segments = normalized.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        if (segments.isEmpty()) return OpenStatus(OpenState.UNKNOWN, "")

        var parsedAnyRule = false
        var matchedOpen = false
        var matchedClosed = false

        for (seg in segments) {
            val isOff = seg.contains("off") || seg.contains("closed") || seg.contains("выходной") || seg.contains("закрыто")
            val daysPart = seg.substringBefore(TIME_RANGE_REGEX.find(seg)?.value ?: "").trim()
            val ruleDays = parseDays(daysPart)

            val prevDay = if (dayOfWeekIso == 1) 7 else dayOfWeekIso - 1
            val appliesToday = ruleDays.isEmpty() || dayOfWeekIso in ruleDays
            val appliesYesterday = ruleDays.isEmpty() || prevDay in ruleDays

            if (isOff) {
                parsedAnyRule = true
                if (appliesToday) matchedClosed = true
                continue
            }

            val timeMatches = TIME_RANGE_REGEX.findAll(seg).toList()
            if (timeMatches.isEmpty()) continue
            parsedAnyRule = true

            for (tm in timeMatches) {
                val startMin = tm.groupValues[1].toInt() * 60 + tm.groupValues[2].toInt()
                val rawEndMin = tm.groupValues[3].toInt() * 60 + tm.groupValues[4].toInt()
                val endMin = when {
                    rawEndMin == 0 -> 24 * 60
                    else -> rawEndMin
                }

                if (endMin > startMin) {
                    // Normal same-day window, e.g. 09:00-21:00 or 10:00-24:00
                    if (appliesToday && minuteOfDay in startMin until endMin) {
                        matchedOpen = true
                    }
                } else {
                    // Overnight shift crossing midnight, e.g. 16:00-03:00
                    if ((appliesToday && minuteOfDay >= startMin) ||
                        (appliesYesterday && minuteOfDay < endMin)
                    ) {
                        matchedOpen = true
                    }
                }
            }
        }

        return when {
            !parsedAnyRule -> OpenStatus(OpenState.UNKNOWN, "")
            matchedOpen && !matchedClosed -> OpenStatus(OpenState.OPEN, "Открыто")
            else -> OpenStatus(OpenState.CLOSED, "Закрыто")
        }
    }

    private fun parseDays(daysPart: String): Set<Int> {
        if (daysPart.isBlank()) return emptySet()
        val result = mutableSetOf<Int>()
        for (part in daysPart.split(',').map { it.trim() }) {
            val rangeMatch = DAY_RANGE_REGEX.find(part)
            if (rangeMatch != null) {
                val start = DAY_TOKENS[rangeMatch.groupValues[1].lowercase()]
                val end = DAY_TOKENS[rangeMatch.groupValues[2].lowercase()]
                if (start != null && end != null) {
                    var d: Int = start
                    for (step in 0 until 7) {
                        result.add(d)
                        if (d == end) break
                        d = if (d == 7) 1 else d + 1
                    }
                    continue
                }
            }
            for (single in SINGLE_DAY_REGEX.findAll(part)) {
                DAY_TOKENS[single.groupValues[1].lowercase()]?.let { result.add(it) }
            }
        }
        return result
    }
}
