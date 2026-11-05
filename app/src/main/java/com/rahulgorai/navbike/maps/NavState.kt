package com.rahulgorai.navbike.maps

import com.rahulgorai.navbike.protocol.TbtFrame

/** One snapshot of Google Maps turn-by-turn guidance, normalised for the cluster. */
data class NavState(
    val instruction: String,
    val clusterText: String,
    val turn: TbtFrame.Turn,
    val roundaboutExit: Int,
    val stepMeters: Int,
    val totalMeters: Int,
    val etaHour12: Int,
    val etaMinute: Int,
    val etaIsAm: Boolean,
    val gpsStatus: Int,
    val road: String = "",
    val turnConfident: Boolean = true,
    /** Where the turn came from: "text", "icon" (learned arrow) or "text+icon". */
    val turnSource: String = "text",
    val receivedAt: Long = System.currentTimeMillis(),
) {
    fun symbolCode(blink: Boolean, step: Int = stepMeters): Int {
        val near = step in 0 until BLINK_UNDER_METERS && turn != TbtFrame.Turn.STRAIGHT
        return if (blink && near) turn.blinkCode else turn.code
    }

    fun toFrame(blink: Boolean, step: Int = stepMeters, total: Int = totalMeters, text: String = clusterText, ack: Int = 0): ByteArray =
        TbtFrame.build(
            active = true,
            symbol = symbolCode(blink, step),
            stepMeters = step,
            totalMeters = total,
            etaHour12 = etaHour12,
            etaMinute = etaMinute,
            etaIsAm = etaIsAm,
            roundaboutExit = roundaboutExit,
            text = text,
            gpsStatus = gpsStatus,
            takeMeHomeAck = ack,
        )

    companion object {
        const val BLINK_UNDER_METERS = 100
    }
}
