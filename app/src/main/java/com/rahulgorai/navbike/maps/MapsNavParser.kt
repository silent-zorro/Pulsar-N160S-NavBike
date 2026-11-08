package com.rahulgorai.navbike.maps

import com.rahulgorai.navbike.protocol.TbtFrame
import com.rahulgorai.navbike.protocol.TbtFrame.Turn
import java.util.Calendar
import java.util.Locale

/**
 * Turns the Google Maps navigation notification into a [NavState].
 *
 * Google Maps 26.x on Android 16 posts a ProgressStyle notification (category=navigation):
 *   title              "6.6 km · Keep right to take the flyover"
 *   subText            "Arrive 12:06 am"
 *   shortCriticalText  "6.6 km"
 *   progress           metres travelled, progressMax = route length in metres
 * Older versions use title = "200 m", text = "Turn left onto X", subText = "10 min · 3.2 km · 9:30 pm ETA".
 * Both layouts are handled.
 */
object MapsNavParser {

    data class Raw(
        val title: String?,
        val text: String?,
        val subText: String?,
        val bigText: String? = null,
        val shortCriticalText: String? = null,
        val progress: Int = 0,
        val progressMax: Int = 0,
    )

    private val DIST = Regex("""(\d+(?:[.,]\d+)?)\s*(km|m|mi|ft|yd)\b""", RegexOption.IGNORE_CASE)
    private val TIME = Regex("""(\d{1,2})[:.](\d{2})\s*([ap])?\.?\s*m?\.?""", RegexOption.IGNORE_CASE)
    private val SEPARATORS = Regex("""\s+[·•\-–—|]\s+""")

    fun parse(raw: Raw, now: Calendar = Calendar.getInstance()): NavState? {
        val title = raw.title?.trim().orEmpty()
        val text = (raw.text ?: raw.bigText)?.trim().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return null

        var stepMeters: Int? = null
        var instruction: String

        val titleParts = title.split(SEPARATORS, limit = 2)
        if (titleParts.size == 2 && isPureDistance(titleParts[0])) {
            stepMeters = parseDistance(titleParts[0])
            instruction = titleParts[1].trim()
        } else if (isPureDistance(title)) {
            stepMeters = parseDistance(title)
            instruction = text
        } else {
            instruction = title.ifEmpty { text }
        }
        if (stepMeters == null) stepMeters = raw.shortCriticalText?.let { parseDistance(it) }
        if (instruction.isEmpty()) instruction = text

        val totalMeters = when {
            raw.progressMax > 0 -> (raw.progressMax - raw.progress).coerceAtLeast(0)
            else -> raw.subText?.let { parseDistance(it) }
        } ?: stepMeters ?: 0

        val lower = instruction.lowercase(Locale.ROOT)
        val gps = if ("gps" in lower || "signal" in lower) TbtFrame.GPS_SEARCHING else TbtFrame.GPS_ACTIVE
        val parsed = ManeuverParser.parseDetailed(instruction)
        val turn = parsed.turn
        val exit = parsed.exit
        val clusterText = clusterText(instruction)

        val eta = parseEta(raw.subText) ?: parseEta(text.takeIf { it != instruction })
        val (h12, min, am) = eta ?: run {
            val c = now.clone() as Calendar
            Triple(if (c.get(Calendar.HOUR) == 0) 12 else c.get(Calendar.HOUR), c.get(Calendar.MINUTE), c.get(Calendar.AM_PM) == Calendar.AM)
        }

        return NavState(
            instruction = instruction,
            clusterText = clusterText,
            turn = turn,
            roundaboutExit = exit,
            stepMeters = stepMeters ?: totalMeters, // no distance shown (e.g. "Head north…") -> whole route, like the official app
            totalMeters = totalMeters,
            etaHour12 = h12,
            etaMinute = min,
            etaIsAm = am,
            gpsStatus = gps,
            road = roadName(instruction),
            turnConfident = parsed.confident,
        )
    }

    /** Road / landmark part of an instruction, or "" when there is none. */
    fun roadName(instruction: String): String {
        for (r in ROAD) {
            val road = r.find(instruction)?.groupValues?.get(1)?.trim()
            if (!road.isNullOrEmpty()) return road
        }
        return ""
    }

    private fun isPureDistance(s: String): Boolean {
        val m = DIST.find(s.trim()) ?: return false
        return m.range.first == 0 && m.range.last == s.trim().length - 1
    }

    /** "6.6 km" -> 6600, "200 m" -> 200, "1.2 mi" -> 1931, "500 ft" -> 152. */
    fun parseDistance(s: String): Int? {
        val m = DIST.find(s) ?: return null
        var num = m.groupValues[1]
        num = if (num.contains(',') && !num.contains('.')) {
            val after = num.substringAfter(',')
            if (after.length == 3) num.replace(",", "") else num.replace(',', '.')
        } else num.replace(",", "")
        val v = num.toDoubleOrNull() ?: return null
        val meters = when (m.groupValues[2].lowercase(Locale.ROOT)) {
            "km" -> v * 1000.0
            "m" -> v
            "mi" -> v * 1609.344
            "ft" -> v * 0.3048
            "yd" -> v * 0.9144
            else -> v
        }
        return meters.toInt()
    }

    /** "Arrive 12:06 am" / "9:30 pm ETA" / "ETA 21:30" -> (hour12, minute, isAm). */
    fun parseEta(s: String?): Triple<Int, Int, Boolean>? {
        if (s.isNullOrBlank()) return null
        val m = TIME.find(s) ?: return null
        var hour = m.groupValues[1].toIntOrNull() ?: return null
        val minute = m.groupValues[2].toIntOrNull() ?: return null
        if (minute > 59 || hour > 23) return null
        val ap = m.groupValues[3].lowercase(Locale.ROOT)
        val isAm: Boolean
        if (ap.isNotEmpty()) {
            isAm = ap == "a"
            if (hour == 0) hour = 12
        } else {
            isAm = hour < 12
            hour %= 12
            if (hour == 0) hour = 12
        }
        return Triple(hour, minute, isAm)
    }

    private val ROAD = listOf(
        Regex("""\bonto\s+(.+)$""", RegexOption.IGNORE_CASE),
        Regex("""\btowards?\s+(.+)$""", RegexOption.IGNORE_CASE),
        Regex("""\bto take the\s+(.+)$""", RegexOption.IGNORE_CASE),
        Regex("""\bon\s+(.+)$""", RegexOption.IGNORE_CASE),
    )

    /** Cluster shows 31 ASCII chars: the whole instruction if it fits, else the road name. */
    fun clusterText(instruction: String): String {
        val clean = TbtFrame.sanitizeText(instruction.replace("…", "").trim()).removeSuffix(".")
        val plain = instruction.replace(Regex("[^0-9a-zA-Z. ]"), " ").replace(Regex(" {2,}"), " ").trim()
        if (plain.length <= TbtFrame.MAX_TEXT) return plain
        for (r in ROAD) {
            val road = r.find(instruction)?.groupValues?.get(1)?.trim()
            if (!road.isNullOrEmpty()) return road
        }
        return clean
    }
}

/** English instruction text -> cluster turn symbol (+ roundabout exit). */
object ManeuverParser {
    private val EXIT_NUM = Regex("""(\d)(?:st|nd|rd|th)\s+exit""", RegexOption.IGNORE_CASE)
    private val EXIT_WORD = Regex("""\b(first|second|third|fourth|fifth|sixth|seventh)\s+exit""", RegexOption.IGNORE_CASE)
    private val WORDS = listOf("first", "second", "third", "fourth", "fifth", "sixth", "seventh")

    /** India drives on the left, so roundabouts are clockwise by default. */
    var leftHandTraffic = true

    /** [confident] is false when the turn was guessed (generic "continue", bare left/right, default). */
    data class Parsed(val turn: Turn, val exit: Int, val confident: Boolean)

    fun parse(instruction: String): Pair<Turn, Int> = parseDetailed(instruction).let { it.turn to it.exit }

    fun parseDetailed(instruction: String): Parsed {
        val r = parseInner(instruction)
        val s = instruction.lowercase(Locale.ROOT)
        val weak = r.first == Turn.STRAIGHT ||
            (r.first == Turn.TURN_LEFT || r.first == Turn.TURN_RIGHT) && !s.contains("turn")
        return Parsed(r.first, r.second, !weak)
    }

    private fun parseInner(instruction: String): Pair<Turn, Int> {
        val s = instruction.lowercase(Locale.ROOT)
        fun has(vararg w: String) = w.any { it in s }
        val left = Regex("""\bleft\b""").containsMatchIn(s)
        val right = Regex("""\bright\b""").containsMatchIn(s)

        if (has("roundabout", "rotary", "traffic circle") || (has("circle") && has("exit"))) {
            val exit = EXIT_NUM.find(s)?.groupValues?.get(1)?.toIntOrNull()
                ?: EXIT_WORD.find(s)?.groupValues?.get(1)?.let { WORDS.indexOf(it) + 1 }
                ?: 0
            val turn = if (leftHandTraffic) Turn.ROUNDABOUT_LEFT else Turn.ROUNDABOUT_RIGHT
            return turn to exit.coerceIn(0, 7)
        }
        val turn = when {
            has("u-turn", "u turn", "uturn") ->
                if (left) Turn.U_TURN_LEFT else if (right) Turn.U_TURN_RIGHT
                else if (leftHandTraffic) Turn.U_TURN_RIGHT else Turn.U_TURN_LEFT
            has("arrive", "destination", "you have arrived") -> Turn.DESTINATION_REACHED
            // The N160 S has no ferry glyphs (bike test) — keep going straight; the text says why.
            has("ferry") -> Turn.STRAIGHT
            has("sharp") && left -> Turn.TURN_SHARP_LEFT
            has("sharp") && right -> Turn.TURN_SHARP_RIGHT
            has("slight") && left -> Turn.TURN_SLIGHT_LEFT
            has("slight") && right -> Turn.TURN_SLIGHT_RIGHT
            s.startsWith("turn") && left -> Turn.TURN_LEFT
            s.startsWith("turn") && right -> Turn.TURN_RIGHT
            has("keep", "stay") && left -> Turn.KEEP_LEFT
            has("keep", "stay") && right -> Turn.KEEP_RIGHT
            has("fork") && left -> Turn.FORK_LEFT
            has("fork") && right -> Turn.FORK_RIGHT
            has("ramp", "exit", "slip road") && left -> Turn.RAMP_LEFT
            has("ramp", "exit", "slip road") && right -> Turn.RAMP_RIGHT
            has("merge") -> Turn.MERGE
            has("turn") && left -> Turn.TURN_LEFT
            has("turn") && right -> Turn.TURN_RIGHT
            has("head", "continue", "straight", "rerout", "proceed") -> Turn.STRAIGHT
            left -> Turn.TURN_LEFT
            right -> Turn.TURN_RIGHT
            else -> Turn.STRAIGHT
        }
        return turn to 0
    }
}
