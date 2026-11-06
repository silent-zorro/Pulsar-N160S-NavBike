package com.rahulgorai.navbike.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationListener
import android.location.LocationManager
import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.ble.ClusterLink
import com.rahulgorai.navbike.data.Settings
import kotlin.math.roundToInt

/**
 * GPS speed, used for the smoother countdown and the over-speed warning (feature 1/2).
 * Optional: without location permission the countdown falls back to Maps-derived speed
 * and the warning is simply off.
 */
@SuppressLint("MissingPermission")
object LocationTracker {
    private var lm: LocationManager? = null
    private var overSince = 0L
    private var lastAlertAt = 0L

    private val listener = LocationListener { loc ->
        if (!loc.hasSpeed()) return@LocationListener
        val ms = loc.speed.toDouble()
        ClusterLink.nav.gpsSpeed = ms
        ClusterLink.nav.gpsSpeedAt = System.currentTimeMillis()
        val kmh = (ms * 3.6).roundToInt()
        AppState.set { it.copy(speedKmh = kmh) }
        checkSpeed(kmh)
    }

    fun start(context: Context) {
        if (lm != null) return
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        val m = context.applicationContext.getSystemService(LocationManager::class.java) ?: return
        try {
            m.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, ClusterLink.handler.looper)
            lm = m
        } catch (e: Exception) { AppState.log("GPS speed unavailable: ${e.message}") }
    }

    fun stop() {
        lm?.removeUpdates(listener)
        lm = null
        AppState.set { it.copy(speedKmh = null) }
    }

    /** Outside navigation the text line isn't on screen, so over-speed becomes a cluster alert. */
    private fun checkSpeed(kmh: Int) {
        val limit = Settings.now.speedAlertKmh
        val now = System.currentTimeMillis()
        if (limit <= 0 || kmh <= limit) { overSince = 0; return }
        if (overSince == 0L) overSince = now
        // The N160 S top display only shows TURN-XXXX distances (owner's manual), so the
        // warning goes to the bottom display — the caller-name area — for 5 s at a time.
        if (now - overSince > 3000 && now - lastAlertAt > 20_000) {
            lastAlertAt = now
            com.rahulgorai.navbike.cluster.ClusterMessages.show(
                "SLOW DOWN $kmh KMH", com.rahulgorai.navbike.protocol.CallStateCode.ACTIVE, 5,
            )
        }
    }
}
