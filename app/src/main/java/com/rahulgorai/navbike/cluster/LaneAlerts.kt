package com.rahulgorai.navbike.cluster

import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.data.LaneScope
import com.rahulgorai.navbike.data.Settings
import com.rahulgorai.navbike.maps.LaneText
import com.rahulgorai.navbike.maps.NavState
import com.rahulgorai.navbike.protocol.CallStateCode
import com.rahulgorai.navbike.protocol.TbtFrame.Turn

/**
 * Lane / keep alerts. The N160 S top display only shows "TURN-XXXX" distances, never Maps'
 * wording, so "Keep right to take the flyover" never reached the rider. When the next manoeuvre
 * is a keep / fork / ramp / merge (or any turn, per setting) and it is within the rider's
 * distance, put a short version in the bottom display, then clear it once that step is passed.
 */
object LaneAlerts {
    /** Long enough to read twice; cleared earlier once the manoeuvre is passed. */
    private const val SHOW_SECONDS = 15

    private var announcedFor: String? = null
    private var shownText: String? = null

    private fun key(n: NavState) = "${n.turn}|${n.instruction}"

    fun onNav(n: NavState) {
        val s = Settings.now
        val k = key(n)
        // The manoeuvre we announced is behind us: take the alert down.
        if (announcedFor != null && announcedFor != k) clearOurs("passed")
        if (!s.full || !s.laneAlerts) return
        val relevant = when (s.laneScope) {
            LaneScope.LANES -> n.turn in LaneText.LANE_TURNS
            LaneScope.ALL_TURNS -> n.turn != Turn.STRAIGHT && n.turn != Turn.DESTINATION_REACHED
        }
        if (!relevant || k == announcedFor) return
        if (n.stepMeters <= 0 || n.stepMeters > s.laneAlertMeters) return
        val text = LaneText.build(n.turn, n.instruction, n.road)
        announcedFor = k
        shownText = text
        AppState.log("Lane alert at ${n.stepMeters} m: $text")
        ClusterMessages.show(text, CallStateCode.INCOMING, SHOW_SECONDS)
    }

    fun onNavEnded() = clearOurs("navigation ended")

    private fun clearOurs(why: String) {
        val mine = shownText
        announcedFor = null
        shownText = null
        if (mine != null && AppState.now.message?.text == mine) {
            AppState.log("Lane alert cleared ($why)")
            ClusterMessages.clear()
        }
    }
}
