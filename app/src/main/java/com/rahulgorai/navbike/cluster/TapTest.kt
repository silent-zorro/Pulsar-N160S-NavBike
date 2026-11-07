package com.rahulgorai.navbike.cluster

import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.protocol.CallStateCode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Bench test for the ○ button: holds the cluster in its incoming-call display ("TAP TEST") and
 * records every press the phone receives, with the gap since the previous one — without
 * running any ○ action. Pair it with a Bluetooth HCI capture to see whether a missing tap was
 * never sent by the cluster or was missed by the app.
 */
object TapTest {
    data class Press(val time: String, val kind: String, val gapMs: Long?)

    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active.asStateFlow()
    private val _presses = MutableStateFlow<List<Press>>(emptyList())
    val presses: StateFlow<List<Press>> = _presses.asStateFlow()

    private var lastAt = 0L
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    const val TEXT = "TAP TEST"

    val isActive get() = _active.value

    fun start() {
        _presses.value = emptyList()
        lastAt = 0L
        _active.value = true
        AppState.log("Tap test start")
        // Long-lived one-off message keeps the incoming display (and ○) up for the test.
        ClusterMessages.show(TEXT, CallStateCode.INCOMING, 30 * 60)
    }

    fun stop() {
        if (!_active.value) return
        _active.value = false
        ClusterMessages.clear()
        AppState.log("Tap test stop: ${_presses.value.size} presses")
    }

    fun record(kind: String) {
        val now = System.currentTimeMillis()
        val gap = if (lastAt == 0L) null else now - lastAt
        lastAt = now
        val p = Press(fmt.format(Date(now)), kind, gap)
        _presses.value = listOf(p) + _presses.value
        AppState.log("Tap test: $kind${gap?.let { " (+${it} ms)" } ?: ""}")

    }
}
