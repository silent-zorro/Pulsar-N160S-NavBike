package com.rahulgorai.navbike.cluster

import android.os.Handler
import android.os.Looper
import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.ClusterMessage
import com.rahulgorai.navbike.ble.ClusterLink
import com.rahulgorai.navbike.protocol.CallStateCode

/**
 * Custom text on the cluster.
 *
 * The N160 S has no free-text channel it actually displays (alerts are ignored), but it does
 * render the caller name whenever the status heartbeat carries a call state. So a message is
 * sent as that name with a borrowed call state, and the state is cleared when it expires.
 * A real call always takes priority (see PhoneStatusReader).
 */
object ClusterMessages {
    /** Classic frame's name field holds 30 ASCII characters; longer text scrolls. */
    const val MAX_LEN = 30

    private val main = Handler(Looper.getMainLooper())
    private val expire = Runnable { clear() }

    fun show(text: String, style: CallStateCode = CallStateCode.ACTIVE, seconds: Int = 15) {
        val clean = text.replace(Regex("[^\\x20-\\x7E]"), "").trim().take(MAX_LEN)
        if (clean.isEmpty()) return
        val until = System.currentTimeMillis() + seconds * 1000L
        AppState.set { it.copy(message = ClusterMessage(clean, style, until)) }
        AppState.log("Cluster message (${style.name.lowercase()} style, ${seconds}s): $clean")
        ClusterLink.pushGeneral()
        main.removeCallbacks(expire)
        main.postDelayed(expire, seconds * 1000L)
    }

    fun clear() {
        main.removeCallbacks(expire)
        if (AppState.now.message == null) return
        // ENDED for one beat, like a real call finishing, then nothing.
        AppState.set { it.copy(message = ClusterMessage("", CallStateCode.ENDED, System.currentTimeMillis() + 1500)) }
        ClusterLink.pushGeneral()
        main.postDelayed({ AppState.set { it.copy(message = null) }; ClusterLink.pushGeneral() }, 1500)
    }
}
