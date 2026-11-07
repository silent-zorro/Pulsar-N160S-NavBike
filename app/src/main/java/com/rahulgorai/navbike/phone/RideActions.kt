package com.rahulgorai.navbike.phone

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings as AndroidSettings
import android.telephony.SmsManager
import androidx.core.app.NotificationCompat
import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.R
import com.rahulgorai.navbike.data.ButtonAction
import com.rahulgorai.navbike.data.Settings
import kotlin.math.roundToInt

/**
 * Things a cluster button can make the phone do (features 4 and 8).
 *
 * Opening Google Maps from a button press means starting an activity while Nav Bike is in the
 * background, which Android only allows with "Display over other apps". Without it the action
 * becomes a notification to tap instead of silently doing nothing.
 */
@SuppressLint("MissingPermission")
object RideActions {
    private lateinit var ctx: Context
    private val main = Handler(Looper.getMainLooper())
    private const val CHANNEL = "ride_actions"

    fun init(context: Context) { ctx = context.applicationContext }

    fun run(action: ButtonAction) = main.post {
        when (action) {
            ButtonAction.DEFAULT, ButtonAction.NOTHING -> Unit
            ButtonAction.NAVIGATE_HOME -> navigateHome()
            ButtonAction.SHARE_LOCATION -> shareLocation()
            ButtonAction.PLAY_PAUSE -> MediaMonitor.togglePlay()
            ButtonAction.NEXT_TRACK -> MediaMonitor.next()
            ButtonAction.OPEN_MAPS -> ctx.packageManager.getLaunchIntentForPackage(MAPS)?.let { launch(it, "Open Google Maps") }
        }
    }

    fun navigateHome() {
        val home = Settings.now.homeAddress.trim()
        if (home.isEmpty()) { AppState.log("Take Me Home: set your home address in Features first"); return }
        // mode=l is Google Maps' two-wheeler mode.
        val uri = Uri.parse("google.navigation:q=${Uri.encode(home)}&mode=l")
        launch(Intent(Intent.ACTION_VIEW, uri).setPackage(MAPS), "Navigate home")
    }

    fun launch(intent: Intent, label: String) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (AndroidSettings.canDrawOverlays(ctx)) {
            try { ctx.startActivity(intent); AppState.log("$label: opened"); return } catch (_: Exception) {}
        }
        // Background activity start not allowed: hand it to the rider as a tappable notification.
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Cluster button actions", NotificationManager.IMPORTANCE_HIGH))
        val pi = PendingIntent.getActivity(ctx, label.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_navbike)
            .setColor(0xFF1F4E79.toInt())
            .setContentTitle(label)
            .setContentText("Tap to continue — allow \"Display over other apps\" to skip this step")
            .setContentIntent(pi).setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        try { nm.notify(label.hashCode(), n) } catch (_: SecurityException) {}
        AppState.log("$label: posted as notification (no overlay permission)")
    }

    fun shareLocation() {
        val to = Settings.now.shareContact.trim()
        if (to.isEmpty()) { AppState.log("Share location: set a contact number in Features first"); return }
        if (ctx.checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            AppState.log("Share location: SMS permission missing"); return
        }
        val loc = lastLocation()
        val body = if (loc != null) "My location: https://maps.google.com/?q=${"%.6f".format(loc.latitude)},${"%.6f".format(loc.longitude)} (sent from my bike)"
        else "I'm riding — location unavailable right now (sent from my bike)"
        try {
            val sms = ctx.getSystemService(SmsManager::class.java) ?: @Suppress("DEPRECATION") SmsManager.getDefault()
            sms.sendTextMessage(to, null, body, null, null)
            AppState.log("Location sent to $to")
        } catch (e: Exception) { AppState.log("Share location failed: ${e.message}") }
    }

    fun lastLocation(): Location? {
        if (ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return null
        return listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, "fused")
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
    }

    /** One step up/down on the call stream during a call, otherwise music. */
    fun adjustVolume(direction: Int) = main.post {
        val audio = ctx.getSystemService(AudioManager::class.java) ?: return@post
        val inCall = audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION
        audio.adjustStreamVolume(if (inCall) AudioManager.STREAM_VOICE_CALL else AudioManager.STREAM_MUSIC, direction, 0)
    }

    /** Cluster volume is 0..10; map onto the music stream. */
    fun setVolume(v: Int) = main.post {
        val audio = ctx.getSystemService(AudioManager::class.java) ?: return@post
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, (v.coerceIn(0, 10) * max / 10.0).roundToInt(), 0)
    }

    const val MAPS = "com.google.android.apps.maps"
}
