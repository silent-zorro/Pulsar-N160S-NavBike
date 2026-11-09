package com.rahulgorai.navbike

import com.rahulgorai.navbike.data.Gesture
import com.rahulgorai.navbike.data.OAction
import com.rahulgorai.navbike.data.OButtonRules
import com.rahulgorai.navbike.data.OContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OButtonRulesTest {
    private val none = emptyMap<String, OAction>()

    @Test fun defaultsMatchTheRequestedBehaviour() {
        assertEquals(OAction.ANSWER_CALL, OButtonRules.resolve(none, OContext.INCOMING_CALL, Gesture.TAP1))
        assertEquals(OAction.REJECT_WITH_SMS, OButtonRules.resolve(none, OContext.INCOMING_CALL, Gesture.HOLD))
        assertEquals(OAction.PLAY_PAUSE, OButtonRules.resolve(none, OContext.MUSIC_PLAYING, Gesture.TAP1))
        assertEquals(OAction.NEXT_TRACK, OButtonRules.resolve(none, OContext.MUSIC_PLAYING, Gesture.HOLD))
        assertEquals(OAction.PREVIOUS_TRACK, OButtonRules.resolve(none, OContext.MUSIC_PAUSED, Gesture.HOLD))
        assertEquals(OAction.NOTHING, OButtonRules.resolve(none, OContext.MUSIC_PLAYING, Gesture.TAP2))
        assertEquals(OAction.NOTHING, OButtonRules.resolve(none, OContext.INCOMING_CALL, Gesture.TAP2))
    }

    @Test fun overridesWinAndInvalidActionsAreDropped() {
        val m = mapOf(
            OButtonRules.key(OContext.MUSIC_PLAYING, Gesture.HOLD) to OAction.NAVIGATE_HOME,
            // Nonsense for this situation — must never fire.
            OButtonRules.key(OContext.MUSIC_PLAYING, Gesture.TAP1) to OAction.ANSWER_CALL,
        )
        assertEquals(OAction.NAVIGATE_HOME, OButtonRules.resolve(m, OContext.MUSIC_PLAYING, Gesture.HOLD))
        assertEquals(OAction.NOTHING, OButtonRules.resolve(m, OContext.MUSIC_PLAYING, Gesture.TAP1))
    }

    @Test fun answeringIsNotDelayedByTheTapWindow() {
        assertFalse(OButtonRules.needsCountWindow(none, OContext.INCOMING_CALL))
        assertFalse(OButtonRules.needsCountWindow(none, OContext.MUSIC_PLAYING))
        val m = mapOf(OButtonRules.key(OContext.INCOMING_CALL, Gesture.TAP2) to OAction.REJECT_CALL)
        assertTrue(OButtonRules.needsCountWindow(m, OContext.INCOMING_CALL))
    }

    @Test fun tapCountsMapToGestures() {
        assertEquals(Gesture.TAP1, OButtonRules.tapGesture(1))
        assertEquals(Gesture.TAP2, OButtonRules.tapGesture(2))
        assertEquals(Gesture.TAP3, OButtonRules.tapGesture(3))
        assertEquals(Gesture.TAP3, OButtonRules.tapGesture(5))
    }

    @Test fun storageRoundTrips() {
        val m = mapOf(
            OButtonRules.key(OContext.IDLE, Gesture.TAP2) to OAction.SHARE_LOCATION,
            OButtonRules.key(OContext.ONGOING_CALL, Gesture.TAP1) to OAction.VOLUME_UP,
        )
        assertEquals(m, OButtonRules.decode(OButtonRules.encode(m)))
        assertEquals(emptyMap<String, OAction>(), OButtonRules.decode(setOf("garbage", "X.Y=NOT_AN_ACTION")))
    }
}
