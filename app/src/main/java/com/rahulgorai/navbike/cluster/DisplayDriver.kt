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
    private var targetLive = false
    /** What was last actually sent, for logging real changes only. */
    private var sentState = CallStateCode.NONE
    private var sentText = ""

    /**
     * A fresh link: the cluster dropped its call display when the link went, so forget what we
     * think it shows and open with a short ENDED. The first borrowed text then arrives as a new
     * call start, which is when the cluster reads the name. (Bike log 2026-11-09: after an
     * auto-reconnect the standing message stayed blank until it was toggled off and on.)
     */
    @Synchronized
    fun onConnected(now: Long = System.currentTimeMillis()) {
        targetState = CallStateCode.NONE; targetText = ""; targetBorrowed = false; targetLive = false
        sentState = CallStateCode.NONE; sentText = ""
        endedUntil = now + ENDED_MS
        main.postDelayed({ ClusterLink.pushGeneral() }, ENDED_MS + 50)
    }

    @Synchronized
    fun resolve(state: CallStateCode, text: String, borrowed: Boolean, live: Boolean = false, now: Long = System.currentTimeMillis()): Pair<CallStateCode, String> {
        val changed = state != targetState || text != targetText
        if (changed) {
            val leavingBorrowedCall = targetBorrowed && targetState in CALL_STATES
            val toRealCall = !borrowed && state in CALL_STATES
            // Live text (nav ETA / distance) changing within the same call state: update in place.
            val inPlace = live && targetLive && state == targetState
            if (!inPlace && leavingBorrowedCall && !toRealCall && state != CallStateCode.ENDED) {
                // One gap per change. The target moves now, so the next beat doesn't re-trigger.
                endedUntil = now + ENDED_MS
                main.postDelayed({ ClusterLink.pushGeneral() }, ENDED_MS + 50)
            }
            targetState = state; targetText = text; targetBorrowed = borrowed; targetLive = live
        }
        val out = if (now < endedUntil) CallStateCode.ENDED to "" else state to text
        if (out.first != sentState || out.second != sentText) {
            // Nav ETA / distance switches every few seconds — not worth a log line each time.
            if (!(live && targetLive && out.first == sentState)) AppState.log("Display: ${out.first.name.lowercase()}" + (if (out.second.isNotEmpty()) " '${out.second}'" else "") + (if (borrowed) " (borrowed)" else ""))
            sentState = out.first; sentText = out.second
        }
        return out
    }

    private val CALL_STATES = setOf(CallStateCode.INCOMING, CallStateCode.ACTIVE, CallStateCode.OUTGOING)
}
