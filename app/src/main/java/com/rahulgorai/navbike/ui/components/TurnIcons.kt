package com.rahulgorai.navbike.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.TurnLeft
import androidx.compose.material.icons.filled.TurnRight
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material.icons.filled.ForkLeft
import androidx.compose.material.icons.filled.ForkRight
import androidx.compose.material.icons.filled.Merge
import androidx.compose.material.icons.filled.RampLeft
import androidx.compose.material.icons.filled.RampRight
import androidx.compose.material.icons.filled.RoundaboutLeft
import androidx.compose.material.icons.filled.RoundaboutRight
import androidx.compose.material.icons.filled.SportsScore
import androidx.compose.material.icons.filled.Straight
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.filled.TurnSharpLeft
import androidx.compose.material.icons.filled.TurnSharpRight
import androidx.compose.material.icons.filled.TurnSlightLeft
import androidx.compose.material.icons.filled.TurnSlightRight
import androidx.compose.material.icons.filled.UTurnLeft
import androidx.compose.material.icons.filled.UTurnRight
import androidx.compose.material.icons.filled.Warning
import androidx.compose.ui.graphics.vector.ImageVector
import com.rahulgorai.navbike.protocol.TbtFrame.Turn

/** The phone-side picture of what the cluster is showing. */
fun Turn.icon(): ImageVector = when (this) {
    Turn.TURN_LEFT -> Icons.Filled.TurnLeft
    Turn.TURN_RIGHT -> Icons.Filled.TurnRight
    Turn.TURN_SLIGHT_LEFT -> Icons.Filled.TurnSlightLeft
    Turn.TURN_SLIGHT_RIGHT -> Icons.Filled.TurnSlightRight
    Turn.TURN_SHARP_LEFT -> Icons.Filled.TurnSharpLeft
    Turn.TURN_SHARP_RIGHT -> Icons.Filled.TurnSharpRight
    Turn.STRAIGHT -> Icons.Filled.Straight
    Turn.MERGE -> Icons.Filled.Merge
    Turn.KEEP_LEFT, Turn.FORK_LEFT -> Icons.Filled.ForkLeft
    Turn.KEEP_RIGHT, Turn.FORK_RIGHT -> Icons.Filled.ForkRight
    Turn.RAMP_LEFT -> Icons.Filled.RampLeft
    Turn.RAMP_RIGHT -> Icons.Filled.RampRight
    Turn.ROUNDABOUT_LEFT -> Icons.Filled.RoundaboutLeft
    Turn.ROUNDABOUT_RIGHT -> Icons.Filled.RoundaboutRight
    Turn.U_TURN_LEFT -> Icons.Filled.UTurnLeft
    Turn.U_TURN_RIGHT -> Icons.Filled.UTurnRight
    Turn.FERRY -> Icons.Filled.DirectionsBoat
    Turn.FERRY_TRAIN -> Icons.Filled.Train
    Turn.DESTINATION_REACHED -> Icons.Filled.SportsScore
    Turn.WRONG_WAY -> Icons.Filled.Warning
}

fun Turn.label(): String = name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

fun fmtDist(m: Int): String = if (m < 1000) "$m m" else "%.1f km".format(m / 1000.0)
