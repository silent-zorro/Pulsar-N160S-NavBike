package com.rahulgorai.navbike

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.rahulgorai.navbike.maps.NavState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/** Small in-memory state shared by the listener service, BLE link and UI. */
object AppState {
    @Volatile var nav: NavState? = null
    @Volatile var rawMaps: String = ""
    @Volatile var lastFrame: ByteArray? = null
    @Volatile var framesSent: Long = 0
    @Volatile var mtu: Int = 23

    private val logLines = ArrayDeque<String>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun log(msg: String) {
        Log.i("NavBike", msg)
        synchronized(logLines) {
            logLines.addFirst("${fmt.format(Date())}  $msg")
            while (logLines.size > 60) logLines.removeLast()
        }
        notifyChanged()
    }

    fun logText(): String = synchronized(logLines) { logLines.joinToString("\n") }

    fun addListener(l: () -> Unit) = listeners.add(l)
    fun removeListener(l: () -> Unit) = listeners.remove(l)
    fun notifyChanged() = main.post { listeners.forEach { it() } }
}

object Prefs {
    private fun p(c: Context) = c.getSharedPreferences("navbike", Context.MODE_PRIVATE)
    fun bikeAddress(c: Context): String = p(c).getString("bike_addr", "") ?: ""
    fun bikeName(c: Context): String = p(c).getString("bike_name", "") ?: ""
    fun setBike(c: Context, addr: String, name: String) =
        p(c).edit().putString("bike_addr", addr).putString("bike_name", name).apply()
    fun blink(c: Context): Boolean = p(c).getBoolean("blink", true)
    fun setBlink(c: Context, v: Boolean) = p(c).edit().putBoolean("blink", v).apply()
    fun enabled(c: Context): Boolean = p(c).getBoolean("enabled", true)
    fun setEnabled(c: Context, v: Boolean) = p(c).edit().putBoolean("enabled", v).apply()
}
