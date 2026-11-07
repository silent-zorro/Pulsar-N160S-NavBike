package com.rahulgorai.navbike.cluster

import android.os.Handler
import android.os.Looper
import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.ble.ClusterLink
import com.rahulgorai.navbike.protocol.CallStateCode

/**
 * Sequences the cluster's call display when Nav Bike borrows it (messages, song, ○ button mode).
 *
 * Observed on the N160 S: the cluster takes the name and arms the ○ button when a call *starts*.
 * Holding the same "incoming call" while changing the text, or after a ○ press, it keeps the old
 * text and stops forwarding presses. A real call always ends with ENDED before the next one,
 * so a borrowed display does the same: ENDED for a moment, then the new call state.
 */
object DisplayDriver {
    /** How long ENDED is held so at least one heartbeat carries it (heartbeat is 1 s). */
    const val ENDED_MS = 900L

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var endedUntil = 0L
    @Volatile private var lastState = CallStateCode.NONE
    @Volatile private var lastText = ""
    @Volatile private var lastBorrowed = false

    /** End the borrowed call for a beat so the cluster re-arms (after a ○ press, say). */
    fun rearm(reason: String) {
        endedUntil = System.currentTimeMillis() + ENDED_MS
        AppState.log("Display: re-arm ($reason)")
        ClusterLink.pushGeneral()
        // Push again right after the gap so the call display comes back without waiting a beat.
        main.postDelayed({ ClusterLink.pushGeneral() }, ENDED_MS + 50)
    }

    /**
     * Given what the heartbeat wants to show, return what to actually send.
     * [borrowed] is true when the call state is ours (message / song), false for a real call.
     */
    @Synchronized
    fun resolve(state: CallStateCode, text: String, borrowed: Boolean, now: Long = System.currentTimeMillis()): Pair<CallStateCode, String> {
        val wasBorrowedCall = lastBorrowed && lastState in CALL_STATES
        val changed = state != lastState || text != lastText
        // Leaving or changing a borrowed call: insert ENDED like a real call would.
        if (wasBorrowedCall && changed && now >= endedUntil && !(state == CallStateCode.ENDED)) {
            val toRealCall = !borrowed && state in CALL_STATES
            if (!toRealCall) {
                endedUntil = now + ENDED_MS
                main.postDelayed({ ClusterLink.pushGeneral() }, ENDED_MS + 50)
            }
        }
        val out = if (now < endedUntil) CallStateCode.ENDED to "" else state to text
        if (out.first != lastState || out.second != lastText) {
            AppState.log("Display: ${out.first.name.lowercase()}${if (out.second.isNotEmpty()) " '${out.second}'" else ""}${if (borrowed) " (borrowed)" else ""}")
        }
        // Remember the *intended* state while ENDED is showing, so the gap isn't re-triggered.
        if (now >= endedUntil) { lastState = state; lastText = text; lastBorrowed = borrowed }
        return out
    }

    private val CALL_STATES = setOf(CallStateCode.INCOMING, CallStateCode.ACTIVE, CallStateCode.OUTGOING)
}
