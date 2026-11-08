package com.rahulgorai.navbike.phone

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.telephony.TelephonyManager
import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.protocol.CallStateCode
import com.rahulgorai.navbike.protocol.PhoneStatus
import kotlin.math.roundToInt

/** Snapshot of everything the cluster's status heartbeat reports. Cheap enough to call every second. */
object PhoneStatusReader {
    @Volatile var lastVolume = 5
        private set

    fun read(context: Context): PhoneStatus {
        val audio = context.getSystemService(AudioManager::class.java)
        val max = audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
        val vol = audio?.let { (it.getStreamVolume(AudioManager.STREAM_MUSIC) * 10.0 / max).roundToInt() } ?: 5
        lastVolume = vol
        val headset = audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.any {
            it.type in setOf(
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_BLE_HEADSET,
            )
        } ?: false
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val pct = battery?.let {
            val l = it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val s = it.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (l >= 0) l * 100 / s else 100
        } ?: 100
        val level = when { pct < 20 -> 0; pct < 40 -> 1; pct < 60 -> 2; pct < 80 -> 3; else -> 4 }
        val signal = try {
            if (Build.VERSION.SDK_INT >= 28) context.getSystemService(TelephonyManager::class.java)?.signalStrength?.level ?: 0 else 4
        } catch (_: Exception) { 0 }
        val dnd = context.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter
            ?.let { it != NotificationManager.INTERRUPTION_FILTER_ALL && it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN } ?: false
        val live = AppState.now
        // Priority: real call > one-off message (lane alerts) > standing > nav ETA/distance > ○ mode (song / idle).
        val msg = live.message?.takeIf { it.until > System.currentTimeMillis() && live.call == CallStateCode.NONE }
            ?: if (com.rahulgorai.navbike.cluster.StandingMessage.visible()) com.rahulgorai.navbike.ClusterMessage(
                com.rahulgorai.navbike.cluster.StandingMessage.text(),
                com.rahulgorai.navbike.cluster.OButton.style(), Long.MAX_VALUE,
            ) else if (com.rahulgorai.navbike.cluster.NavBottomText.active()) com.rahulgorai.navbike.ClusterMessage(
                com.rahulgorai.navbike.cluster.NavBottomText.text(),
                com.rahulgorai.navbike.cluster.OButton.style(), Long.MAX_VALUE,
            ) else if (com.rahulgorai.navbike.cluster.OButton.active) com.rahulgorai.navbike.ClusterMessage(
                com.rahulgorai.navbike.cluster.OButton.displayText(),
                com.rahulgorai.navbike.cluster.OButton.style(), Long.MAX_VALUE,
            ) else null
        val (state, name) = com.rahulgorai.navbike.cluster.DisplayDriver.resolve(
            msg?.style ?: live.call, msg?.text ?: live.caller, borrowed = msg != null,
            // ETA / distance changes every few seconds: try updating it in place (no ENDED gap).
            live = msg != null && live.message?.takeIf { it.until > System.currentTimeMillis() } == null &&
                !com.rahulgorai.navbike.cluster.StandingMessage.visible() &&
                com.rahulgorai.navbike.cluster.NavBottomText.active(),
        )
        return PhoneStatus(
            volume = vol, headset = headset, batteryLevel = level, signal = signal.coerceIn(0, 4), dnd = dnd,
            callState = state,
            callerName = name,
            callProgressSeconds = if (msg != null) 0 else CallMonitor.progressSeconds(),
            missedCallCount = live.missedCalls, alertCount = live.alertCount,
            phoneModel = Build.MODEL ?: "",
        )
    }
}
