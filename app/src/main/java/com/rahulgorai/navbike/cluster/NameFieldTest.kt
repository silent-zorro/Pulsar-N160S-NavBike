package com.rahulgorai.navbike.cluster

import android.os.Handler
import android.os.Looper
import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.protocol.CallStateCode
import com.rahulgorai.navbike.protocol.ClusterFrames
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Bench test for the cluster's caller-name area: shows texts of growing length, each long
 * enough to read, so the rider can report exactly what the cluster draws for each. Answers
 * "how many characters fit" and "is the first one dropped, or is it the end that shows".
 */
object NameFieldTest {
    val SAMPLES = listOf("AB", "ABC", "ABCD", "ABCDE", "ABCDEF", "ABCDEFGH", "ABCDEFGHIJKL", "RAHUL")
    const val STEP_SECONDS = 7

    private val main = Handler(Looper.getMainLooper())
    private val _current = MutableStateFlow<String?>(null)
    /** "3/8 · ABCD" while running, else null. */
    val current: StateFlow<String?> = _current.asStateFlow()

    /** Padding candidates, shown in front of "RAHUL": label to the bytes sent. */
    val PADS: List<Pair<String, ByteArray>> = listOf(
        "none" to byteArrayOf(),
        "space" to byteArrayOf(0x20),
        "two spaces" to byteArrayOf(0x20, 0x20),
        "." to byteArrayOf(0x2E),
        "-" to byteArrayOf(0x2D),
        "_" to byteArrayOf(0x5F),
        "*" to byteArrayOf(0x2A),
        "0" to byteArrayOf(0x30),
        "byte 0x01" to byteArrayOf(0x01),
        "byte 0x7F" to byteArrayOf(0x7F),
        "byte 0xA0" to byteArrayOf(0xA0.toByte()),
    )

    private var restorePad = byteArrayOf(0x20)

    /** Shows RAHUL once per padding candidate so the rider can say which shows all 5 letters. */
    fun startPadTest() {
        stop()
        restorePad = ClusterFrames.padBytes
        ClusterFrames.padName = true
        AppState.log("Pad test start")
        padStep(0)
    }

    private fun padStep(i: Int) {
        if (i >= PADS.size) {
            ClusterFrames.padBytes = restorePad
            _current.value = null
            ClusterMessages.clear()
            AppState.log("Pad test done")
            return
        }
        val (label, bytes) = PADS[i]
        ClusterFrames.padBytes = bytes
        _current.value = "${i + 1}/${PADS.size} · pad $label + RAHUL"
        AppState.log("Pad test ${i + 1}/${PADS.size}: $label")
        ClusterMessages.show("RAHUL", CallStateCode.INCOMING, STEP_SECONDS + 2)
        // Same text each time, so force the cluster to drop and re-read the name.
        DisplayDriver.rearm("pad test")
        main.postDelayed({ padStep(i + 1) }, STEP_SECONDS * 1000L)
    }

    fun start(pad: Boolean) {
        stop()
        ClusterFrames.padName = pad
        AppState.log("Name test start (leading space ${if (pad) "on" else "off"})")
        step(0)
    }

    fun stop() {
        main.removeCallbacksAndMessages(null)
        if (_current.value?.contains("pad ") == true) ClusterFrames.padBytes = restorePad
        if (_current.value != null) ClusterMessages.clear()
        _current.value = null
    }

    private fun step(i: Int) {
        if (i >= SAMPLES.size) {
            _current.value = null
            ClusterMessages.clear()
            AppState.log("Name test done")
            return
        }
        val text = SAMPLES[i]
        _current.value = "${i + 1}/${SAMPLES.size} · $text"
        AppState.log("Name test ${i + 1}/${SAMPLES.size}: '$text'")
        ClusterMessages.show(text, CallStateCode.INCOMING, STEP_SECONDS + 2)
        main.postDelayed({ step(i + 1) }, STEP_SECONDS * 1000L)
    }
}
