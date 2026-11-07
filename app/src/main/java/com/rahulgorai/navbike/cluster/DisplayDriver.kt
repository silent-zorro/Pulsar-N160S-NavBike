package com.rahulgorai.navbike.cluster

import android.os.Handler
import android.os.Looper
import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.ble.ClusterLink
import com.rahulgorai.navbike.protocol.CallStateCode

/**
 * Sequences the cluster's call display when Nav Bike borrows it (messages, song, ○ button mode).
 *
 * The cluster keeps the name it got when a call started, so changing a borrowed text in place
 * didn't show (seen on the bike). A real call always ends with ENDED; a borrowed one does the
 * same — exactly one short ENDED gap per change of borrowed text, or when leaving it.
 * ○ presses need no gap: the bike log shows them arriving continuously while "incoming".
 */
object DisplayDriver {
    /** How long ENDED is held so at least one heartbeat carries it (heartbeat is 1 s). */
    const val ENDED_MS = 1100L

    private val main = Handler(Looper.getMainLooper())
    private var endedUntil = 0L
    /** What the display is meant to show once any gap is over. */
    private var targetState = CallStateCode.NONE
    private var targetText = ""
    private var targetBorrowed = false
    /** What was last actually sent, for logging real changes only. */
    private var sentState = CallStateCode.NONE
    private var sentText = ""

    /** Short gap used to clear the cluster's ○ latch after a press on a borrowed display. */
    const val REARM_MS = 400L

    /**
     * End the borrowed call for [REARM_MS], then show it again. The cluster latches "accepted"
     * after a ○ tap and ignores further taps until the call display ends; this clears it so the
     * next tap counts. Not used on real calls (there a tap really answers).
     */
    @Synchronized
    fun rearm(reason: String) {
        val now = System.currentTimeMillis()
        endedUntil = maxOf(endedUntil, now + REARM_MS)
        AppState.log("Display: re-arm ($reason)")
        ClusterLink.pushGeneral()
        main.postDelayed({ ClusterLink.pushGeneral() }, REARM_MS + 30)
    }

    @Synchronized
    fun resolve(state: CallStateCode, text: String, borrowed: Boolean, now: Long = System.currentTimeMillis()): Pair<CallStateCode, String> {
        val changed = state != targetState || text != targetText
        if (changed) {
            val leavingBorrowedCall = targetBorrowed && targetState in CALL_STATES
            val toRealCall = !borrowed && state in CALL_STATES
            if (leavingBorrowedCall && !toRealCall && state != CallStateCode.ENDED) {
                // One gap per change. The target moves now, so the next beat doesn't re-trigger.
                endedUntil = now + ENDED_MS
                main.postDelayed({ ClusterLink.pushGeneral() }, ENDED_MS + 50)
            }
            targetState = state; targetText = text; targetBorrowed = borrowed
        }
        val out = if (now < endedUntil) CallStateCode.ENDED to "" else state to text
        if (out.first != sentState || out.second != sentText) {
            AppState.log("Display: ${out.first.name.lowercase()}" + (if (out.second.isNotEmpty()) " '${out.second}'" else "") + (if (borrowed) " (borrowed)" else ""))
            sentState = out.first; sentText = out.second
        }
        return out
    }

    private val CALL_STATES = setOf(CallStateCode.INCOMING, CallStateCode.ACTIVE, CallStateCode.OUTGOING)
}
