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

/** What the cluster's bottom display shows while navigating (outside alerts and calls). */
enum class NavBottom(val label: String) {
    CLUSTER("Cluster's own (Nav Bike stays out)"),
    BIKE_TEXT("Song / Nav Bike text"),
    ETA("Arrival time"),
    DISTANCE("Distance left"),
    ALTERNATE("Arrival time and distance, switching"),
}

/** Which manoeuvres get a lane / keep alert in the bottom display. */
enum class LaneScope(val label: String) { LANES("Keep, fork, ramp, merge"), ALL_TURNS("Every turn") }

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
    /** When the cluster is held in its call display so the ○ button reaches the phone. */
    val oButtonWhen: OButtonWhen = OButtonWhen.WITH_MUSIC,
    /** Which borrowed call state holds the cluster in button mode. INCOMING is the one verified to forward presses. */
    val musicButtonStyle: com.rahulgorai.navbike.protocol.CallStateCode = com.rahulgorai.navbike.protocol.CallStateCode.INCOMING,
    /** Rider's ○ rules, overriding [OButtonRules.DEFAULTS]. */
    val oButtonRules: Map<String, OAction> = emptyMap(),
    /** What the bottom display shows when ○ is held active with nothing playing. */
    val idleText: String = "NAV BIKE",
    /** Lane / keep alerts in the bottom display before splits ("KEEP RIGHT - FLYOVER"). */
    val laneAlerts: Boolean = true,
    val laneAlertMeters: Int = 150,
    val laneScope: LaneScope = LaneScope.LANES,
    val navBottom: NavBottom = NavBottom.ALTERNATE,
    /** Switch interval for [NavBottom.ALTERNATE]. */
    val navBottomSeconds: Int = 2,
    /** Message shown in the bottom display while connected and not navigating. */
    val standingEnabled: Boolean = false,
    val standingText: String = "",
    /** How long it shows after each connect / end of navigation; 0 = always. */
    val standingSeconds: Int = 30,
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
            // Always Classic: Ride Connect's own traffic to this bike is Classic (HCI capture), and
            // V2 frames make the cluster read the name one byte late ("1Hello" shows as "Hello").
            protocol = ProtocolGen.CLASSIC,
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
            oButtonWhen = p.enum("o_when", if (p.getBoolean("music_buttons", true)) d.oButtonWhen else OButtonWhen.OFF),
            musicButtonStyle = p.enum("music_button_style", d.musicButtonStyle),
            oButtonRules = OButtonRules.decode(p.getStringSet("o_rules", emptySet())!!).ifEmpty {
                // Carry over the earlier "hold rejects + SMS" switch if it was turned off.
                if (!p.getBoolean("reject_sms", true)) mapOf(OButtonRules.key(OContext.INCOMING_CALL, Gesture.HOLD) to OAction.REJECT_CALL) else emptyMap()
            },
            idleText = p.getString("idle_text", d.idleText)!!,
            laneAlerts = p.getBoolean("lane_alerts", d.laneAlerts),
            laneAlertMeters = p.getInt("lane_meters", d.laneAlertMeters),
            laneScope = p.enum("lane_scope", d.laneScope),
            navBottom = p.enum("nav_bottom", d.navBottom),
            navBottomSeconds = p.getInt("nav_bottom_secs", d.navBottomSeconds),
            standingEnabled = p.getBoolean("standing_on", d.standingEnabled),
            standingText = p.getString("standing_text", d.standingText)!!,
            standingSeconds = p.getInt("standing_secs", d.standingSeconds),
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
            .putString("o_when", s.oButtonWhen.name).putString("music_button_style", s.musicButtonStyle.name)
            .putStringSet("o_rules", OButtonRules.encode(s.oButtonRules)).putString("idle_text", s.idleText)
            .putBoolean("lane_alerts", s.laneAlerts).putInt("lane_meters", s.laneAlertMeters)
            .putString("lane_scope", s.laneScope.name)
            .putString("nav_bottom", s.navBottom.name).putInt("nav_bottom_secs", s.navBottomSeconds)
            .putBoolean("standing_on", s.standingEnabled).putString("standing_text", s.standingText)
            .putInt("standing_secs", s.standingSeconds)
            .putString("theme", s.themeMode.name).putBoolean("dynamic_color", s.dynamicColor)
            .apply()
    }

}
