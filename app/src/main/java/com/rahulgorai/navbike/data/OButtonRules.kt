package com.rahulgorai.navbike.data

/**
 * Rules for the cluster's ○ button: (situation, gesture) -> action.
 *
 * The N160 S reports exactly two things from that button: each short press (counted, so 1/2/3
 * taps can be told apart by timing) and a hold of 3 s or more. Everything else here is policy
 * the rider configures. Pure Kotlin so it is unit-testable.
 */
enum class OContext(val label: String, val hint: String) {
    INCOMING_CALL("Incoming call", "Phone is ringing"),
    ONGOING_CALL("On a call", "Answered or outgoing call. Untested whether the cluster passes ○ through here."),
    MUSIC_PLAYING("Music playing", "Any player — Spotify, YouTube Music…"),
    MUSIC_PAUSED("Music paused", "A player is open but paused"),
    IDLE("Nothing happening", "No call, no music. Needs \"Keep ○ active: Always\"."),
}

enum class Gesture(val label: String) { TAP1("1 tap"), TAP2("2 taps"), TAP3("3 taps"), HOLD("Hold 3 s") }

enum class OAction(val label: String) {
    NOTHING("Do nothing"),
    ANSWER_CALL("Answer"),
    REJECT_CALL("Reject"),
    REJECT_WITH_SMS("Reject + send quick reply"),
    END_CALL("End call"),
    PLAY_PAUSE("Play / pause"),
    NEXT_TRACK("Next track"),
    PREVIOUS_TRACK("Previous track"),
    VOLUME_UP("Volume up"),
    VOLUME_DOWN("Volume down"),
    NAVIGATE_HOME("Navigate home"),
    OPEN_MAPS("Open Google Maps"),
    SHARE_LOCATION("Text my location"),
}

/** When Nav Bike holds the cluster in its call display so ○ presses reach the phone. */
enum class OButtonWhen(val label: String) {
    OFF("Only during real calls"),
    WITH_MUSIC("Calls + when music is open"),
    ALWAYS("Always"),
}

object OButtonRules {
    private val COMMON = listOf(
        OAction.NOTHING, OAction.PLAY_PAUSE, OAction.NEXT_TRACK, OAction.PREVIOUS_TRACK,
        OAction.VOLUME_UP, OAction.VOLUME_DOWN, OAction.NAVIGATE_HOME, OAction.OPEN_MAPS, OAction.SHARE_LOCATION,
    )

    /** Actions that make sense in each situation; the UI only offers these. */
    fun allowed(ctx: OContext): List<OAction> = when (ctx) {
        OContext.INCOMING_CALL -> listOf(OAction.NOTHING, OAction.ANSWER_CALL, OAction.REJECT_CALL, OAction.REJECT_WITH_SMS)
        OContext.ONGOING_CALL -> listOf(OAction.NOTHING, OAction.END_CALL, OAction.VOLUME_UP, OAction.VOLUME_DOWN)
        else -> COMMON
    }

    fun key(ctx: OContext, g: Gesture) = "${ctx.name}.${g.name}"

    val DEFAULTS: Map<String, OAction> = mapOf(
        key(OContext.INCOMING_CALL, Gesture.TAP1) to OAction.ANSWER_CALL,
        key(OContext.INCOMING_CALL, Gesture.HOLD) to OAction.REJECT_WITH_SMS,
        key(OContext.ONGOING_CALL, Gesture.HOLD) to OAction.END_CALL,
        key(OContext.MUSIC_PLAYING, Gesture.TAP1) to OAction.PLAY_PAUSE,
        key(OContext.MUSIC_PLAYING, Gesture.TAP2) to OAction.NEXT_TRACK,
        key(OContext.MUSIC_PLAYING, Gesture.TAP3) to OAction.PREVIOUS_TRACK,
        key(OContext.MUSIC_PAUSED, Gesture.TAP1) to OAction.PLAY_PAUSE,
        key(OContext.MUSIC_PAUSED, Gesture.TAP2) to OAction.NEXT_TRACK,
        key(OContext.MUSIC_PAUSED, Gesture.TAP3) to OAction.PREVIOUS_TRACK,
        // Holds are reliable on this cluster where quick multi-taps aren't: next while playing,
        // previous while paused.
        key(OContext.MUSIC_PLAYING, Gesture.HOLD) to OAction.NEXT_TRACK,
        key(OContext.MUSIC_PAUSED, Gesture.HOLD) to OAction.PREVIOUS_TRACK,
        key(OContext.IDLE, Gesture.TAP1) to OAction.PLAY_PAUSE,
        key(OContext.IDLE, Gesture.HOLD) to OAction.NAVIGATE_HOME,
    )

    /** The rider's choice, else the default, else nothing — never an action invalid for [ctx]. */
    fun resolve(overrides: Map<String, OAction>, ctx: OContext, g: Gesture): OAction {
        val a = overrides[key(ctx, g)] ?: DEFAULTS[key(ctx, g)] ?: OAction.NOTHING
        return if (a in allowed(ctx)) a else OAction.NOTHING
    }

    /** 1 tap can fire at once unless 2 or 3 taps mean something in this situation. */
    fun needsCountWindow(overrides: Map<String, OAction>, ctx: OContext): Boolean =
        resolve(overrides, ctx, Gesture.TAP2) != OAction.NOTHING || resolve(overrides, ctx, Gesture.TAP3) != OAction.NOTHING

    fun tapGesture(count: Int): Gesture = when (count) { 1 -> Gesture.TAP1; 2 -> Gesture.TAP2; else -> Gesture.TAP3 }

    fun encode(map: Map<String, OAction>): Set<String> = map.map { (k, v) -> "$k=${v.name}" }.toSet()

    fun decode(set: Set<String>): Map<String, OAction> = set.mapNotNull { e ->
        val i = e.indexOf('=')
        if (i <= 0) null else runCatching { e.substring(0, i) to OAction.valueOf(e.substring(i + 1)) }.getOrNull()
    }.toMap()
}
