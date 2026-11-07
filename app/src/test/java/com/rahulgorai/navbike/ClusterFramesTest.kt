package com.rahulgorai.navbike

import com.rahulgorai.navbike.data.SettingsState
import com.rahulgorai.navbike.data.TextMode
import com.rahulgorai.navbike.maps.IconClassifier
import com.rahulgorai.navbike.maps.NavEngine
import com.rahulgorai.navbike.maps.NavState
import com.rahulgorai.navbike.protocol.Acks
import com.rahulgorai.navbike.protocol.AlertKind
import com.rahulgorai.navbike.protocol.CallStateCode
import com.rahulgorai.navbike.protocol.ClusterFrames
import com.rahulgorai.navbike.protocol.ControlFrame
import com.rahulgorai.navbike.protocol.PhoneStatus
import com.rahulgorai.navbike.protocol.PlayState
import com.rahulgorai.navbike.protocol.ProtocolGen
import com.rahulgorai.navbike.protocol.TbtFrame.Turn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClusterFramesTest {
    private fun u(b: Byte) = b.toInt() and 0xFF

    @Test fun classicGeneralLayout() {
        val s = PhoneStatus(volume = 7, headset = true, batteryLevel = 3, signal = 4,
            callState = CallStateCode.INCOMING, callerName = "Amit", missedCallCount = 2, alertCount = 5)
        val a = Acks(callReject = 9, missedCallGet = 4)
        val f = ClusterFrames.generalClassic(s, a)
        assertEquals(55, f.size)
        assertEquals(0xC0 or 0x10 or 7, u(f[0]))
        assertEquals(1 or (3 shl 3), u(f[1]))
        assertEquals(4, u(f[2]))
        assertEquals(0, u(f[3])); assertEquals(1, u(f[4]))   // not in an active call
        assertEquals(9, u(f[5])); assertEquals(2, u(f[13])); assertEquals(4, u(f[14])); assertEquals(5, u(f[15]))
        assertEquals(1, u(f[18])); assertEquals(4, u(f[20])); assertEquals("Amit", String(f, 21, 4))  // Classic: len @20, text @21 (verified on the bike)
    }

    @Test fun v2GeneralChecksumAndModel() {
        val f = ClusterFrames.generalV2(PhoneStatus(batteryLevel = 4, phoneModel = "POCO F6", dnd = true), Acks(callAccept = 3))
        assertEquals(89, f.size)
        assertEquals(0x80 or (3 shl 4), u(f[1]))  // DND bit, battery capped at 3, no call
        assertEquals(3, u(f[4]))
        assertEquals(7, u(f[55])); assertEquals("POCO F6", String(f, 56, 7))
        var sum = 0; for (i in 0 until 88) sum = (sum + u(f[i])) and 0xFF
        assertEquals(sum, u(f[88]))
    }

    @Test fun alertAndMissedCall() {
        val a = ClusterFrames.alert(ProtocolGen.CLASSIC, AlertKind.WHATSAPP, "Priya 😀 Sharma")
        assertEquals(40, a.size); assertEquals(2, u(a[0]))
        assertEquals("Priya Sharma", String(a, 2, u(a[1])))   // emoji stripped, ASCII only
        val v2 = ClusterFrames.alert(ProtocolGen.V2, AlertKind.SMS, "x", epochSeconds = 0x01020304)
        assertEquals(44, v2.size); assertEquals(listOf(1, 2, 3, 4), (34..37).map { u(v2[it]) })
        val m = ClusterFrames.missedCall(ProtocolGen.CLASSIC, "Mom", "9876543210")
        assertEquals(74, m.size); assertEquals("Mom", String(m, 2, 3)); assertEquals("9876543210", String(m, 35, 10))
        val mu = ClusterFrames.missedCall(ProtocolGen.V2, "9876543210", "9876543210")
        assertEquals(0, u(mu[1]))  // V2 omits a name that is just the number
    }

    @Test fun musicLayout() {
        val f = ClusterFrames.music("Song", "Album", "Artist", 75, 300, PlayState.PLAYING)
        assertEquals(111, f.size)
        assertEquals("Song", String(f, 2, 4)); assertEquals("Album", String(f, 35, 5)); assertEquals("Artist", String(f, 68, 6))
        assertEquals(75, (u(f[100]) shl 8) or u(f[101])); assertEquals(300, (u(f[102]) shl 8) or u(f[103]))
        assertEquals(2, u(f[104]))
    }

    @Test fun controlParse() {
        val b = ByteArray(20)
        b[0] = (0x40 or 6).toByte(); b[1] = 3; b[5] = 7; b[8] = 2; b[16] = 9; b[17] = 11
        val c = ControlFrame.parse(b)!!
        assertEquals(6, c.volume); assertEquals(1, c.dialSource); assertEquals(3, c.callAccept)
        assertEquals(7, c.takeMeHome); assertEquals(2, c.skipNext); assertEquals(4, c.dialIndex); assertEquals(11, c.dialTxn)
        assertEquals(null, ControlFrame.parse(ByteArray(10)))
    }

    private fun nav(step: Int, total: Int, instr: String = "Turn left onto MG Road") =
        NavState(instr, "MG Road", Turn.TURN_LEFT, 0, step, total, 9, 30, false, 1, road = "MG Road")

    @Test fun smoothingNeverPassesNextRoundingStep() {
        val e = NavEngine()
        e.update(nav(1500, 5000), now = 0)
        e.update(nav(1400, 4900), now = 10_000)  // 10 m/s from Maps deltas
        val out = e.frame(SettingsState(smoothing = true), 0, null, now = 15_000)!!
        // 5 s * 10 m/s = 50 m, inside the 100 m step -> 1350
        assertEquals(1350, out.step)
        val late = e.frame(SettingsState(smoothing = true), 0, null, now = 25_000)!!
        assertEquals(1301, late.step)  // clamped just above the next value Maps will post (1.3 km)
    }

    @Test fun speedWarningAndTextModes() {
        val e = NavEngine(); e.update(nav(300, 900), now = 0)
        assertEquals("SLOW DOWN 72 KMH", e.frame(SettingsState(speedAlertKmh = 60), 0, 72, 0)!!.text)
        assertEquals("MG Road", e.frame(SettingsState(textMode = TextMode.ROAD), 0, null, 0)!!.text)
        assertEquals("Turn left onto MG Road", e.frame(SettingsState(textMode = TextMode.INSTRUCTION), 0, null, 0)!!.text)
    }

    @Test fun dHashIsStable() {
        val px = IntArray(72) { i -> if (i % 9 < 4) 0xFF000000.toInt() else 0 }
        val h = IconClassifier.dHash(px)
        assertTrue(h != 0L)
        assertEquals(h, IconClassifier.dHash(px.copyOf()))
    }
}
