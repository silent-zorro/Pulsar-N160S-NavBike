package com.rahulgorai.navbike.data

import android.content.Context
import android.content.SharedPreferences
import com.rahulgorai.navbike.protocol.ProtocolGen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class LinkMode {
    /** Only turn-by-turn. Ride Connect can keep running for calls and music. */
    NAV_ONLY,
    /** Nav Bike is the cluster's only phone app: heartbeat, alerts, music, calls, buttons. */
    FULL,
}

enum class TextMode { AUTO, INSTRUCTION, ROAD }

enum class ThemeMode { AUTO, LIGHT, DARK }

/** What a remappable cluster button does. */
enum class ButtonAction(val label: String) {
    DEFAULT("Default"),
    NAVIGATE_HOME("Navigate home (Google Maps)"),
    SHARE_LOCATION("Text my location to contact"),
    PLAY_PAUSE("Play / pause music"),
    NEXT_TRACK("Next track"),
    OPEN_MAPS("Open Google Maps"),
    NOTHING("Do nothing"),
}

data class SettingsState(
    val bikeAddress: String = "",
    val bikeName: String = "",
    val mode: LinkMode = LinkMode.FULL,
    val protocol: ProtocolGen = ProtocolGen.CLASSIC,
    val navEnabled: Boolean = true,
    val blink: Boolean = true,
    val textMode: TextMode = TextMode.AUTO,
    val smoothing: Boolean = true,
    val iconLearning: Boolean = true,
    val speedAlertKmh: Int = 0,
    val alertApps: Set<String> = DEFAULT_ALERT_APPS,
    val alertShowAppName: Boolean = true,
    val musicEnabled: Boolean = true,
    val callsEnabled: Boolean = true,
    val replyOnReject: Boolean = false,
    val quickReply: String = "Riding right now, will call you back.",
    val homeAddress: String = "",
    val shareContact: String = "",
    val takeMeHomeAction: ButtonAction = ButtonAction.NAVIGATE_HOME,
    val stopAction: ButtonAction = ButtonAction.DEFAULT,
    val launchMediaAction: ButtonAction = ButtonAction.DEFAULT,
    val themeMode: ThemeMode = ThemeMode.AUTO,
    val dynamicColor: Boolean = true,
) {
    val full get() = mode == LinkMode.FULL

    companion object {
        val DEFAULT_ALERT_APPS = setOf("com.whatsapp", "com.whatsapp.w4b", "com.google.android.apps.messaging")
    }
}

/**
 * SharedPreferences behind a StateFlow. Small, synchronous, and readable from the
 * notification listener and the BLE thread without any coroutine plumbing.
 */
object Settings {
    private lateinit var prefs: SharedPreferences
    private val _state = MutableStateFlow(SettingsState())
    val state: StateFlow<SettingsState> = _state.asStateFlow()
    val now: SettingsState get() = _state.value

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences("navbike", Context.MODE_PRIVATE)
        _state.value = load()
    }

    private inline fun <reified E : Enum<E>> SharedPreferences.enum(key: String, def: E): E =
        getString(key, null)?.let { runCatching { enumValueOf<E>(it) }.getOrNull() } ?: def

    private fun load(): SettingsState {
        val d = SettingsState()
        val p = prefs
        return SettingsState(
            bikeAddress = p.getString("bike_addr", d.bikeAddress)!!,
            bikeName = p.getString("bike_name", d.bikeName)!!,
            mode = p.enum("mode", d.mode),
            protocol = p.enum("protocol", d.protocol),
            navEnabled = p.getBoolean("enabled", d.navEnabled),
            blink = p.getBoolean("blink", d.blink),
            textMode = p.enum("text_mode", d.textMode),
            smoothing = p.getBoolean("smoothing", d.smoothing),
            iconLearning = p.getBoolean("icon_learning", d.iconLearning),
            speedAlertKmh = p.getInt("speed_alert", d.speedAlertKmh),
            alertApps = p.getStringSet("alert_apps", d.alertApps)!!.toSet(),
            alertShowAppName = p.getBoolean("alert_app_name", d.alertShowAppName),
            musicEnabled = p.getBoolean("music", d.musicEnabled),
            callsEnabled = p.getBoolean("calls", d.callsEnabled),
            replyOnReject = p.getBoolean("reply_on_reject", d.replyOnReject),
            quickReply = p.getString("quick_reply", d.quickReply)!!,
            homeAddress = p.getString("home", d.homeAddress)!!,
            shareContact = p.getString("share_contact", d.shareContact)!!,
            takeMeHomeAction = p.enum("btn_home", d.takeMeHomeAction),
            stopAction = p.enum("btn_stop", d.stopAction),
            launchMediaAction = p.enum("btn_media", d.launchMediaAction),
            themeMode = p.enum("theme", d.themeMode),
            dynamicColor = p.getBoolean("dynamic_color", d.dynamicColor),
        )
    }

    fun update(block: (SettingsState) -> SettingsState) {
        val s = block(_state.value)
        _state.value = s
        prefs.edit()
            .putString("bike_addr", s.bikeAddress).putString("bike_name", s.bikeName)
            .putString("mode", s.mode.name).putString("protocol", s.protocol.name)
            .putBoolean("enabled", s.navEnabled).putBoolean("blink", s.blink)
            .putString("text_mode", s.textMode.name).putBoolean("smoothing", s.smoothing)
            .putBoolean("icon_learning", s.iconLearning).putInt("speed_alert", s.speedAlertKmh)
            .putStringSet("alert_apps", s.alertApps).putBoolean("alert_app_name", s.alertShowAppName)
            .putBoolean("music", s.musicEnabled).putBoolean("calls", s.callsEnabled)
            .putBoolean("reply_on_reject", s.replyOnReject).putString("quick_reply", s.quickReply)
            .putString("home", s.homeAddress).putString("share_contact", s.shareContact)
            .putString("btn_home", s.takeMeHomeAction.name).putString("btn_stop", s.stopAction.name)
            .putString("btn_media", s.launchMediaAction.name)
            .putString("theme", s.themeMode.name).putBoolean("dynamic_color", s.dynamicColor)
            .apply()
    }

}
