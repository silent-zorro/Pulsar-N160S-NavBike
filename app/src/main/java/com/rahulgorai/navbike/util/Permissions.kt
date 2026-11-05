package com.rahulgorai.navbike.util

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.rahulgorai.navbike.MapsNotificationListener

object Permissions {
    fun has(c: Context, p: String) = c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    fun notificationAccess(c: Context) = NotificationManagerCompat.getEnabledListenerPackages(c).contains(c.packageName)
    fun bluetooth(c: Context) = Build.VERSION.SDK_INT < 31 || has(c, Manifest.permission.BLUETOOTH_CONNECT)
    fun postNotifications(c: Context) = Build.VERSION.SDK_INT < 33 || has(c, Manifest.permission.POST_NOTIFICATIONS)
    fun phone(c: Context) = has(c, Manifest.permission.READ_PHONE_STATE) && has(c, Manifest.permission.READ_CALL_LOG)
    fun contacts(c: Context) = has(c, Manifest.permission.READ_CONTACTS)
    fun answerCalls(c: Context) = has(c, Manifest.permission.ANSWER_PHONE_CALLS)
    fun sms(c: Context) = has(c, Manifest.permission.SEND_SMS)
    fun location(c: Context) = has(c, Manifest.permission.ACCESS_FINE_LOCATION)
    fun overlay(c: Context) = Settings.canDrawOverlays(c)
    fun batteryUnrestricted(c: Context) =
        c.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(c.packageName) == true

    fun listenerComponent(c: Context) = ComponentName(c, MapsNotificationListener::class.java)

    fun notificationAccessSettings() = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    fun overlaySettings(c: Context) = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${c.packageName}"))
    @Suppress("BatteryLife")
    fun batterySettings(c: Context) = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${c.packageName}"))
    fun appDetails(pkg: String) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))

    fun isInstalled(c: Context, pkg: String) = try { c.packageManager.getPackageInfo(pkg, 0); true } catch (_: Exception) { false }
}

fun Context.open(intent: Intent) {
    try { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
}
