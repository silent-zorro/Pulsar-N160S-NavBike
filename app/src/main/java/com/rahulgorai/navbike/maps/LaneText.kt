package com.rahulgorai.navbike.maps

import com.rahulgorai.navbike.protocol.TbtFrame.Turn
import java.util.Locale

/**
 * Short wording for lane / keep alerts in the cluster's bottom display, e.g.
 * "Keep right to take the flyover" -> "KEEP RIGHT - FLYOVER". Pure, so it is unit-tested.
 */
object LaneText {
    /** Manoeuvres where picking the wrong side of a split is the usual mistake. */
    val LANE_TURNS = setOf(Turn.KEEP_LEFT, Turn.KEEP_RIGHT, Turn.FORK_LEFT, Turn.FORK_RIGHT, Turn.RAMP_LEFT, Turn.RAMP_RIGHT, Turn.MERGE)

    private val LANDMARKS = listOf(
        "flyover" to "FLYOVER", "underpass" to "UNDERPASS", "bridge" to "BRIDGE",
        "service road" to "SERVICE ROAD", "expressway" to "EXPRESSWAY", "tunnel" to "TUNNEL",
        "toll" to "TOLL", "exit" to "EXIT",
    )

    fun base(turn: Turn): String = when (turn) {
        Turn.KEEP_LEFT -> "KEEP LEFT"
        Turn.KEEP_RIGHT -> "KEEP RIGHT"
        Turn.FORK_LEFT -> "LEFT FORK"
        Turn.FORK_RIGHT -> "RIGHT FORK"
        Turn.RAMP_LEFT -> "RAMP LEFT"
        Turn.RAMP_RIGHT -> "RAMP RIGHT"
        Turn.MERGE -> "MERGE"
        Turn.TURN_LEFT -> "TURN LEFT"
        Turn.TURN_RIGHT -> "TURN RIGHT"
        Turn.TURN_SLIGHT_LEFT -> "SLIGHT LEFT"
        Turn.TURN_SLIGHT_RIGHT -> "SLIGHT RIGHT"
        Turn.TURN_SHARP_LEFT -> "SHARP LEFT"
        Turn.TURN_SHARP_RIGHT -> "SHARP RIGHT"
        Turn.U_TURN_LEFT, Turn.U_TURN_RIGHT -> "U TURN"
        Turn.ROUNDABOUT_LEFT, Turn.ROUNDABOUT_RIGHT -> "ROUNDABOUT"
        else -> turn.name.replace('_', ' ')
    }

    /** "KEEP RIGHT - FLYOVER", "KEEP LEFT - NH 48", or just "KEEP LEFT"; at most [max] chars. */
    fun build(turn: Turn, instruction: String, road: String, max: Int = 30): String {
        val lower = instruction.lowercase(Locale.ROOT)
        val roadText = road.uppercase(Locale.ROOT).replace(Regex("[^A-Z0-9 .]"), " ").replace(Regex(" {2,}"), " ").trim()
            // "…stay on the right" isn't a road name.
            .takeUnless { it.matches(Regex("(THE )?(LEFT|RIGHT|STRAIGHT)( LANE| SIDE)?")) } ?: ""
        val detail = LANDMARKS.firstOrNull { (k, _) -> k in lower }?.second ?: roadText
        val b = base(turn)
        val out = if (detail.isEmpty()) b else "$b - $detail"
        return out.take(max).trim()
    }
}
