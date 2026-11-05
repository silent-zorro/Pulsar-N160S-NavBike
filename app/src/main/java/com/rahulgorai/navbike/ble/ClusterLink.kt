package com.rahulgorai.navbike.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.Prefs
import com.rahulgorai.navbike.maps.NavState
import com.rahulgorai.navbike.protocol.Cluster
import com.rahulgorai.navbike.protocol.TbtFrame
import java.util.UUID

/**
 * Owns the GATT connection to the Pulsar cluster and streams TBT frames to it.
 *
 * Android multiplexes several GATT clients over one BLE link, so this works whether or not
 * Bajaj Ride Connect is also connected (it keeps handling calls/music; we only write TBT).
 */
@SuppressLint("MissingPermission")
object ClusterLink {
    enum class State { IDLE, NO_PERMISSION, NO_BIKE, CONNECTING, DISCOVERING, READY, DISCONNECTED }

    private const val FRAME_INTERVAL_MS = 800L
    private const val MTU_FALLBACK_MS = 2500L
    private const val IDLE_DISCONNECT_MS = 90_000L
    private const val STALE_NAV_MS = 120_000L

    private val SERVICE_UUID = UUID.fromString(Cluster.MAIN_SERVICE)
    private val TBT_UUID = UUID.fromString(Cluster.TBT_INFO)

    private lateinit var appContext: Context
    private val thread = HandlerThread("ClusterLink").apply { start() }
    private val handler = Handler(thread.looper)

    @Volatile var state: State = State.IDLE
        private set
    private var gatt: BluetoothGatt? = null
    private var tbtChar: BluetoothGattCharacteristic? = null
    private var writeInFlight = false
    private var pendingFrame: ByteArray? = null
    private var currentNav: NavState? = null
    private var stopFramesLeft = 0
    private var testFrame: ByteArray? = null
    private var testUntil = 0L

    fun init(context: Context) {
        if (!::appContext.isInitialized) appContext = context.applicationContext
    }

    // ---- public API (thread-safe; everything hops onto the link thread) ----

    fun onNavUpdate(nav: NavState) = handler.post {
        val wasIdle = currentNav == null
        currentNav = nav
        stopFramesLeft = 0
        handler.removeCallbacks(idleDisconnect)
        if (wasIdle) AppState.log("Navigation started: ${nav.instruction}")
        ensureConnected()
        if (state == State.READY) send(nav.toFrame(Prefs.blink(appContext)))
        scheduleTicker()
    }

    fun onNavEnded() = handler.post {
        if (currentNav == null) return@post
        AppState.log("Navigation ended — clearing cluster")
        currentNav = null
        stopFramesLeft = 3
        scheduleTicker()
        handler.removeCallbacks(idleDisconnect)
        handler.postDelayed(idleDisconnect, IDLE_DISCONNECT_MS)
    }

    /** Sends a fixed frame for a few seconds so it can be checked on the cluster. */
    fun sendTest(frame: ByteArray, seconds: Int = 8) = handler.post {
        testFrame = frame
        testUntil = System.currentTimeMillis() + seconds * 1000L
        handler.removeCallbacks(idleDisconnect)
        ensureConnected()
        if (state == State.READY) send(frame)
        scheduleTicker()
        handler.postDelayed(idleDisconnect, IDLE_DISCONNECT_MS)
    }

    fun connect() = handler.post { ensureConnected() }

    fun disconnect() = handler.post { closeGatt("user request"); setState(State.IDLE) }

    // ---- internals ----

    private val idleDisconnect = Runnable {
        if (currentNav == null && System.currentTimeMillis() > testUntil) closeGatt("idle")
    }

    private val ticker = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val nav = currentNav
            val frame: ByteArray? = when {
                testFrame != null && now < testUntil -> testFrame
                stopFramesLeft > 0 -> { stopFramesLeft--; TbtFrame.stopFrame() }
                nav != null && now - nav.receivedAt > STALE_NAV_MS -> {
                    AppState.log("No Maps update for 2 min — treating as ended")
                    currentNav = null; stopFramesLeft = 2; TbtFrame.stopFrame()
                }
                nav != null -> nav.toFrame(Prefs.blink(appContext))
                else -> null
            }
            if (testFrame != null && now >= testUntil) {
                testFrame = null
                if (currentNav == null) stopFramesLeft = maxOf(stopFramesLeft, 2)
            }
            if (frame == null) return
            if (state == State.READY) send(frame) else ensureConnected()
            handler.postDelayed(this, FRAME_INTERVAL_MS)
        }
    }

    private fun scheduleTicker() {
        handler.removeCallbacks(ticker)
        handler.postDelayed(ticker, FRAME_INTERVAL_MS)
    }

    private fun hasPermission(): Boolean =
        Build.VERSION.SDK_INT < 31 ||
            appContext.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun findBike(): BluetoothDevice? {
        val adapter = appContext.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        if (!adapter.isEnabled) return null
        val saved = Prefs.bikeAddress(appContext)
        val bonded = adapter.bondedDevices.orEmpty()
        bonded.firstOrNull { it.address.equals(saved, true) }?.let { return it }
        val auto = bonded.firstOrNull { (it.name ?: "").uppercase().startsWith(Cluster.DEVICE_NAME_PREFIX) }
        if (auto != null) {
            Prefs.setBike(appContext, auto.address, auto.name ?: "")
            AppState.log("Auto-selected bike ${auto.name}")
        }
        return auto
    }

    private fun ensureConnected() {
        if (gatt != null) return
        if (!hasPermission()) { setState(State.NO_PERMISSION); return }
        val device = findBike()
        if (device == null) { setState(State.NO_BIKE); return }
        AppState.log("Connecting to ${device.name ?: device.address}…")
        setState(State.CONNECTING)
        gatt = device.connectGatt(appContext, true, callback, BluetoothDevice.TRANSPORT_LE)
    }

    private fun closeGatt(reason: String) {
        handler.removeCallbacks(ticker)
        gatt?.let {
            AppState.log("Disconnecting ($reason)")
            try { it.disconnect(); it.close() } catch (_: Exception) {}
        }
        gatt = null
        tbtChar = null
        writeInFlight = false
        pendingFrame = null
        if (state != State.IDLE) setState(State.DISCONNECTED)
    }

    private fun setState(s: State) {
        if (state != s) { state = s; AppState.notifyChanged() }
    }

    private fun send(frame: ByteArray) {
        AppState.lastFrame = frame
        AppState.notifyChanged()
        if (writeInFlight) { pendingFrame = frame; return }
        write(frame)
    }

    @Suppress("DEPRECATION")
    private fun write(frame: ByteArray) {
        val g = gatt ?: return
        val c = tbtChar ?: return
        // Same rule as the official app: use acknowledged writes when the characteristic supports them.
        val props = c.properties
        val type = if ((props and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 ||
            (props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) == 0
        ) BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        val ok = if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(c, frame, type) == BluetoothGatt.GATT_SUCCESS
        } else {
            c.writeType = type
            c.value = frame
            g.writeCharacteristic(c)
        }
        writeInFlight = ok && type == BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        if (!ok) AppState.log("Write rejected by stack (will retry)")
        else AppState.framesSent++
    }

    private val markReady = Runnable {
        if (tbtChar != null && state == State.DISCOVERING) {
            AppState.log("Cluster ready (MTU ${AppState.mtu})")
            setState(State.READY)
            currentNav?.let { send(it.toFrame(Prefs.blink(appContext))) }
            if (currentNav != null || testFrame != null || stopFramesLeft > 0) scheduleTicker()
        }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            handler.post {
                if (g != gatt) return@post
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    AppState.log("Connected, discovering services")
                    setState(State.DISCOVERING)
                    handler.postDelayed({ gatt?.discoverServices() }, 300)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    AppState.log("Link lost (status $status) — will reconnect when bike is in range")
                    tbtChar = null
                    writeInFlight = false
                    setState(State.CONNECTING) // autoConnect=true keeps trying in the background
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            handler.post {
                if (g != gatt) return@post
                val c = g.getService(SERVICE_UUID)?.getCharacteristic(TBT_UUID)
                if (c == null) {
                    AppState.log("TBT characteristic not found (status $status). Is this the Pulsar cluster?")
                    return@post
                }
                tbtChar = c
                AppState.log("Found TBT characteristic, requesting MTU 256")
                g.requestMtu(256)
                handler.postDelayed(markReady, MTU_FALLBACK_MS)
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            handler.post {
                if (g != gatt) return@post
                AppState.mtu = mtu
                handler.removeCallbacks(markReady)
                markReady.run()
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            handler.post {
                if (g != gatt) return@post
                writeInFlight = false
                if (status != BluetoothGatt.GATT_SUCCESS) AppState.log("Write failed, status $status")
                pendingFrame?.let { pendingFrame = null; write(it) }
            }
        }
    }
}
