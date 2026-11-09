package com.rahulgorai.navbike

import com.rahulgorai.navbike.maps.LaneText
import com.rahulgorai.navbike.maps.MapsNavParser
import com.rahulgorai.navbike.protocol.TbtFrame.Turn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaneTextTest {
    @Test fun flyoverWording() {
        val nav = MapsNavParser.parse(MapsNavParser.Raw(
            title = "150 m · Keep right to take the flyover", text = null, subText = "Arrive 9:30 pm"))!!
        assertEquals(Turn.KEEP_RIGHT, nav.turn)
        assertEquals("KEEP RIGHT - FLYOVER", LaneText.build(nav.turn, nav.instruction, nav.road))
    }

    @Test fun roadNameWhenNoLandmark() {
        assertEquals("KEEP LEFT - NH 48", LaneText.build(Turn.KEEP_LEFT, "Keep left to continue on NH 48", "NH 48"))
        assertEquals("KEEP LEFT", LaneText.build(Turn.KEEP_LEFT, "Keep left", ""))
    }

    @Test fun fitsTheField() {
        val t = LaneText.build(Turn.RAMP_RIGHT, "Take the ramp", "Sardar Vallabhbhai Patel Road Extension")
        assertTrue(t.length <= 30)
    }

    @Test fun ferryAndWrongWayNeverReachTheCluster() {
        assertFalse(Turn.FERRY.supportedOnN160S)
        assertFalse(Turn.WRONG_WAY.supportedOnN160S)
        assertEquals(Turn.STRAIGHT, MapsNavParser.parse(MapsNavParser.Raw(title = "2 km · Take the ferry", text = null, subText = null))!!.turn)
    }
}

class NavBottomTextTest {
    private fun nav(total: Int) = com.rahulgorai.navbike.maps.NavState(
        "Turn left", "Turn left", Turn.TURN_LEFT, 0, 300, total, 9, 5, false, 1,
    )

    @Test fun etaUsesDotsTheClusterCanDraw() {
        assertEquals("ETA 9.05 PM", com.rahulgorai.navbike.cluster.NavBottomText.eta(nav(5000)))
    }

    @Test fun distanceUnits() {
        assertEquals("850 M LEFT", com.rahulgorai.navbike.cluster.NavBottomText.distance(nav(850)))
        assertEquals("12.4 KM LEFT", com.rahulgorai.navbike.cluster.NavBottomText.distance(nav(12_400)))
    }
}

class LaneTextSideWordsTest {
    @Test fun sideWordsAreNotRoadNames() {
        assertEquals("TURN RIGHT", LaneText.build(Turn.TURN_RIGHT, "Turn right to stay on the right", "the right"))
        assertEquals("KEEP LEFT", LaneText.build(Turn.KEEP_LEFT, "Keep left", "the left lane"))
    }
}
