package com.rahulgorai.navbike.protocol

/**
 * Every phone -> cluster frame other than turn-by-turn, ported from Bajaj Ride Connect 1.11.80
 * (com.bajajconnect.utils.CallFrame and com.bajajconnect.ble.protocol.New*PacketV2).
 *
 * Two generations exist. Ride Connect picks per vehicle SKU (looked up from its server);
 * "Classic" is what clusters outside the V2 cohorts get. The user can switch in Settings.
 */
enum class ProtocolGen { CLASSIC, V2 }

/** Call state nibble used in the general frame (com.bajajconnect.enums.CallState). */
enum class CallStateCode(val code: Int) { NONE(0), INCOMING(1), OUTGOING(2), ACTIVE(3), ENDED(4) }

/** Alert kind for the alerts characteristic (com.bajajconnect.enums.Alert). */
enum class AlertKind(val code: Int) { SMS(1), WHATSAPP(2) }

/** Music play state (com.bajajconnect.enums.music.PlayStatus). */
enum class PlayState(val code: Int) { NONE(0), PAUSED(1), PLAYING(2) }

/** Everything the general ("phone status") heartbeat carries. */
data class PhoneStatus(
    val volume: Int = 5,              // 0..10
    val headset: Boolean = false,
    val batteryLevel: Int = 4,        // 0..4 (<20, <40, <60, <80, >=80 %)
    val signal: Int = 4,              // 0..4
    val dnd: Boolean = false,
    val callState: CallStateCode = CallStateCode.NONE,
    val callerName: String = "",
    val callProgressSeconds: Int = 0,
    val missedCallCount: Int = 0,
    val alertCount: Int = 0,
    val birthdayDay: Int = 0,
    val birthdayMonth: Int = 0,
    val phoneModel: String = "",
)

/** Echoes of the cluster's button counters, so it knows each press was handled. */
data class Acks(
    var callAccept: Int = 0,
    var callReject: Int = 0,
    var callRejectWithSms: Int = 0,
    var resumeSong: Int = 0,
    var pauseSong: Int = 0,
    var skipNext: Int = 0,
    var skipPrev: Int = 0,
    var stopSong: Int = 0,
    var launchMedia: Int = 0,
    var missedCallGet: Int = 0,
    var alertsGet: Int = 0,
    var takeMeHome: Int = 0,
    var selectSong: Int = 0,
)

object ClusterFrames {

    private fun ascii(s: String?, max: Int): ByteArray {
        // The cluster font is ASCII only; anything else would render as garbage.
        val clean = (s ?: "").replace(Regex("[^\\x20-\\x7E]"), "").replace(Regex(" {2,}"), " ").trim()
        val b = clean.toByteArray(Charsets.US_ASCII)
        return if (b.size > max) b.copyOf(max) else b
    }

    private var heartbeat = 0

    /** Prefix the caller-name field (classic frame). Toggled from the Test tab. */
    @Volatile var padName = false

    /**
     * What goes in front of the name when [padName] is on (Test tab experiments only).
     */
    @Volatile var padBytes: ByteArray = byteArrayOf(' '.code.toByte())

    fun general(gen: ProtocolGen, s: PhoneStatus, a: Acks): ByteArray =
        if (gen == ProtocolGen.V2) generalV2(s, a) else generalClassic(s, a)

    /** 55 bytes, com.bajajconnect.utils.CallFrame.phoneStatusNew. */
    internal fun generalClassic(s: PhoneStatus, a: Acks): ByteArray {
        heartbeat = (heartbeat + 1) and 0xFF
        val b = ByteArray(55)
        b[0] = (0xC0 or ((if (s.headset) 1 else 0) shl 4) or s.volume.coerceIn(0, 10)).toByte()
        b[1] = (s.callState.code or (s.batteryLevel.coerceIn(0, 4) shl 3)).toByte()
        b[2] = (s.signal.coerceIn(0, 7) and 7).toByte()
        val active = s.callState == CallStateCode.ACTIVE
        b[3] = (if (active) 1 else 0).toByte()
        b[4] = (if (active) 0 else 1).toByte()
        b[5] = a.callReject.toByte()
        b[6] = a.callRejectWithSms.toByte()
        b[7] = a.resumeSong.toByte()
        b[8] = a.pauseSong.toByte()
        b[9] = a.skipNext.toByte()
        b[10] = a.skipPrev.toByte()
        b[11] = a.stopSong.toByte()
        b[12] = a.launchMedia.toByte()
        b[13] = s.missedCallCount.coerceIn(0, 255).toByte()
        b[14] = a.missedCallGet.toByte()
        b[15] = s.alertCount.coerceIn(0, 255).toByte()
        b[16] = a.alertsGet.toByte()
        if (s.callState in CALL_STATES_WITH_NAME) {
            val text = ascii(s.callerName, 29)
            if (text.isNotEmpty()) {
                // Off by default: the missing first letter turned out to be V2 frames being read
                // as Classic (HCI capture). Kept switchable for the Test tab's name tests.
                val name = if (padName) padBytes + text else text
                b[18] = 1
                b[20] = name.size.toByte()
                System.arraycopy(name, 0, b, 21, name.size)
            }
        }
        b[53] = heartbeat.toByte()
        return b
    }

    /** 89 bytes with checksum, com.bajajconnect.ble.protocol.NewGeneralPacketV2. */
    internal fun generalV2(s: PhoneStatus, a: Acks): ByteArray {
        heartbeat = (heartbeat + 1) and 0xFF
        val b = ByteArray(89)
        b[0] = (0xC0 or ((if (s.headset) 1 else 0) shl 4) or (s.volume and 15)).toByte()
        b[1] = ((if (s.dnd) 0x80 else 0) or (s.batteryLevel.coerceIn(0, 3) shl 4) or (s.callState.code and 15)).toByte()
        b[2] = ((s.signal.coerceIn(0, 7) and 7) or ((s.birthdayDay and 31) shl 3)).toByte()
        b[3] = (s.birthdayMonth and 15).toByte()
        b[4] = a.callAccept.toByte()
        b[5] = a.callReject.toByte()
        b[6] = a.callRejectWithSms.toByte()
        b[7] = a.resumeSong.toByte()
        b[8] = a.pauseSong.toByte()
        b[9] = a.skipNext.toByte()
        b[10] = a.skipPrev.toByte()
        b[11] = a.stopSong.toByte()
        b[12] = a.launchMedia.toByte()
        b[13] = s.missedCallCount.coerceIn(0, 255).toByte()
        b[14] = a.missedCallGet.toByte()
        b[15] = s.alertCount.coerceIn(0, 255).toByte()
        b[16] = a.alertsGet.toByte()
        b[17] = a.selectSong.coerceIn(0, 4).toByte()
        if (s.callState in CALL_STATES_WITH_NAME) {
            val name = ascii(s.callerName, 32)
            if (name.isNotEmpty()) {
                b[18] = 1
                b[19] = name.size.toByte()
                System.arraycopy(name, 0, b, 20, name.size)
            }
        }
        b[52] = (s.callProgressSeconds and 0xFF).toByte()
        b[53] = ((s.callProgressSeconds shr 8) and 0xFF).toByte()
        b[54] = heartbeat.toByte()
        val model = ascii(s.phoneModel, 32)
        b[55] = model.size.toByte()
        System.arraycopy(model, 0, b, 56, model.size)
        var sum = 0
        for (i in 0 until 88) sum = (sum + (b[i].toInt() and 0xFF)) and 0xFF
        b[88] = sum.toByte()
        return b
    }

    private val CALL_STATES_WITH_NAME = setOf(CallStateCode.INCOMING, CallStateCode.OUTGOING, CallStateCode.ACTIVE)

    /** Classic 40 bytes / V2 44 bytes: [kind, len, text(32)] (+ epoch seconds BE at 34). */
    fun alert(gen: ProtocolGen, kind: AlertKind, text: String, epochSeconds: Long = System.currentTimeMillis() / 1000): ByteArray {
        val b = ByteArray(if (gen == ProtocolGen.V2) 44 else 40)
        b[0] = kind.code.toByte()
        val t = ascii(text, 32)
        b[1] = t.size.toByte()
        System.arraycopy(t, 0, b, 2, t.size)
        if (gen == ProtocolGen.V2) putIntBE(b, 34, epochSeconds)
        return b
    }

    /** Classic 74 bytes / V2 63 bytes: [1, nameLen, name(32), numLen@34, number(18)@35] (+ time@53). */
    fun missedCall(gen: ProtocolGen, name: String, number: String, epochSeconds: Long = System.currentTimeMillis() / 1000): ByteArray {
        val b = ByteArray(if (gen == ProtocolGen.V2) 63 else 74)
        b[0] = 1
        val unknown = name.isBlank() || name == number
        if (!(gen == ProtocolGen.V2 && unknown)) {
            val n = ascii(name, 32)
            b[1] = n.size.toByte()
            System.arraycopy(n, 0, b, 2, n.size)
        }
        val num = ascii(number, 18)
        b[34] = num.size.toByte()
        System.arraycopy(num, 0, b, 35, num.size)
        if (gen == ProtocolGen.V2) putIntBE(b, 53, epochSeconds)
        return b
    }

    /** 111 bytes: [1, len, title(32), len@34, album(32)@35, len@67, artist(32)@68, pos BE@100, dur BE@102, state@104]. */
    fun music(title: String, album: String, artist: String, positionSec: Int, durationSec: Int, state: PlayState): ByteArray {
        val b = ByteArray(111)
        b[0] = 1
        fun put(s: String, lenAt: Int) {
            val x = ascii(s, 32)
            b[lenAt] = x.size.toByte()
            System.arraycopy(x, 0, b, lenAt + 1, x.size)
        }
        put(title, 1); put(album, 34); put(artist, 67)
        val p = positionSec.coerceIn(0, 0x7FFF)
        val d = durationSec.coerceIn(0, 0x7FFF)
        b[100] = (p shr 8).toByte(); b[101] = p.toByte()
        b[102] = (d shr 8).toByte(); b[103] = d.toByte()
        b[104] = state.code.toByte()
        return b
    }

    private fun putIntBE(b: ByteArray, at: Int, v: Long) {
        val i = (v and 0xFFFFFFFFL).toInt()
        b[at] = (i ushr 24).toByte(); b[at + 1] = (i ushr 16).toByte()
        b[at + 2] = (i ushr 8).toByte(); b[at + 3] = i.toByte()
    }
}

/**
 * Cluster -> phone button state, read from the CONTROL characteristic (com.bajajconnect.ble.Controls).
 * Each button is a counter the cluster bumps on every press; a change means "pressed".
 */
data class ControlFrame(
    val volume: Int,          // b0 bits0-3, 0..10
    val dialSource: Int,      // b0 bits6-7: 0 none, 1 favourite, 2 recent
    val callAccept: Int,      // b1
    val callReject: Int,      // b2
    val callRejectWithSms: Int, // b3
    val takeMeHome: Int,      // b5
    val resumeSong: Int,      // b6
    val pauseSong: Int,       // b7
    val skipNext: Int,        // b8
    val skipPrev: Int,        // b9
    val stopSong: Int,        // b10
    val missedCallGet: Int,   // b11
    val alertGet: Int,        // b12
    val launchMedia: Int,     // b13
    val dialIndex: Int,       // b16
    val dialTxn: Int,         // b17
) {
    companion object {
        fun parse(b: ByteArray): ControlFrame? {
            if (b.size < 20) return null
            fun u(i: Int) = b[i].toInt() and 0xFF
            return ControlFrame(
                volume = u(0) and 0x0F,
                dialSource = (u(0) shr 6) and 3,
                callAccept = b[1].toInt(), callReject = b[2].toInt(), callRejectWithSms = b[3].toInt(),
                takeMeHome = b[5].toInt(), resumeSong = b[6].toInt(), pauseSong = b[7].toInt(),
                skipNext = b[8].toInt(), skipPrev = b[9].toInt(), stopSong = b[10].toInt(),
                missedCallGet = b[11].toInt(), alertGet = b[12].toInt(), launchMedia = b[13].toInt(),
                dialIndex = u(16).coerceAtMost(4), dialTxn = u(17),
            )
        }
    }
}
