package com.rahulgorai.navbike.maps

import com.rahulgorai.navbike.data.SettingsState
import com.rahulgorai.navbike.data.TextMode
import com.rahulgorai.navbike.protocol.TbtFrame
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Turns the latest Maps snapshot into the frame to send *right now*.
 *
 * Feature 1 (text line): picks instruction / road per [TextMode], and replaces it with a
 * speed warning while the rider is over their own limit.
 * Feature 2 (smooth countdown): Maps only re-posts its notification when the rounded distance
 * changes ("6.6 km" -> "6.5 km"), so the cluster would sit on one number for 100 m at a time.
 * Between posts the distance is extrapolated from speed (GPS when available, otherwise the
 * rate the Maps numbers themselves have been falling), never past the next rounding step,
 * so it can't run ahead of what Maps will say next.
 */
class NavEngine {
    private var nav: NavState? = null
    private var anchorAt = 0L
    private var anchorStep = 0
    private var anchorTotal = 0
    private var estSpeed = 0.0         // m/s from Maps deltas
    @Volatile var gpsSpeed: Double? = null  // m/s
    @Volatile var gpsSpeedAt = 0L

    val current: NavState? get() = nav

    fun update(n: NavState, now: Long = System.currentTimeMillis()) {
        val prev = nav
        if (prev != null && prev.instruction == n.instruction && n.stepMeters < prev.stepMeters) {
            val dt = (now - anchorAt) / 1000.0
            if (dt in 0.5..30.0) {
                val v = (anchorStep - n.stepMeters) / dt
                if (v in 0.5..45.0) estSpeed = if (estSpeed == 0.0) v else estSpeed * 0.6 + v * 0.4
            }
        }
        nav = n
        anchorAt = now
        anchorStep = n.stepMeters
        anchorTotal = n.totalMeters
    }

    fun clear() { nav = null; estSpeed = 0.0 }

    /** Metres the rounded value can drop before Maps would show the next number. */
    internal fun granularity(m: Int): Int = when {
        m >= 10_000 -> 1000
        m >= 1000 -> 100
        m >= 300 -> 50
        else -> 10
    }

    fun speedMs(now: Long): Double {
        val g = gpsSpeed
        return if (g != null && now - gpsSpeedAt < 5000) g else estSpeed
    }

    data class Out(val frame: ByteArray, val step: Int, val total: Int, val text: String)

    fun frame(s: SettingsState, ack: Int, speedKmh: Int?, now: Long = System.currentTimeMillis()): Out? {
        val n = nav ?: return null
        var step = n.stepMeters
        var total = n.totalMeters
        if (s.smoothing) {
            val elapsed = min((now - anchorAt) / 1000.0, 15.0)
            val d = (speedMs(now) * elapsed).roundToInt()
            if (d > 0) {
                step = max(max(anchorStep - d, anchorStep - granularity(anchorStep) + 1), 0)
                total = max(max(anchorTotal - d, anchorTotal - 250), step)
            }
        }
        val text = when {
            s.speedAlertKmh > 0 && speedKmh != null && speedKmh > s.speedAlertKmh -> "SLOW DOWN $speedKmh KMH"
            s.textMode == TextMode.INSTRUCTION -> n.instruction
            s.textMode == TextMode.ROAD -> n.road.ifEmpty { n.instruction }
            else -> n.clusterText
        }
        return Out(n.toFrame(s.blink, step, total, TbtFrame.sanitizeText(text), ack), step, total, text)
    }
}
