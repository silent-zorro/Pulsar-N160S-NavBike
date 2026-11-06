package com.rahulgorai.navbike

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.rahulgorai.navbike.data.SettingsState
import com.rahulgorai.navbike.phone.RideActions

/**
 * Launcher long-press shortcuts. The N160 S cluster's buttons never reach the phone, so
 * "Take Me Home" lives here instead: one tap from the home screen or the icon's menu.
 */
object Shortcuts {
    fun update(context: Context, s: SettingsState) {
        val list = buildList {
            if (s.homeAddress.isNotBlank()) {
                val uri = Uri.parse("google.navigation:q=${Uri.encode(s.homeAddress.trim())}&mode=l")
                add(
                    ShortcutInfoCompat.Builder(context, "home")
                        .setShortLabel("Navigate home")
                        .setLongLabel("Navigate home on the bike")
                        .setIcon(IconCompat.createWithResource(context, R.drawable.ic_shortcut_home))
                        .setIntent(Intent(Intent.ACTION_VIEW, uri).setPackage(RideActions.MAPS))
                        .build(),
                )
            }
            if (s.shareContact.isNotBlank()) {
                add(
                    ShortcutInfoCompat.Builder(context, "share")
                        .setShortLabel("Text my location")
                        .setIcon(IconCompat.createWithResource(context, R.drawable.ic_shortcut_pin))
                        .setIntent(Intent(context, MainActivity::class.java).setAction(ACTION_SHARE_LOCATION))
                        .build(),
                )
            }
        }
        try { ShortcutManagerCompat.setDynamicShortcuts(context, list) } catch (_: Exception) {}
    }

    const val ACTION_SHARE_LOCATION = "com.rahulgorai.navbike.SHARE_LOCATION"
}
