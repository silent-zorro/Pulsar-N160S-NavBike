package com.rahulgorai.navbike.protocol

/**
 * Turn-by-turn frame for the Bajaj Pulsar BLE instrument cluster.
 *
 * Layout reverse engineered from Bajaj Ride Connect 1.11.80
 * (com.bajajconnect.utils.TbtNavFrame.buildNavHelperFrame / NavigationHelper.sendNavigationData).
 * Written to characteristic [Cluster.TBT_INFO] (48 bytes, needs MTU >= 51).
 *
 * byte 0    bit0 = navigation active, bits4-6 = step distance unit (1 = m, 0 = km), bit7 = ETA is PM
 * byte 1    turn symbol (see [Turn]); +32 = blinking variant (used when < 100 m from the turn)
 * byte 2-5  step distance: frac lo, frac hi, int lo, int hi  (frac = hundredths of a km)
 * byte 6    ETA minute
 * byte 7    ETA hour (1-12) | roundabout exit (1-7) << 4
 * byte 8-11 remaining distance, same encoding as bytes 2-5
 * byte 12   remaining distance unit (bits0-1) | GPS status << 2 (0 off, 1 active, 2 searching)
 * byte 13   "take me home" ack (always 0 here)
 * byte 14   text length (<= 32)
 * byte 15.. ASCII text [0-9a-zA-Z. ]
 * byte 47   checksum = sum(bytes 0..46) & 0xFF
 */
object TbtFrame {
    const val SIZE = 48
    const val MAX_TEXT = 31

    /** Turn symbols understood by the cluster (com.bajajconnect.enums.PrimaryTurns). */
    enum class Turn(val code: Int) {
        TURN_LEFT(73),
        TURN_RIGHT(74),
        TURN_SLIGHT_LEFT(67),
        TURN_SLIGHT_RIGHT(68),
        TURN_SHARP_LEFT(69),
        TURN_SHARP_RIGHT(70),
        STRAIGHT(71),
        MERGE(86),
        KEEP_LEFT(90),
        KEEP_RIGHT(88),
        RAMP_LEFT(75),
        RAMP_RIGHT(76),
        /** Clockwise roundabout (left-hand traffic, e.g. India). */
        ROUNDABOUT_LEFT(85),
        /** Counter-clockwise roundabout. */
        ROUNDABOUT_RIGHT(78),
        U_TURN_LEFT(79),
        U_TURN_RIGHT(80),
        FORK_LEFT(81),
        FORK_RIGHT(82),
        FERRY(89),
        FERRY_TRAIN(84),
        DESTINATION_REACHED(72),
        WRONG_WAY(66);

        /** False for icons the N160 S cluster doesn't draw (checked on the bike). */
        val supportedOnN160S: Boolean get() = this !in UNSUPPORTED

        /** Blinking variant, only for symbols the official app is known to blink. */
        val blinkCode: Int get() = if (this in BLINKABLE) code + 32 else code
    }

    /** Arrow codes the N160 S cluster leaves blank; never sent during navigation. */
    private val UNSUPPORTED = setOf(Turn.FERRY, Turn.FERRY_TRAIN, Turn.WRONG_WAY)

    private val BLINKABLE = setOf(
        Turn.WRONG_WAY, Turn.TURN_SLIGHT_LEFT, Turn.TURN_SLIGHT_RIGHT, Turn.TURN_SHARP_LEFT,
        Turn.TURN_SHARP_RIGHT, Turn.STRAIGHT, Turn.TURN_LEFT, Turn.TURN_RIGHT, Turn.RAMP_LEFT,
        Turn.RAMP_RIGHT, Turn.ROUNDABOUT_RIGHT, Turn.U_TURN_LEFT, Turn.U_TURN_RIGHT,
        Turn.FORK_LEFT, Turn.FORK_RIGHT, Turn.ROUNDABOUT_LEFT, Turn.KEEP_RIGHT, Turn.FERRY,
        Turn.KEEP_LEFT,
    )

    const val GPS_OFF = 0
    const val GPS_ACTIVE = 1
    const val GPS_SEARCHING = 2

    /** [unit(1=m,0=km), intHi, intLo, fracHi, fracLo] — mirrors NavigationHelper.formatDistance. */
    internal fun encodeDistance(meters: Int): IntArray {
        val m = meters.coerceAtLeast(0).toDouble()
        val unit: Int
        val value: Double
        if (m < 1000.0) {
            value = m.toInt().toDouble(); unit = 1
        } else {
            value = m / 1000.0; unit = 0
        }
        val whole = value.toInt()
        val frac = ((value - whole) * 100.0).toInt()
        return intArrayOf(unit, (whole shr 8) and 0xFF, whole and 0xFF, (frac shr 8) and 0xFF, frac and 0xFF)
    }

    fun sanitizeText(text: String?): String {
        var t = (text ?: "").replace(Regex("[^0-9a-zA-Z.]"), " ").replace(Regex(" {2,}"), " ").trim()
        if (t.length > MAX_TEXT) t = t.substring(0, MAX_TEXT) + "."
        return t
    }

    fun build(
        active: Boolean,
        symbol: Int,
        stepMeters: Int,
        totalMeters: Int,
        etaHour12: Int,
        etaMinute: Int,
        etaIsAm: Boolean,
        roundaboutExit: Int,
        text: String?,
        gpsStatus: Int = GPS_ACTIVE,
        takeMeHomeAck: Int = 0,
    ): ByteArray {
        val step = encodeDistance(stepMeters)
        val total = encodeDistance(totalMeters)
        val b = ByteArray(SIZE)
        b[0] = ((if (active) 1 else 0) or (step[0] shl 4) or ((if (etaIsAm) 0 else 1) shl 7)).toByte()
        b[1] = symbol.toByte()
        b[2] = step[4].toByte()
        b[3] = step[3].toByte()
        b[4] = step[2].toByte()
        b[5] = step[1].toByte()
        b[6] = etaMinute.coerceIn(0, 59).toByte()
        b[7] = ((etaHour12 and 0x0F) or ((roundaboutExit.coerceIn(0, 7)) shl 4)).toByte()
        b[8] = total[4].toByte()
        b[9] = total[3].toByte()
        b[10] = total[2].toByte()
        b[11] = total[1].toByte()
        b[12] = (total[0] or ((gpsStatus and 0x03) shl 2)).toByte()
        b[13] = takeMeHomeAck.toByte()
        val t = sanitizeText(text)
        if (t.isNotEmpty()) {
            val bytes = t.toByteArray(Charsets.US_ASCII)
            b[14] = bytes.size.toByte()
            System.arraycopy(bytes, 0, b, 15, bytes.size)
        }
        var sum = 0
        for (i in 0 until SIZE - 1) sum = (sum + b[i]) and 0xFF
        b[SIZE - 1] = sum.toByte()
        return b
    }

    /** Frame the official app sends when navigation stops (clears the cluster). */
    fun stopFrame(takeMeHomeAck: Int = 0): ByteArray =
        build(false, 0, 0, 0, 0, 0, true, 0, "", takeMeHomeAck = takeMeHomeAck)

    fun toHex(bytes: ByteArray): String = bytes.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
}

/** GATT layout of the Pulsar cluster (com.bajajconnect.variables.GlobalVar). */
object Cluster {
    const val MAIN_SERVICE = "0010676e-6972-6565-6e69-676e4543544f"
    const val TBT_INFO = "0110676e-6972-6565-6e69-676e4543544f"
    const val GENERAL = "0210676e-6972-6565-6e69-676e4543544f"
    const val MISSED_CALL = "0310676e-6972-6565-6e69-676e4543544f"
    const val ALERTS_INFO = "0410676e-6972-6565-6e69-676e4543544f"
    const val MEDIA_INFO = "0610676e-6972-6565-6e69-676e4543544f"
    const val CONTROL = "0a10676e-6972-6565-6e69-676e4543544f"
    const val DEVICE_NAME_PREFIX = "PULSAR"
}
