package com.rahulgorai.navbike.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.LinkState
import com.rahulgorai.navbike.cluster.ControlRouter
import com.rahulgorai.navbike.data.Settings
import com.rahulgorai.navbike.maps.NavEngine
import com.rahulgorai.navbike.maps.NavState
import com.rahulgorai.navbike.phone.PhoneStatusReader
import com.rahulgorai.navbike.protocol.AlertKind
import com.rahulgorai.navbike.protocol.Cluster
import com.rahulgorai.navbike.protocol.ClusterFrames
import com.rahulgorai.navbike.protocol.ControlFrame
import com.rahulgorai.navbike.protocol.TbtFrame
import java.util.ArrayDeque
import java.util.UUID

/**
 * Owns the GATT connection to the Pulsar cluster.
 *
 * NAV_ONLY: connects while navigating and writes turn-by-turn frames only. Android shares one
 * BLE link between GATT clients, so Ride Connect can stay connected for everything else.
 *
 * FULL: stays connected and does what Ride Connect does — a 1 s status heartbeat, polling the
 * cluster's buttons every 700 ms, alerts, missed calls and music — plus turn-by-turn.
 *
 * GATT allows one outstanding operation, so everything goes through [queue]. Writes to the
 * same characteristic coalesce: only the newest heartbeat or turn frame is worth sending.
 */
@SuppressLint("MissingPermission")
object ClusterLink {
    private const val TBT_INTERVAL_MS = 800L
    private const val HEARTBEAT_MS = 1000L
    private const val CONTROL_POLL_MS = 700L
    private const val FAST_POLL_MS = 150L
    private const val OP_TIMEOUT_MS = 2500L
    private const val MTU_FALLBACK_MS = 2500L
    private const val NAV_ONLY_IDLE_MS = 90_000L
    private const val STALE_NAV_MS = 120_000L

    private val SERVICE = UUID.fromString(Cluster.MAIN_SERVICE)
    private val CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    val TBT: UUID = UUID.fromString(Cluster.TBT_INFO)
    val GENERAL: UUID = UUID.fromString(Cluster.GENERAL)
    val ALERTS: UUID = UUID.fromString(Cluster.ALERTS_INFO)
    val MISSED: UUID = UUID.fromString(Cluster.MISSED_CALL)
    val MEDIA: UUID = UUID.fromString(Cluster.MEDIA_INFO)
    val CONTROL: UUID = UUID.fromString(Cluster.CONTROL)
    private val DEVICE_INFO = UUID.fromString("0000180a-0000-1000-8000-00805f9b34fb")
    private fun sig(short: String) = UUID.fromString("0000$short-0000-1000-8000-00805f9b34fb")
    /** Standard Device Information characteristics; serial number deliberately left out. */
    private val DEVICE_INFO_FIELDS = mapOf(
        sig("2a29") to "Manufacturer", sig("2a24") to "Model", sig("2a27") to "Hardware",
        sig("2a26") to "Firmware", sig("2a28") to "Software",
    )

    private lateinit var appContext: Context
    private val thread = HandlerThread("ClusterLink").apply { start() }
    val handler = Handler(thread.looper)

    val nav = NavEngine()
    private var gatt: BluetoothGatt? = null
    private val chars = HashMap<UUID, BluetoothGattCharacteristic>()
    private var ready = false

    private sealed class Op {
        data class Write(val uuid: UUID, val data: ByteArray, val coalesce: Boolean) : Op()
        data class Read(val uuid: UUID) : Op()
        data class Notify(val uuid: UUID) : Op()
    }
    private val queue = ArrayDeque<Op>()
    private var inFlight: Op? = null

    private var navActive = false
    private var stopFramesLeft = 0
    private var testFrame: ByteArray? = null
    private var testUntil = 0L

    fun init(context: Context) {
        if (!::appContext.isInitialized) appContext = context.applicationContext
    }

    // ------------------------------------------------------------------ public API

    /** Called by the ride service / settings changes: connect now if FULL mode wants a link. */
    fun start() = handler.post { if (Settings.now.full) ensureConnected() }

    fun onNavUpdate(n: NavState) = handler.post {
        if (!navActive) AppState.log("Navigation started: ${n.instruction}")
        navActive = true
        nav.update(n)
        com.rahulgorai.navbike.cluster.LaneAlerts.onNav(n)
        stopFramesLeft = 0
        handler.removeCallbacks(navOnlyIdle)
        ensureConnected()
        sendTbtNow()
        restart(tbtTicker, TBT_INTERVAL_MS)
    }

    fun onNavEnded() = handler.post {
        if (!navActive) return@post
        AppState.log("Navigation ended — clearing cluster")
        navActive = false
        com.rahulgorai.navbike.cluster.LaneAlerts.onNavEnded()
        com.rahulgorai.navbike.cluster.StandingMessage.restart()
        nav.clear()
        stopFramesLeft = 3
        restart(tbtTicker, TBT_INTERVAL_MS)
        if (!Settings.now.full) { handler.removeCallbacks(navOnlyIdle); handler.postDelayed(navOnlyIdle, NAV_ONLY_IDLE_MS) }
    }

    /** Shows a fixed turn frame for a few seconds so the cluster can be checked. */
    fun sendTest(frame: ByteArray, seconds: Int = 8) = handler.post {
        testFrame = frame
        testUntil = System.currentTimeMillis() + seconds * 1000L
        ensureConnected()
        if (ready) write(TBT, frame, true)
        restart(tbtTicker, TBT_INTERVAL_MS)
        if (!Settings.now.full) { handler.removeCallbacks(navOnlyIdle); handler.postDelayed(navOnlyIdle, NAV_ONLY_IDLE_MS) }
    }

    fun sendAlert(kind: AlertKind, text: String) = handler.post {
        if (ready && Settings.now.full) write(ALERTS, ClusterFrames.alert(Settings.now.protocol, kind, text), false)
    }

    fun sendMissedCall(name: String, number: String) = handler.post {
        if (ready && Settings.now.full) write(MISSED, ClusterFrames.missedCall(Settings.now.protocol, name, number), false)
    }

    fun sendMusic(frame: ByteArray) = handler.post {
        if (ready && Settings.now.full) write(MEDIA, frame, true)
    }

    /** Push the status heartbeat immediately (call state changed, a button was acked...). */
    fun pushGeneral() = handler.post { if (ready && Settings.now.full) sendGeneral() }

    fun connect() = handler.post { ensureConnected() }

    fun disconnect() = handler.post { closeGatt("user request"); setLink(LinkState.IDLE) }

    /** Re-apply mode/bike changes. */
    fun reconfigure() = handler.post {
        closeGatt("settings changed")
        setLink(LinkState.IDLE)
        if (Settings.now.full || navActive) ensureConnected()
    }

    val isReady get() = ready

    // ------------------------------------------------------------------ periodic work

    private fun restart(r: Runnable, delay: Long) { handler.removeCallbacks(r); handler.postDelayed(r, delay) }

    private val navOnlyIdle = Runnable {
        if (!Settings.now.full && !navActive && System.currentTimeMillis() > testUntil) closeGatt("idle")
    }

    private fun sendTbtNow(): Boolean {
        val now = System.currentTimeMillis()
        val ack = ControlRouter.acks.takeMeHome
        val frame: ByteArray = when {
            testFrame != null && now < testUntil -> testFrame!!
            stopFramesLeft > 0 -> { stopFramesLeft--; TbtFrame.stopFrame(ack) }
            navActive -> {
                val n = nav.current ?: return false
                if (now - n.receivedAt > STALE_NAV_MS) {
                    AppState.log("No Maps update for 2 min — treating as ended")
                    navActive = false; nav.clear(); stopFramesLeft = 2
                    TbtFrame.stopFrame(ack)
                } else {
                    val out = nav.frame(Settings.now, ack, AppState.now.speedKmh, now) ?: return false
                    out.frame
                }
            }
            else -> return false
        }
        if (testFrame != null && now >= testUntil) {
            testFrame = null
            if (!navActive) stopFramesLeft = maxOf(stopFramesLeft, 2)
        }
        AppState.setDiag { it.copy(lastTbtFrame = frame) }
        if (ready) write(TBT, frame, true)
        return true
    }

    private val tbtTicker = object : Runnable {
        override fun run() {
            if (!sendTbtNow()) return
            if (!ready) ensureConnected()
            handler.postDelayed(this, TBT_INTERVAL_MS)
        }
    }

    private val heartbeat = object : Runnable {
        override fun run() {
            if (!ready || !Settings.now.full) return
            sendGeneral()
            handler.postDelayed(this, HEARTBEAT_MS)
        }
    }

    private val controlPoll = object : Runnable {
        override fun run() {
            if (!ready || !Settings.now.full) return
            if (chars.containsKey(CONTROL) && queue.none { it is Op.Read } && inFlight !is Op.Read) enqueue(Op.Read(CONTROL))
            // ○ flips a byte per press, so while it can arrive, read fast: two presses inside one
            // read interval would flip it back and vanish. Otherwise an occasional re-check.
            val oActive = AppState.now.call != com.rahulgorai.navbike.protocol.CallStateCode.NONE ||
                com.rahulgorai.navbike.cluster.OButton.active ||
                com.rahulgorai.navbike.cluster.StandingMessage.visible() ||
                com.rahulgorai.navbike.cluster.TapTest.isActive ||
                com.rahulgorai.navbike.cluster.NavBottomText.active() ||
                (AppState.now.message?.let { it.until > System.currentTimeMillis() } ?: false)
            handler.postDelayed(this, when {
                oActive -> FAST_POLL_MS
                AppState.now.buttonsSupported == false -> 10_000L
                else -> CONTROL_POLL_MS
            })
        }
    }

    private fun sendGeneral() {
        val s = Settings.now
        write(GENERAL, ClusterFrames.general(s.protocol, PhoneStatusReader.read(appContext), ControlRouter.acks), true)
    }

    // ------------------------------------------------------------------ connection

    private fun hasPermission(): Boolean =
        Build.VERSION.SDK_INT < 31 ||
            appContext.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    fun findBike(): BluetoothDevice? {
        val adapter = appContext.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        if (!adapter.isEnabled) return null
        val saved = Settings.now.bikeAddress
        val bonded = adapter.bondedDevices.orEmpty()
        bonded.firstOrNull { it.address.equals(saved, true) }?.let { return it }
        val auto = bonded.firstOrNull { (it.name ?: "").uppercase().startsWith(Cluster.DEVICE_NAME_PREFIX) }
        if (auto != null) {
            Settings.update { it.copy(bikeAddress = auto.address, bikeName = auto.name ?: "") }
            AppState.log("Auto-selected bike ${auto.name}")
        }
        return auto
    }

    private fun ensureConnected() {
        if (gatt != null) return
        if (!hasPermission()) { setLink(LinkState.NO_PERMISSION); return }
        val adapter = appContext.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) { setLink(LinkState.BLUETOOTH_OFF); return }
        val device = findBike()
        if (device == null) { setLink(LinkState.NO_BIKE); return }
        AppState.log("Connecting to ${device.name ?: device.address}…")
        setLink(LinkState.CONNECTING)
        // autoConnect=true: the stack keeps trying in the background, so the link comes back
        // by itself whenever the ignition is switched on.
        gatt = device.connectGatt(appContext, true, callback, BluetoothDevice.TRANSPORT_LE)
    }

    private fun closeGatt(reason: String) {
        handler.removeCallbacks(tbtTicker); handler.removeCallbacks(heartbeat); handler.removeCallbacks(controlPoll)
        gatt?.let {
            AppState.log("Disconnecting ($reason)")
            try { it.disconnect(); it.close() } catch (_: Exception) {}
        }
        gatt = null
        chars.clear()
        queue.clear(); inFlight = null; ready = false
    }

    private fun setLink(s: LinkState) {
        if (AppState.now.link != s) AppState.set { it.copy(link = s) }
    }

    // ------------------------------------------------------------------ GATT op queue

    private fun write(uuid: UUID, data: ByteArray, coalesce: Boolean) {
        if (!chars.containsKey(uuid)) return
        if (coalesce) {
            val it = queue.iterator()
            while (it.hasNext()) { val o = it.next(); if (o is Op.Write && o.uuid == uuid) it.remove() }
        }
        enqueue(Op.Write(uuid, data, coalesce))
    }

    private fun enqueue(op: Op) {
        if (queue.size > 40) queue.pollFirst()
        queue.addLast(op)
        pump()
    }

    private val opTimeout = Runnable {
        AppState.log("GATT op timed out: ${inFlight?.javaClass?.simpleName}")
        inFlight = null
        pump()
    }

    @Suppress("DEPRECATION")
    private fun pump() {
        if (inFlight != null) return
        val g = gatt ?: return
        val op = queue.pollFirst() ?: return
        val ok = when (op) {
            is Op.Write -> {
                val c = chars[op.uuid] ?: return pump()
                val type = if ((c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 ||
                    (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) == 0
                ) BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                val r = if (Build.VERSION.SDK_INT >= 33) {
                    g.writeCharacteristic(c, op.data, type) == BluetoothGatt.GATT_SUCCESS
                } else { c.writeType = type; c.value = op.data; g.writeCharacteristic(c) }
                if (r && op.uuid == TBT) AppState.setDiag { it.copy(framesSent = it.framesSent + 1) }
                if (r && type == BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) { handler.post { pump() }; return }
                r
            }
            is Op.Read -> chars[op.uuid]?.let { g.readCharacteristic(it) } ?: false
            is Op.Notify -> {
                val c = chars[op.uuid]
                val d = c?.getDescriptor(CCCD)
                if (c == null || d == null) false else {
                    g.setCharacteristicNotification(c, true)
                    val v = if ((c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0)
                        BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                    if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(d, v) == BluetoothGatt.GATT_SUCCESS
                    else { d.value = v; g.writeDescriptor(d) }
                }
            }
        }
        if (!ok) { handler.post { pump() }; return }
        inFlight = op
        handler.postDelayed(opTimeout, OP_TIMEOUT_MS)
    }

    private fun opDone() {
        handler.removeCallbacks(opTimeout)
        inFlight = null
        pump()
    }

    private val markReady = Runnable {
        if (ready || gatt == null || !chars.containsKey(TBT)) return@Runnable
        ready = true
        AppState.log("Cluster ready (MTU ${AppState.diagNow.mtu}, ${if (Settings.now.full) "full" else "nav-only"} mode)")
        setLink(LinkState.READY)
        com.rahulgorai.navbike.cluster.DisplayDriver.onConnected()
        com.rahulgorai.navbike.cluster.StandingMessage.restart()
        if (Settings.now.full) {
            ControlRouter.onConnected()
            if (chars.containsKey(CONTROL)) enqueue(Op.Notify(CONTROL))
            // Channels Ride Connect never touches. Listen only (no writes) and log whatever
            // arrives — on the N160 S the regular button channel is empty, so presses may be here.
            for ((uuid, c) in chars) {
                val notify = c.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
                if (notify && uuid != CONTROL) enqueue(Op.Notify(uuid))
            }
            DEVICE_INFO_FIELDS.keys.filter { chars.containsKey(it) }.forEach { enqueue(Op.Read(it)) }
            sendGeneral()
            restart(heartbeat, HEARTBEAT_MS)
            restart(controlPoll, CONTROL_POLL_MS)
            com.rahulgorai.navbike.phone.MediaMonitor.repush()
        }
        if (navActive || testFrame != null || stopFramesLeft > 0) { sendTbtNow(); restart(tbtTicker, TBT_INTERVAL_MS) }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            handler.post {
                if (g != gatt) return@post
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    AppState.log("Connected, discovering services")
                    setLink(LinkState.DISCOVERING)
                    handler.postDelayed({ gatt?.discoverServices() }, 300)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    if (ready) AppState.log("Link lost (status $status) — reconnects when the bike is in range")
                    ready = false
                    chars.clear(); queue.clear(); inFlight = null
                    handler.removeCallbacks(opTimeout)
                    setLink(LinkState.CONNECTING)
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            handler.post {
                if (g != gatt) return@post
                val svc = g.getService(SERVICE)
                if (svc == null) {
                    AppState.log("Cluster service not found (status $status). Is this the Pulsar cluster?")
                    return@post
                }
                chars.clear()
                for (c in svc.characteristics) chars[c.uuid] = c
                val desc = svc.characteristics.joinToString(" ") { c ->
                    val p = c.properties
                    c.uuid.toString().take(4) + ":" + buildString {
                        if (p and BluetoothGattCharacteristic.PROPERTY_READ != 0) append("R")
                        if (p and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) append("W")
                        if (p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) append("w")
                        if (p and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) append("N")
                        if (p and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0) append("I")
                    }
                }
                AppState.setDiag { it.copy(channels = desc) }
                AppState.log("Channels: $desc")
                // Research only: list every service the cluster exposes, and pick up the
                // standard Device Information strings (model, firmware) for read-only reads.
                val services = g.services.joinToString(" ") { it.uuid.toString().take(8) }
                AppState.log("Services: $services")
                AppState.setDiag { it.copy(deviceInfo = "services: $services") }
                g.getService(DEVICE_INFO)?.characteristics?.forEach { c ->
                    if (c.uuid in DEVICE_INFO_FIELDS && c.properties and BluetoothGattCharacteristic.PROPERTY_READ != 0) chars[c.uuid] = c
                }
                AppState.log("Found ${chars.size} cluster channels, requesting MTU 256")
                g.requestMtu(256)
                handler.postDelayed(markReady, MTU_FALLBACK_MS)
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            handler.post {
                if (g != gatt) return@post
                AppState.setDiag { it.copy(mtu = mtu) }
                handler.removeCallbacks(markReady)
                markReady.run()
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            handler.post {
                if (g != gatt) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) AppState.log("Write to ${c.uuid.toString().take(4)} failed, status $status")
                opDone()
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            handler.post { if (g == gatt) opDone() }
        }

        @Deprecated("Deprecated in Java")
        @Suppress("DEPRECATION")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            val v = c.value?.copyOf()
            handler.post { if (g == gatt) { onRead(c.uuid, v, status); opDone() } }
        }

        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            handler.post { if (g == gatt) { onRead(c.uuid, value, status); opDone() } }
        }

        @Deprecated("Deprecated in Java")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            val v = c.value?.copyOf()
            handler.post { if (g == gatt) onRead(c.uuid, v, BluetoothGatt.GATT_SUCCESS) }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            handler.post { if (g == gatt) onRead(c.uuid, value, BluetoothGatt.GATT_SUCCESS) }
        }
    }

    private var readFailures = 0
    private var emptyReads = 0

    private fun onRead(uuid: UUID, value: ByteArray?, status: Int) {
        if (status != BluetoothGatt.GATT_SUCCESS || value == null) {
            if (uuid == CONTROL && readFailures++ % 20 == 0) AppState.log("Button channel read failed, status $status")
            return
        }
        DEVICE_INFO_FIELDS[uuid]?.let { label ->
            val text = String(value, Charsets.US_ASCII).trim { it <= ' ' }
            AppState.log("Device info $label: $text")
            AppState.setDiag { it.copy(deviceInfo = it.deviceInfo + "\n$label: $text") }
            return
        }
        if (uuid != CONTROL) {
            val tag = uuid.toString().take(4)
            val line = "$tag (${value.size} B): ${TbtFrame.toHex(value)}"
            AppState.log("Notify $line")
            AppState.setDiag { it.copy(extraNotify = (line + "\n" + it.extraNotify).take(1200)) }
            return
        }
        if (value.isEmpty()) {
            // Verified with an HCI capture: the N160 S cluster answers every read of this
            // channel with zero bytes, to Ride Connect too. Its handlebar buttons only drive
            // the cluster's own menus and never reach the phone.
            emptyReads++
            if (emptyReads == 8 && AppState.now.buttonsSupported != false) {
                AppState.log("Button channel empty — normal for N160 S until a call is on screen")
                AppState.set { it.copy(buttonsSupported = false) }
            }
            AppState.setDiag { it.copy(controlReads = it.controlReads + 1, controlHex = "(empty)") }
            return
        }
        emptyReads = 0
        val wasEmpty = AppState.now.buttonsSupported == false
        if (wasEmpty) ControlRouter.onConnected()  // fresh baseline; see ControlRouter's call-state branch
        if (AppState.now.buttonsSupported != true) AppState.set { it.copy(buttonsSupported = true) }
        val hex = TbtFrame.toHex(value)
        if (hex != AppState.diagNow.controlHex) AppState.log("Buttons raw (${value.size} B): $hex")
        AppState.setDiag { it.copy(controlHex = hex, controlReads = it.controlReads + 1) }
        if (!Settings.now.full) return
        val f = ControlFrame.parse(value)
        if (f == null) AppState.log("Button frame too short (${value.size} B) — not parsed")
        else ControlRouter.onControl(f, afterEmpty = wasEmpty)
    }
}
