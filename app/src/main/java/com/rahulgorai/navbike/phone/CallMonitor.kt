package com.rahulgorai.navbike.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.telephony.PhoneStateListener
import android.telephony.SmsManager
import android.telephony.TelephonyManager
import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.ble.ClusterLink
import com.rahulgorai.navbike.cluster.ControlRouter
import com.rahulgorai.navbike.data.Settings
import com.rahulgorai.navbike.protocol.CallStateCode

/**
 * Feature 7 + the call basics FULL mode must keep working when Ride Connect is gone:
 * caller name on the cluster, accept / reject from the bike, missed calls, and an SMS
 * quick reply when a call is rejected from the handlebar.
 */
@SuppressLint("MissingPermission")
object CallMonitor {
    private lateinit var ctx: Context
    private val main = Handler(Looper.getMainLooper())
    private var listener: PhoneStateListener? = null
    private var lastState = TelephonyManager.CALL_STATE_IDLE
    private var number = ""
    private var name = ""
    private var answered = false
    private var rejectedByUs = false
    private var activeSince = 0L

    private fun has(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    fun progressSeconds(): Int =
        if (activeSince > 0) ((System.currentTimeMillis() - activeSince) / 1000).toInt().coerceIn(0, 0xFFFF)
        else VoipCalls.progressSeconds()

    /** A phone (SIM) call is ringing or on; it outranks a WhatsApp call on the cluster. */
    val onPhoneCall: Boolean get() = lastState != TelephonyManager.CALL_STATE_IDLE

    @Suppress("DEPRECATION")
    fun start(context: Context) = main.post {
        ctx = context.applicationContext
        if (listener != null || !has(Manifest.permission.READ_PHONE_STATE)) return@post
        val tm = ctx.getSystemService(TelephonyManager::class.java) ?: return@post
        // PhoneStateListener rather than TelephonyCallback: only the old API hands over the
        // incoming number (with READ_CALL_LOG), and the number is what the quick reply needs.
        val l = object : PhoneStateListener() {
            @Deprecated("Deprecated in Java")
            override fun onCallStateChanged(state: Int, phoneNumber: String?) = onState(state, phoneNumber.orEmpty())
        }
        tm.listen(l, PhoneStateListener.LISTEN_CALL_STATE)
        listener = l
        AppState.log("Call monitor on")
    }

    @Suppress("DEPRECATION")
    fun stop() = main.post {
        listener?.let { ctx.getSystemService(TelephonyManager::class.java)?.listen(it, PhoneStateListener.LISTEN_NONE) }
        listener = null
    }

    private fun onState(state: Int, phoneNumber: String) {
        if (!Settings.now.callsEnabled) return
        if (phoneNumber.isNotEmpty()) number = phoneNumber
        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> {
                answered = false; rejectedByUs = false
                name = lookupName(number).ifEmpty { number }
                publish(CallStateCode.INCOMING)
                AppState.log("Incoming call: ${name.ifEmpty { "unknown" }}")
            }
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                if (lastState == TelephonyManager.CALL_STATE_RINGING) answered = true
                if (lastState == TelephonyManager.CALL_STATE_IDLE) {
                    // Outgoing: the number arrives later via the call log, if at all.
                    name = lookupName(number).ifEmpty { number }
                }
                activeSince = System.currentTimeMillis()
                publish(CallStateCode.ACTIVE)
            }
            TelephonyManager.CALL_STATE_IDLE -> {
                if (lastState == TelephonyManager.CALL_STATE_RINGING && !answered && !rejectedByUs) {
                    AppState.set { it.copy(missedCalls = it.missedCalls + 1) }
                    ControlRouter.rememberMissed(name, number)
                    ClusterLink.sendMissedCall(name, number)
                    AppState.log("Missed call: ${name.ifEmpty { number }}")
                    if (Settings.now.replyOnReject && ClusterLink.isReady) {
                        val to = number
                        main.postDelayed({ quickReply(to) }, 1500)
                    }
                }
                activeSince = 0
                if (lastState != TelephonyManager.CALL_STATE_IDLE) publish(CallStateCode.ENDED)
                main.postDelayed({ if (lastState == TelephonyManager.CALL_STATE_IDLE && !VoipCalls.inCall) publish(CallStateCode.NONE) }, 2000)
            }
        }
        lastState = state
    }

    private fun publish(s: CallStateCode) {
        AppState.set { it.copy(call = s, caller = if (s == CallStateCode.NONE) "" else name) }
        ClusterLink.pushGeneral()
    }

    private fun lookupName(num: String): String {
        if (num.isEmpty() || !has(Manifest.permission.READ_CONTACTS)) return ""
        return try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(num))
            ctx.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else "" } ?: ""
        } catch (_: Exception) { "" }
    }

    @Suppress("DEPRECATION")
    fun accept() = main.post {
        if (!onPhoneCall && VoipCalls.accept()) return@post
        if (!has(Manifest.permission.ANSWER_PHONE_CALLS)) { AppState.log("Can't answer: 'Answer calls' permission missing"); return@post }
        try { ctx.getSystemService(TelecomManager::class.java)?.acceptRingingCall() } catch (e: Exception) { AppState.log("Answer failed: ${e.message}") }
    }

    @Suppress("DEPRECATION")
    fun reject(sendReply: Boolean) = main.post {
        if (!onPhoneCall && VoipCalls.reject()) {
            if (sendReply) AppState.log("Quick reply skipped: WhatsApp calls have no number")
            return@post
        }
        val replyTo = number
        rejectedByUs = lastState == TelephonyManager.CALL_STATE_RINGING
        if (has(Manifest.permission.ANSWER_PHONE_CALLS)) {
            try { ctx.getSystemService(TelecomManager::class.java)?.endCall() } catch (e: Exception) { AppState.log("Reject failed: ${e.message}") }
        } else AppState.log("Can't reject: 'Answer calls' permission missing")
        if (sendReply) main.postDelayed({ quickReply(replyTo) }, 1500)
    }

    private fun quickReply(known: String) {
        val to = known.ifEmpty { lastCallLogNumber() }
        val text = Settings.now.quickReply.trim()
        if (to.isEmpty() || text.isEmpty()) { AppState.log("Quick reply skipped: no number"); return }
        if (!has(Manifest.permission.SEND_SMS)) { AppState.log("Quick reply skipped: SMS permission missing"); return }
        try {
            val sms = ctx.getSystemService(SmsManager::class.java) ?: SmsManager.getDefault()
            sms.sendTextMessage(to, null, text, null, null)
            AppState.log("Quick reply sent to $to")
        } catch (e: Exception) { AppState.log("Quick reply failed: ${e.message}") }
    }

    private fun lastCallLogNumber(): String {
        if (!has(Manifest.permission.READ_CALL_LOG)) return ""
        return try {
            ctx.contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.NUMBER), null, null, "${CallLog.Calls.DATE} DESC")
                ?.use { if (it.moveToFirst()) it.getString(0) ?: "" else "" } ?: ""
        } catch (_: Exception) { "" }
    }
}
