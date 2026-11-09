package com.rahulgorai.navbike.phone

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.ble.ClusterLink
import com.rahulgorai.navbike.cluster.ControlRouter
import com.rahulgorai.navbike.data.Settings
import com.rahulgorai.navbike.protocol.CallStateCode

/**
 * WhatsApp calls, shown on the cluster like phone calls. They never reach PhoneStateListener,
 * so they're read from WhatsApp's call notification, and the ○ button presses its
 * Answer / Decline / Hang up buttons.
 */
object VoipCalls {
    val PACKAGES = setOf("com.whatsapp", "com.whatsapp.w4b")

    enum class Kind { INCOMING, ONGOING }

    private val main = Handler(Looper.getMainLooper())
    private var key: String? = null
    private var kind: Kind? = null
    private var name = ""
    private var answered = false
    private var rejectedByUs = false
    private var activeSince = 0L
    private var answerIntent: PendingIntent? = null
    private var declineIntent: PendingIntent? = null
    private var hangUpIntent: PendingIntent? = null

    /** True while a WhatsApp call is on the cluster. */
    val inCall: Boolean get() = kind != null

    fun progressSeconds(): Int =
        if (activeSince > 0) ((System.currentTimeMillis() - activeSince) / 1000).toInt().coerceIn(0, 0xFFFF) else 0

    fun isCallNotification(sbn: StatusBarNotification): Boolean =
        sbn.packageName in PACKAGES && sbn.notification.category == Notification.CATEGORY_CALL

    /** Incoming vs ongoing from CallStyle's call type, else from the buttons it shows. */
    fun classify(callType: Int, actionTitles: List<String>, hasAnswerIntent: Boolean): Kind = when {
        callType == 1 -> Kind.INCOMING
        callType == 2 -> Kind.ONGOING
        hasAnswerIntent -> Kind.INCOMING
        actionTitles.any { ANSWER.containsMatchIn(it) } -> Kind.INCOMING
        else -> Kind.ONGOING
    }

    fun onPosted(sbn: StatusBarNotification) = main.post {
        if (!Settings.now.callsEnabled || CallMonitor.onPhoneCall) return@post
        val n = sbn.notification
        val e = n.extras
        val actions = n.actions.orEmpty()
        val titles = actions.map { it.title?.toString().orEmpty() }
        @Suppress("DEPRECATION")
        val answer = e.getParcelable<PendingIntent>("android.answerIntent")
            ?: actions.firstOrNull { ANSWER.containsMatchIn(it.title ?: "") }?.actionIntent
        @Suppress("DEPRECATION")
        val decline = e.getParcelable<PendingIntent>("android.declineIntent")
            ?: actions.firstOrNull { DECLINE.containsMatchIn(it.title ?: "") }?.actionIntent
        @Suppress("DEPRECATION")
        val hangUp = e.getParcelable<PendingIntent>("android.hangUpIntent")
            ?: actions.firstOrNull { HANG_UP.containsMatchIn(it.title ?: "") }?.actionIntent
        val k = classify(e.getInt("android.callType", 0), titles, answer != null)

        @Suppress("DEPRECATION")
        val person = e.getParcelable<Person>("android.callPerson")
        val who = (person?.name ?: e.getCharSequence(Notification.EXTRA_TITLE))?.toString()?.trim().orEmpty()

        val prev = kind
        key = sbn.key
        answerIntent = answer; declineIntent = decline; hangUpIntent = hangUp
        if (who.isNotEmpty()) name = who
        if (k == prev) return@post
        kind = k
        when (k) {
            Kind.INCOMING -> {
                answered = false; rejectedByUs = false; activeSince = 0
                publish(CallStateCode.INCOMING)
                AppState.log("WhatsApp call: ${name.ifEmpty { "unknown" }}")
            }
            Kind.ONGOING -> {
                if (prev == Kind.INCOMING) answered = true
                activeSince = System.currentTimeMillis()
                publish(CallStateCode.ACTIVE)
            }
        }
    }

    /** [stillThere] = WhatsApp's other call notifications, so a swap of notifications isn't a hang-up. */
    fun onRemoved(sbn: StatusBarNotification, stillThere: List<StatusBarNotification>) = main.post {
        if (sbn.key != key || kind == null) return@post
        stillThere.firstOrNull { it.key != sbn.key && isCallNotification(it) }?.let { onPosted(it); return@post }
        if (kind == Kind.INCOMING && !answered && !rejectedByUs) {
            AppState.set { it.copy(missedCalls = it.missedCalls + 1) }
            ControlRouter.rememberMissed(name, "")
            ClusterLink.sendMissedCall(name, "")
            AppState.log("Missed WhatsApp call: $name")
        }
        kind = null; key = null; activeSince = 0
        answerIntent = null; declineIntent = null; hangUpIntent = null
        publish(CallStateCode.ENDED)
        main.postDelayed({ if (kind == null && !CallMonitor.onPhoneCall) publish(CallStateCode.NONE) }, 2000)
    }

    fun accept(): Boolean {
        if (kind != Kind.INCOMING) return false
        fire(answerIntent, "answer")
        return true
    }

    /** Declines a ringing call or hangs up an ongoing one. */
    fun reject(): Boolean {
        val k = kind ?: return false
        if (k == Kind.INCOMING) { rejectedByUs = true; fire(declineIntent, "decline") }
        else fire(hangUpIntent ?: declineIntent, "hang up")
        return true
    }

    private fun fire(pi: PendingIntent?, what: String) {
        if (pi == null) { AppState.log("WhatsApp call: no $what button"); return }
        try { pi.send() } catch (e: Exception) { AppState.log("WhatsApp $what failed: ${e.message}") }
    }

    private fun publish(s: CallStateCode) {
        AppState.set { it.copy(call = s, caller = if (s == CallStateCode.NONE) "" else name) }
        ClusterLink.pushGeneral()
    }

    private val ANSWER = Regex("""\b(answer|accept|pick up)\b""", RegexOption.IGNORE_CASE)
    private val DECLINE = Regex("""\b(decline|reject)\b""", RegexOption.IGNORE_CASE)
    private val HANG_UP = Regex("""\b(hang ?up|end call|end|leave)\b""", RegexOption.IGNORE_CASE)
}
