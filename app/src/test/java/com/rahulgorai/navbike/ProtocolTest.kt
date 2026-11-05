package com.rahulgorai.navbike

import com.rahulgorai.navbike.maps.ManeuverParser
import com.rahulgorai.navbike.maps.MapsNavParser
import com.rahulgorai.navbike.protocol.TbtFrame
import com.rahulgorai.navbike.protocol.TbtFrame.Turn
import org.junit.Assert.assertEquals
import org.junit.Test

class ProtocolTest {
    private fun u(b: Byte) = b.toInt() and 0xFF

    @Test fun frameLayoutMatchesOfficialApp() {
        // turn left in 250 m, 12.5 km remaining, ETA 9:07 pm, text "MG Road"
        val f = TbtFrame.build(true, Turn.TURN_LEFT.code, 250, 12500, 9, 7, false, 0, "MG Road")
        assertEquals(48, f.size)
        assertEquals(0x01 or 0x10 or 0x80, u(f[0]))      // active | metres | PM
        assertEquals(73, u(f[1]))
        assertEquals(listOf(0, 0, 250, 0), (2..5).map { u(f[it]) }) // frac lo/hi, int lo/hi
        assertEquals(7, u(f[6]))                          // minute
        assertEquals(9, u(f[7]))                          // hour
        assertEquals(listOf(50, 0, 12, 0), (8..11).map { u(f[it]) }) // 12.50 km
        assertEquals(0 or (1 shl 2), u(f[12]))            // km unit, GPS active
        assertEquals(7, u(f[14]))
        assertEquals("MG Road", String(f, 15, 7))
        var sum = 0; for (i in 0 until 47) sum = (sum + f[i]) and 0xFF
        assertEquals(sum, u(f[47]))
    }

    @Test fun roundaboutExitInHighNibble() {
        val f = TbtFrame.build(true, Turn.ROUNDABOUT_LEFT.code, 80, 900, 12, 0, true, 2, "")
        assertEquals(12 or (2 shl 4), u(f[7]))
        assertEquals(0, u(f[14]))
    }

    @Test fun stopFrame() {
        val f = TbtFrame.stopFrame()
        assertEquals(0x10, u(f[0])); assertEquals(0x05, u(f[12])); assertEquals(0x15, u(f[47]))
    }

    @Test fun parsesRealMapsNotification() {
        val nav = MapsNavParser.parse(MapsNavParser.Raw(
            title = "6.6 km · Keep right to take the flyover", text = null,
            subText = "Arrive 12:06 am", shortCriticalText = "6.6 km",
            progress = 173, progressMax = 1402435))!!
        assertEquals(Turn.KEEP_RIGHT, nav.turn)
        assertEquals(6600, nav.stepMeters)
        assertEquals(1402435 - 173, nav.totalMeters)
        assertEquals(12, nav.etaHour12); assertEquals(6, nav.etaMinute); assertEquals(true, nav.etaIsAm)
        assertEquals("Keep right to take the flyover", nav.clusterText)
    }

    @Test fun parsesLegacyLayout() {
        val nav = MapsNavParser.parse(MapsNavParser.Raw(
            title = "200 m", text = "Turn left onto Sardar Vallabhbhai Patel Road",
            subText = "10 min · 3.2 km · 9:30 pm ETA"))!!
        assertEquals(Turn.TURN_LEFT, nav.turn)
        assertEquals(200, nav.stepMeters); assertEquals(3200, nav.totalMeters)
        assertEquals(9, nav.etaHour12); assertEquals(false, nav.etaIsAm)
        assertEquals("Sardar Vallabhbhai Patel Road", nav.clusterText)
    }

    @Test fun maneuvers() {
        fun p(s: String) = ManeuverParser.parse(s)
        assertEquals(Turn.ROUNDABOUT_LEFT to 2, p("At the roundabout, take the 2nd exit onto NH 48"))
        assertEquals(Turn.TURN_SLIGHT_RIGHT, p("Slight right toward Andheri").first)
        assertEquals(Turn.TURN_SHARP_LEFT, p("Sharp left onto Link Rd").first)
        assertEquals(Turn.U_TURN_RIGHT, p("Make a U-turn").first)
        assertEquals(Turn.TURN_LEFT, p("Turn left to stay on NH 48").first)
        assertEquals(Turn.KEEP_LEFT, p("Keep left at the fork").first)
        assertEquals(Turn.RAMP_RIGHT, p("Take the exit on the right toward Pune").first)
        assertEquals(Turn.STRAIGHT, p("Head north on SV Road").first)
        assertEquals(Turn.DESTINATION_REACHED, p("Your destination is on the left").first)
        assertEquals(Turn.MERGE, p("Merge onto Western Express Hwy").first)
    }

    @Test fun eta24h() {
        assertEquals(Triple(9, 30, false), MapsNavParser.parseEta("ETA 21:30"))
        assertEquals(Triple(12, 5, true), MapsNavParser.parseEta("Arrive 00:05"))
    }
}
