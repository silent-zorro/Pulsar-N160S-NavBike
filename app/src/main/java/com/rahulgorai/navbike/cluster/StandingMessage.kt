package com.rahulgorai.navbike.cluster

import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.LinkState
import com.rahulgorai.navbike.data.Settings
import com.rahulgorai.navbike.protocol.CallStateCode

/**
 * A rider-set message shown in the bottom display whenever the bike is connected and Nav Bike is
 * not navigating — for a set time after each connect / end of navigation, or permanently.
 *
 * Shown the same way as one-off messages (a borrowed call display), so while it is up the ○
 * button rules also work. It steps aside for real calls, one-off messages and navigation.
 */
object StandingMessage {
    @Volatile private var shownSince = 0L

    /** (Re)start the display window: on connect, when navigation ends, or when edited. */
    fun restart() {
        shownSince = System.currentTimeMillis()
        if (visible()) AppState.log("Standing message on: ${text()}")
    }

    fun text(): String = Settings.now.standingText
        .replace(Regex("[^\\x20-\\x7E]"), "").trim().take(ClusterMessages.MAX_LEN)

    fun visible(now: Long = System.currentTimeMillis()): Boolean {
        val s = Settings.now
        val live = AppState.now
        if (!s.full || !s.standingEnabled || text().isEmpty()) return false
        if (live.link != LinkState.READY || live.call != CallStateCode.NONE || live.nav != null) return false
        if (live.message != null && live.message.until > now) return false
        return s.standingSeconds == 0 || now - shownSince < s.standingSeconds * 1000L
    }

    /** Seconds left in the window, or null when it is always on / not showing. */
    fun secondsLeft(now: Long = System.currentTimeMillis()): Int? {
        val sec = Settings.now.standingSeconds
        if (sec == 0 || !visible(now)) return null
        return ((sec * 1000L - (now - shownSince)) / 1000).toInt().coerceAtLeast(0)
    }
}
