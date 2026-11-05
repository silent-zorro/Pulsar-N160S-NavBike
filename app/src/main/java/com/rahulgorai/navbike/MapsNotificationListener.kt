package com.rahulgorai.navbike

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.rahulgorai.navbike.ble.ClusterLink
import com.rahulgorai.navbike.maps.MapsNavParser

/**
 * Reads Google Maps' ongoing navigation notification and forwards it to the cluster.
 * The system keeps this bound service alive, so no extra foreground service is needed.
 */
class MapsNotificationListener : NotificationListenerService() {

    override fun onCreate() {
        super.onCreate()
        ClusterLink.init(this)
    }

    override fun onListenerConnected() {
        AppState.log("Notification access active")
        try {
            activeNotifications?.firstOrNull { isMapsNav(it) }?.let { handle(it) }
        } catch (_: Exception) {}
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (isMapsNav(sbn)) handle(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (isMapsNav(sbn)) {
            AppState.nav = null
            AppState.notifyChanged()
            ClusterLink.onNavEnded()
        }
    }

    private fun isMapsNav(sbn: StatusBarNotification): Boolean {
        if (sbn.packageName !in MAPS_PACKAGES) return false
        val n = sbn.notification
        return n.category == Notification.CATEGORY_NAVIGATION ||
            (n.flags and Notification.FLAG_ONGOING_EVENT != 0 && n.channelId?.contains("foreground") == true)
    }

    private fun handle(sbn: StatusBarNotification) {
        if (!Prefs.enabled(this)) return
        val e = sbn.notification.extras
        val raw = MapsNavParser.Raw(
            title = e.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            text = e.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            subText = e.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
            bigText = e.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            shortCriticalText = e.getCharSequence("android.shortCriticalText")?.toString(),
            progress = e.getInt(Notification.EXTRA_PROGRESS, 0),
            progressMax = e.getInt(Notification.EXTRA_PROGRESS_MAX, 0),
        )
        AppState.rawMaps = "title=${raw.title}\ntext=${raw.text}\nsub=${raw.subText}\n" +
            "progress=${raw.progress}/${raw.progressMax}"
        val nav = MapsNavParser.parse(raw) ?: return
        AppState.nav = nav
        AppState.notifyChanged()
        ClusterLink.onNavUpdate(nav)
    }

    companion object {
        val MAPS_PACKAGES = setOf("com.google.android.apps.maps", "com.google.android.apps.mapslite")
    }
}
