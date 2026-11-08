package com.rahulgorai.navbike.cluster

import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.LinkState
import com.rahulgorai.navbike.data.NavBottom
import com.rahulgorai.navbike.data.Settings
import com.rahulgorai.navbike.maps.NavState
import com.rahulgorai.navbike.protocol.CallStateCode

/**
 * What the cluster's bottom display shows while navigating, when no lane alert or call is up:
 * arrival time, distance left, or both switching every few seconds.
 */
object NavBottomText {
    /** Nav Bike provides the bottom text right now (navigating, mode wants it, no real call). */
    fun active(): Boolean {
        val s = Settings.now
        val live = AppState.now
        if (!s.full || live.link != LinkState.READY || live.call != CallStateCode.NONE || live.nav == null) return false
        return s.navBottom == NavBottom.ETA || s.navBottom == NavBottom.DISTANCE || s.navBottom == NavBottom.ALTERNATE
    }

    /** Navigating with "cluster's own" chosen: Nav Bike must leave the bottom display alone. */
    fun clusterOwnsBottom(): Boolean = Settings.now.navBottom == NavBottom.CLUSTER && AppState.now.nav != null

    fun text(now: Long = System.currentTimeMillis()): String {
        val n = AppState.now.nav ?: return ""
        val s = Settings.now
        return when (s.navBottom) {
            NavBottom.ETA -> eta(n)
            NavBottom.DISTANCE -> distance(n)
            else -> if ((now / (s.navBottomSeconds * 1000L)) % 2 == 0L) eta(n) else distance(n)
        }
    }

    // Dots, not colons: the cluster's text font is [0-9A-Z.] (Ride Connect filters to that set).
    fun eta(n: NavState) = "ETA %d.%02d %s".format(n.etaHour12, n.etaMinute, if (n.etaIsAm) "AM" else "PM")

    fun distance(n: NavState): String {
        val m = n.totalMeters
        return if (m < 1000) "$m M LEFT" else String.format(java.util.Locale.US, "%.1f KM LEFT", m / 1000.0)
    }
}
