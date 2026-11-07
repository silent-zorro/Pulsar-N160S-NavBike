package com.rahulgorai.navbike

import android.util.Log
import com.rahulgorai.navbike.maps.NavState
import com.rahulgorai.navbike.protocol.CallStateCode
import com.rahulgorai.navbike.protocol.PlayState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LinkState { IDLE, NO_PERMISSION, BLUETOOTH_OFF, NO_BIKE, CONNECTING, DISCOVERING, READY }

/** Custom text shown in the cluster's caller-name area by borrowing a call state. */
data class ClusterMessage(val text: String, val style: CallStateCode, val until: Long)

data class NowPlaying(val title: String, val artist: String, val app: String, val state: PlayState)

data class LiveState(
    val link: LinkState = LinkState.IDLE,
    val nav: NavState? = null,
    val music: NowPlaying? = null,
    val call: CallStateCode = CallStateCode.NONE,
    val caller: String = "",
    val lastAlert: String = "",
    val alertCount: Int = 0,
    val missedCalls: Int = 0,
    val speedKmh: Int? = null,
    val lastButton: String = "",
    /** null = not known yet; false = the cluster's button channel returns no data (N160 S). */
    val buttonsSupported: Boolean? = null,
    val message: ClusterMessage? = null,
)

/**
 * Fast-changing diagnostics (frame counters, raw button bytes...). Kept apart from [LiveState]
 * so their sub-second ticks only redraw the Test tab, not every screen that shows ride state.
 */
data class DiagState(
    val lastTbtFrame: ByteArray? = null,
    val framesSent: Long = 0,
    val mtu: Int = 23,
    val rawMaps: String = "",
    /** Raw CONTROL bytes as last read from the cluster, for diagnosing button handling. */
    val controlHex: String = "",
    val controlReads: Long = 0,
    val channels: String = "",
    /** Notifications from channels Ride Connect never uses (0710 / 0810), for exploration. */
    val extraNotify: String = "",
    /** GATT services and Device Information strings read from the cluster (read-only). */
    val deviceInfo: String = "",
)

/** Process-wide live state shared by the listener, the BLE link and the UI. */
object AppState {
    private val _live = MutableStateFlow(LiveState())
    val live: StateFlow<LiveState> = _live.asStateFlow()
    val now: LiveState get() = _live.value

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log.asStateFlow()
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun set(block: (LiveState) -> LiveState) = _live.update(block)

    private val _diag = MutableStateFlow(DiagState())
    val diag: StateFlow<DiagState> = _diag.asStateFlow()
    val diagNow: DiagState get() = _diag.value
    fun setDiag(block: (DiagState) -> DiagState) = _diag.update(block)

    fun log(msg: String) {
        // Log.w, not Log.i: HyperOS drops info-level lines from third-party apps.
        Log.w("NavBike", msg)
        val line = "${fmt.format(Date())}  $msg"
        _log.update { (listOf(line) + it).take(80) }
        logFile?.let { f -> fileWriter.execute { appendLine(f, "${dayFmt.format(Date())}  $msg") } }
    }

    // ---- Persistent log: survives the ride even after logcat's ring buffer has rolled over.
    private var logFile: java.io.File? = null
    private val fileWriter = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val dayFmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
    private const val MAX_LOG_BYTES = 1_000_000L

    fun initLogFile(context: android.content.Context) {
        logFile = java.io.File(context.filesDir, "navbike.log")
    }

    /** The log file (current part) — for sharing from the Test tab. */
    fun logFile(): java.io.File? = logFile

    private fun appendLine(f: java.io.File, line: String) {
        try {
            if (f.length() > MAX_LOG_BYTES) {
                val old = java.io.File(f.parentFile, "navbike.log.1")
                old.delete(); f.renameTo(old)
            }
            f.appendText(line + "\n")
        } catch (_: Exception) {}
    }
}
