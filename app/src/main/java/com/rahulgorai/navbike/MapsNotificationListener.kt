package com.rahulgorai.navbike

import android.app.Notification
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.rahulgorai.navbike.ble.ClusterLink
import com.rahulgorai.navbike.cluster.ControlRouter
import com.rahulgorai.navbike.data.Settings
import com.rahulgorai.navbike.maps.IconClassifier
import com.rahulgorai.navbike.maps.MapsNavParser
import com.rahulgorai.navbike.phone.VoipCalls
import com.rahulgorai.navbike.protocol.AlertKind
import com.rahulgorai.navbike.service.RideService

/**
 * Reads Google Maps' ongoing navigation notification (turn-by-turn) and, in FULL mode,
 * notifications from the apps the rider picked (feature 5). The system keeps this bound,
 * so it is also what keeps Nav Bike alive in NAV_ONLY mode.
 */
class MapsNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        AppState.log("Notification access active")
        if (Settings.now.full) RideService.startIfAllowed(this)
        try { activeNotifications?.firstOrNull { isMapsNav(it) }?.let { handleMaps(it) } } catch (_: Exception) {}
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        when {
            isMapsNav(sbn) -> handleMaps(sbn)
            VoipCalls.isCallNotification(sbn) -> if (Settings.now.full) VoipCalls.onPosted(sbn)
            else -> handleAlert(sbn)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (isMapsNav(sbn)) {
            AppState.set { it.copy(nav = null) }
            ClusterLink.onNavEnded()
        } else if (VoipCalls.isCallNotification(sbn)) {
            val others = try { activeNotifications?.toList().orEmpty() } catch (_: Exception) { emptyList() }
            VoipCalls.onRemoved(sbn, others)
        }
    }

    private fun isMapsNav(sbn: StatusBarNotification): Boolean {
        if (sbn.packageName !in MAPS_PACKAGES) return false
        val n = sbn.notification
        return n.category == Notification.CATEGORY_NAVIGATION ||
            (n.flags and Notification.FLAG_ONGOING_EVENT != 0 && n.channelId?.contains("foreground") == true)
    }

    private fun handleMaps(sbn: StatusBarNotification) {
        if (!Settings.now.navEnabled) return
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
        var nav = MapsNavParser.parse(raw) ?: return

        // Feature 3: the arrow picture. Learn it from clear text, use it when the text is vague.
        if (Settings.now.iconLearning) {
            val h = IconClassifier.hash(sbn.notification.getLargeIcon())
            if (h != null) {
                if (nav.turnConfident) IconClassifier.learn(h, nav.turn)
                else IconClassifier.classify(h)?.let { t ->
                    if (t != nav.turn) nav = nav.copy(turn = t, turnSource = "icon")
                }
            }
        }

        AppState.set { it.copy(nav = nav) }
        AppState.setDiag { it.copy(rawMaps = "title=${raw.title}\nsub=${raw.subText}\nprogress=${raw.progress}/${raw.progressMax}") }
        ClusterLink.onNavUpdate(nav)
    }

    // ---------------------------------------------------------------- feature 5

    private val recent = LinkedHashMap<String, Long>()

    private fun handleAlert(sbn: StatusBarNotification) {
        val s = Settings.now
        if (!s.full || sbn.packageName !in s.alertApps) return
        val n = sbn.notification
        if (n.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_GROUP_SUMMARY) != 0) return
        if (n.category == Notification.CATEGORY_CALL || n.category == Notification.CATEGORY_PROGRESS) return
        val e = n.extras
        val title = (e.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) ?: e.getCharSequence(Notification.EXTRA_TITLE))
            ?.toString()?.trim().orEmpty()
        if (title.isEmpty()) return
        val body = e.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        // Apps re-post the same notification as messages arrive; one alert per sender per 20 s.
        val key = sbn.packageName + "|" + title
        val now = System.currentTimeMillis()
        if ((recent[key] ?: 0L) > now - 20_000) return
        recent[key] = now
        if (recent.size > 50) recent.remove(recent.keys.first())

        val label = appLabel(sbn.packageName)
        val text = if (s.alertShowAppName && !sbn.packageName.startsWith("com.whatsapp")) "$label: $title" else title
        val kind = if (sbn.packageName == Telephony.Sms.getDefaultSmsPackage(this)) AlertKind.SMS else AlertKind.WHATSAPP
        AppState.set { it.copy(alertCount = it.alertCount + 1, lastAlert = "$text — ${body.take(60)}") }
        ControlRouter.rememberAlert(kind, text)
        ClusterLink.sendAlert(kind, text)
        ClusterLink.pushGeneral()
    }

    private fun appLabel(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg }

    companion object {
        val MAPS_PACKAGES = setOf("com.google.android.apps.maps", "com.google.android.apps.mapslite")
    }
}
