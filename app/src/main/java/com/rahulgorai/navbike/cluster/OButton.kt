package com.rahulgorai.navbike.cluster

import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.LinkState
import com.rahulgorai.navbike.data.Gesture
import com.rahulgorai.navbike.data.OAction
import com.rahulgorai.navbike.data.OButtonRules
import com.rahulgorai.navbike.data.OButtonWhen
import com.rahulgorai.navbike.data.OContext
import com.rahulgorai.navbike.data.Settings
import com.rahulgorai.navbike.phone.CallMonitor
import com.rahulgorai.navbike.phone.MediaMonitor
import com.rahulgorai.navbike.phone.RideActions
import com.rahulgorai.navbike.protocol.CallStateCode
import com.rahulgorai.navbike.protocol.PlayState

/**
 * The cluster's ○ button, driven by the rider's rules (see [OButtonRules]).
 *
 * The N160 S only forwards ○ while it believes a call is ringing (confirmed on the bike), so
 * outside real calls Nav Bike can hold the cluster in a borrowed call display — showing the song
 * or an idle text where the caller name goes — whenever [OButtonWhen] says so.
 */
object OButton {
    /**
     * Gap after the last tap before the count is acted on (only when 2/3 taps are mapped).
     * The N160 S never reported two taps less than ~1.2 s apart (bike log), so a double tap
     * means two taps ~1.2–1.5 s apart; this window has to outlast that gap.
     */
    const val CLICK_WINDOW_MS = 1900L

    private val main = Handler(Looper.getMainLooper())
    private var pending = 0
    private var pendingCtx = OContext.IDLE

    fun context(): OContext {
        val live = AppState.now
        return when (live.call) {
            CallStateCode.INCOMING -> OContext.INCOMING_CALL
            CallStateCode.ACTIVE, CallStateCode.OUTGOING -> OContext.ONGOING_CALL
            else -> when (live.music?.state) {
                PlayState.PLAYING -> OContext.MUSIC_PLAYING
                null, PlayState.NONE -> OContext.IDLE
                else -> OContext.MUSIC_PAUSED
            }
        }
    }

    /** True when the cluster should be held in the borrowed call display for the ○ button. */
    val active: Boolean
        get() {
            val s = Settings.now
            val live = AppState.now
            if (!s.full || live.link != LinkState.READY || live.call != CallStateCode.NONE) return false
            if (live.message != null && live.message.until > System.currentTimeMillis()) return false
            if (NavBottomText.clusterOwnsBottom()) return false
            return when (s.oButtonWhen) {
                OButtonWhen.OFF -> false
                OButtonWhen.WITH_MUSIC -> live.music != null
                OButtonWhen.ALWAYS -> true
            }
        }

    fun displayText(): String {
        val m = AppState.now.music
        val raw = if (m != null) {
            val prefix = if (m.state == PlayState.PLAYING) "PLAY " else "PAUSE "
            prefix + (if (m.artist.isNotEmpty()) "${m.title} - ${m.artist}" else m.title)
        } else Settings.now.idleText
        return raw.replace(Regex("[^\\x20-\\x7E]"), "").trim().take(ClusterMessages.MAX_LEN).ifEmpty { "NAV BIKE" }
    }

    /** Only "incoming" passes ○ through (the steady "ongoing" style was tested and doesn't). */
    fun style(): CallStateCode = CallStateCode.INCOMING

    /** Any call display Nav Bike is showing itself (song, standing/one-off message, tap test). */
    val displayBorrowed: Boolean
        get() = active || StandingMessage.visible() || TapTest.isActive || NavBottomText.active() ||
            (AppState.now.message?.let { it.until > System.currentTimeMillis() && it.text.isNotEmpty() } ?: false)

    /** Whether ○ presses in the current situation can reach the phone at all. */
    private fun reachable(ctx: OContext) =
        ctx == OContext.INCOMING_CALL || ctx == OContext.ONGOING_CALL || displayBorrowed

    /** [count] more short presses (a counter delta, so fast taps between polls still add up). */
    fun onPresses(count: Int) = main.post {
        if (count <= 0) return@post
        val ctx = if (pending > 0) pendingCtx else context()
        if (!reachable(ctx)) { AppState.log("○ tap ignored (${ctx.label}, button mode off)"); return@post }
        AppState.log("○ tap ×$count (${ctx.label})")
        val rules = Settings.now.oButtonRules
        if (pending == 0 && !OButtonRules.needsCountWindow(rules, ctx)) {
            // Only "1 tap" means anything here: act now rather than making a call wait 1.2 s.
            fire(ctx, Gesture.TAP1)
            return@post
        }
        if (pending == 0) pendingCtx = ctx
        pending += count
        AppState.set { it.copy(lastButton = "○ × $pending…") }
        main.removeCallbacks(finishTaps)
        main.postDelayed(finishTaps, CLICK_WINDOW_MS)
    }

    private val finishTaps = Runnable {
        val n = pending
        pending = 0
        if (n > 0) fire(pendingCtx, OButtonRules.tapGesture(n))
    }

    /** ○ held for 3 s or more. */
    fun onHold(count: Int) = main.post {
        if (count <= 0) return@post
        main.removeCallbacks(finishTaps); pending = 0
        val ctx = context()
        if (!reachable(ctx)) { AppState.log("○ hold ignored (${ctx.label}, button mode off)"); return@post }
        fire(ctx, Gesture.HOLD)
    }

    private fun fire(ctx: OContext, g: Gesture) {
        val action = OButtonRules.resolve(Settings.now.oButtonRules, ctx, g)
        AppState.log("○ ${g.label} · ${ctx.label} → ${action.label}")
        AppState.set { it.copy(lastButton = "${g.label} (${ctx.label}): ${action.label}") }
        run(action)
    }

    fun run(action: OAction) {
        when (action) {
            OAction.NOTHING -> Unit
            OAction.ANSWER_CALL -> CallMonitor.accept()
            OAction.REJECT_CALL, OAction.END_CALL -> CallMonitor.reject(sendReply = false)
            OAction.REJECT_WITH_SMS -> CallMonitor.reject(sendReply = true)
            OAction.PLAY_PAUSE -> MediaMonitor.togglePlay()
            OAction.NEXT_TRACK -> MediaMonitor.next()
            OAction.PREVIOUS_TRACK -> MediaMonitor.previous()
            OAction.VOLUME_UP -> RideActions.adjustVolume(AudioManager.ADJUST_RAISE)
            OAction.VOLUME_DOWN -> RideActions.adjustVolume(AudioManager.ADJUST_LOWER)
            OAction.NAVIGATE_HOME -> RideActions.run(com.rahulgorai.navbike.data.ButtonAction.NAVIGATE_HOME)
            OAction.OPEN_MAPS -> RideActions.run(com.rahulgorai.navbike.data.ButtonAction.OPEN_MAPS)
            OAction.SHARE_LOCATION -> RideActions.run(com.rahulgorai.navbike.data.ButtonAction.SHARE_LOCATION)
        }
    }
}
