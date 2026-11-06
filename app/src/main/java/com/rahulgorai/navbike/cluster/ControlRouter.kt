package com.rahulgorai.navbike.cluster

import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.ble.ClusterLink
import com.rahulgorai.navbike.data.ButtonAction
import com.rahulgorai.navbike.data.Settings
import com.rahulgorai.navbike.phone.CallMonitor
import com.rahulgorai.navbike.phone.MediaMonitor
import com.rahulgorai.navbike.phone.PhoneStatusReader
import com.rahulgorai.navbike.phone.RideActions
import com.rahulgorai.navbike.protocol.Acks
import com.rahulgorai.navbike.protocol.AlertKind
import com.rahulgorai.navbike.protocol.ControlFrame
import com.rahulgorai.navbike.protocol.ProtocolGen

/**
 * Cluster button presses -> phone actions, with the acknowledgement rules of Ride Connect's
 * com.bajajconnect.ble.Controls: each button is a counter; a changed counter is a press; the
 * new value (or for media buttons, an incremented ack) is echoed back in the status heartbeat.
 *
 * The first frame after connecting only records the counters — the cluster's values are
 * sticky, and acting on them would replay whatever was pressed last ride.
 */
object ControlRouter {
    val acks = Acks()
    private var last: ControlFrame? = null

    data class PendingAlert(val kind: AlertKind, val text: String)
    data class PendingMissed(val name: String, val number: String)

    /** Most recent alerts / missed calls, replayed when the rider asks for them on the cluster. */
    val alertQueue = ArrayDeque<PendingAlert>()
    val missedQueue = ArrayDeque<PendingMissed>()

    fun onConnected() { last = null }

    /** [afterEmpty]: the button channel was returning no data until this frame (N160 S). */
    fun onControl(f: ControlFrame, afterEmpty: Boolean = false) {
        val prev = last
        last = f
        if (prev == null && afterEmpty &&
            AppState.now.call == com.rahulgorai.navbike.protocol.CallStateCode.INCOMING
        ) {
            // N160 S: the channel was empty until the cluster entered its incoming-call state,
            // so this first frame may already carry the press that made it non-empty. Compare
            // the call bytes against zero instead of swallowing them as a bootstrap.
            AppState.log("Button data appeared during a call: callAccept=${f.callAccept} callReject=${f.callReject} rejectSms=${f.callRejectWithSms}")
            if (f.callAccept != 0) { AppState.set { it.copy(lastButton = "Accept call") }; acks.callAccept = f.callAccept; CallMonitor.accept() }
            else if (f.callReject != 0) { AppState.set { it.copy(lastButton = "Reject call") }; acks.callReject = f.callReject; CallMonitor.reject(Settings.now.replyOnReject) }
            else if (f.callRejectWithSms != 0) { acks.callRejectWithSms = f.callRejectWithSms; CallMonitor.reject(true) }
            acks.takeMeHome = f.takeMeHome; acks.skipNext = f.skipNext; acks.skipPrev = f.skipPrev
            acks.missedCallGet = f.missedCallGet; acks.alertsGet = f.alertGet
            ClusterLink.pushGeneral()
            return
        }
        if (prev == null) {
            // Bootstrap: adopt the cluster's counters as already handled.
            acks.callAccept = f.callAccept; acks.callReject = f.callReject
            acks.callRejectWithSms = f.callRejectWithSms; acks.takeMeHome = f.takeMeHome
            acks.skipNext = f.skipNext; acks.skipPrev = f.skipPrev
            acks.missedCallGet = f.missedCallGet; acks.alertsGet = f.alertGet
            return
        }
        if (f == prev) return
        var changed = false
        fun press(name: String) { changed = true; AppState.log("Cluster button: $name"); AppState.set { it.copy(lastButton = name) } }

        if (f.volume != prev.volume) {
            // Classic clusters pulse volume=0 between real values; Ride Connect ignores it too.
            val ignore = Settings.now.protocol == ProtocolGen.CLASSIC && f.volume == 0 && PhoneStatusReader.lastVolume > 1
            if (!ignore) { press("Volume ${f.volume}"); RideActions.setVolume(f.volume) }
        }
        if (f.callAccept != prev.callAccept) { press("Accept call"); acks.callAccept = f.callAccept; CallMonitor.accept() }
        if (f.callReject != prev.callReject) {
            press("Reject call"); acks.callReject = f.callReject
            CallMonitor.reject(sendReply = Settings.now.replyOnReject)
        }
        if (f.callRejectWithSms != prev.callRejectWithSms) {
            press("Reject with SMS"); acks.callRejectWithSms = f.callRejectWithSms
            CallMonitor.reject(sendReply = true)
        }
        if (f.takeMeHome != prev.takeMeHome) {
            press("Take Me Home"); acks.takeMeHome = f.takeMeHome
            run(Settings.now.takeMeHomeAction, ButtonAction.NAVIGATE_HOME)
        }
        if (f.resumeSong != prev.resumeSong) { press("Play"); acks.resumeSong++; MediaMonitor.play() }
        if (f.pauseSong != prev.pauseSong) { press("Pause"); acks.pauseSong++; MediaMonitor.pause() }
        val next = f.skipNext != prev.skipNext
        val prv = f.skipPrev != prev.skipPrev
        if (next) { press("Next track"); acks.skipNext = f.skipNext; MediaMonitor.next() }
        if (prv) { acks.skipPrev = f.skipPrev; if (!next) { press("Previous track"); MediaMonitor.previous() } }
        if (f.stopSong != prev.stopSong) {
            press("Stop"); acks.stopSong++
            run(Settings.now.stopAction, ButtonAction.NOTHING) { MediaMonitor.stopMusic() }
        }
        if (f.launchMedia != prev.launchMedia) {
            press("Media player"); acks.launchMedia++
            run(Settings.now.launchMediaAction, ButtonAction.NOTHING) { MediaMonitor.openPlayer() }
        }
        if (f.missedCallGet != prev.missedCallGet) {
            press("Show missed calls"); acks.missedCallGet = f.missedCallGet
            popMissed()?.let { ClusterLink.sendMissedCall(it.name, it.number) }
        }
        if (f.alertGet != prev.alertGet) {
            press("Show alerts"); acks.alertsGet = f.alertGet
            popAlert()?.let { ClusterLink.sendAlert(it.kind, it.text) }
        }
        if (changed) ClusterLink.pushGeneral()
    }

    /** Runs a remappable button. DEFAULT means [fallback], or [defaultBlock] when given. */
    private fun run(action: ButtonAction, fallback: ButtonAction, defaultBlock: (() -> Unit)? = null) {
        if (action == ButtonAction.DEFAULT) {
            if (defaultBlock != null) defaultBlock() else RideActions.run(fallback)
        } else RideActions.run(action)
    }

    @Synchronized private fun popAlert() = alertQueue.removeFirstOrNull()
    @Synchronized private fun popMissed() = missedQueue.removeFirstOrNull()

    @Synchronized
    fun rememberAlert(kind: AlertKind, text: String) {
        alertQueue.addFirst(PendingAlert(kind, text))
        while (alertQueue.size > 10) alertQueue.removeLast()
    }

    @Synchronized
    fun rememberMissed(name: String, number: String) {
        missedQueue.addFirst(PendingMissed(name, number))
        while (missedQueue.size > 10) missedQueue.removeLast()
    }
}
