package com.rahulgorai.navbike.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.LinkState
import com.rahulgorai.navbike.MainActivity
import com.rahulgorai.navbike.R
import com.rahulgorai.navbike.ble.ClusterLink
import com.rahulgorai.navbike.data.Settings
import com.rahulgorai.navbike.phone.CallMonitor
import com.rahulgorai.navbike.phone.LocationTracker
import com.rahulgorai.navbike.phone.MediaMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * FULL mode keeper. A foreground service so HyperOS / Android don't kill the link mid-ride,
 * hosting the call, music and GPS monitors. NAV_ONLY mode doesn't need it: the notification
 * listener alone is enough for turn-by-turn.
 */
class RideService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            // The rider has picked up the phone: clear the cluster's unread counters.
            if (AppState.now.alertCount > 0 || AppState.now.missedCalls > 0) {
                AppState.set { it.copy(alertCount = 0, missedCalls = 0) }
                ClusterLink.pushGeneral()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Bike connection", NotificationManager.IMPORTANCE_LOW))
        var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        }
        try {
            ServiceCompat.startForeground(this, NOTIF_ID, build(AppState.now.link), types)
        } catch (e: Exception) {
            // Location type refused when started from the background; keep the link anyway.
            try {
                ServiceCompat.startForeground(this, NOTIF_ID, build(AppState.now.link), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } catch (e2: Exception) { AppState.log("Ride service couldn't start: ${e2.message}"); stopSelf(); return }
        }
        running = true
        registerReceiver(unlockReceiver, IntentFilter(Intent.ACTION_USER_PRESENT))
        CallMonitor.start(this)
        MediaMonitor.start(this)
        LocationTracker.start(this)
        ClusterLink.start()
        scope.launch {
            AppState.live.map { it.link to it.nav?.instruction }.distinctUntilChanged().collect { (link, _) ->
                nm.notify(NOTIF_ID, build(link))
            }
        }
        scope.launch {
            Settings.state.map { it.full }.distinctUntilChanged().collect { full -> if (!full) stopSelf() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        running = false
        scope.cancel()
        runCatching { unregisterReceiver(unlockReceiver) }
        CallMonitor.stop()
        MediaMonitor.shutdown()
        LocationTracker.stop()
        if (!Settings.now.full) ClusterLink.reconfigure()
        super.onDestroy()
    }

    private fun build(link: LinkState): Notification {
        val nav = AppState.now.nav
        val bike = Settings.now.bikeName.ifEmpty { "bike" }
        val text = when (link) {
            LinkState.READY -> nav?.let { "➜ ${it.instruction}" } ?: "Connected to $bike"
            LinkState.CONNECTING, LinkState.DISCOVERING -> "Waiting for $bike — switch on the ignition"
            LinkState.BLUETOOTH_OFF -> "Bluetooth is off"
            LinkState.NO_BIKE -> "No paired Pulsar found"
            LinkState.NO_PERMISSION -> "Bluetooth permission needed"
            LinkState.IDLE -> "Idle"
        }
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_navbike)
            .setColor(0xFF1F4E79.toInt())
            .setContentTitle("Nav Bike")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(pi)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    companion object {
        private const val CHANNEL = "ride"
        private const val NOTIF_ID = 7
        @Volatile var running = false
            private set

        fun startIfAllowed(context: Context) {
            if (running || !Settings.now.full) return
            if (Build.VERSION.SDK_INT >= 31 &&
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
            ) return
            try {
                context.startForegroundService(Intent(context, RideService::class.java))
            } catch (e: Exception) {
                AppState.log("Ride service start deferred: ${e.javaClass.simpleName}")
            }
        }

        fun stop(context: Context) = context.stopService(Intent(context, RideService::class.java))
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Settings.init(context)
        RideService.startIfAllowed(context)
    }
}
