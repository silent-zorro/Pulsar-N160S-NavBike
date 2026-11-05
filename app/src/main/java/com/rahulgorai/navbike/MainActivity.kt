package com.rahulgorai.navbike

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import com.google.android.material.switchmaterial.SwitchMaterial
import com.rahulgorai.navbike.ble.ClusterLink
import com.rahulgorai.navbike.protocol.TbtFrame
import com.rahulgorai.navbike.protocol.TbtFrame.Turn
import java.util.Calendar

class MainActivity : AppCompatActivity() {

    private val listener: () -> Unit = { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        ClusterLink.init(this)

        b(R.id.btnNotif).setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        b(R.id.btnBt).setOnClickListener {
            if (Build.VERSION.SDK_INT >= 31) requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 1)
        }
        b(R.id.btnBike).setOnClickListener { chooseBike() }
        b(R.id.btnConnect).setOnClickListener { ClusterLink.connect() }
        b(R.id.btnDisconnect).setOnClickListener { ClusterLink.disconnect() }
        b(R.id.btnMaps).setOnClickListener {
            packageManager.getLaunchIntentForPackage("com.google.android.apps.maps")?.let { startActivity(it) }
        }
        b(R.id.btnTestLeft).setOnClickListener { test(Turn.TURN_LEFT, 250, 3200, 0, "MG Road") }
        b(R.id.btnTestRight).setOnClickListener { test(Turn.TURN_RIGHT, 1400, 12500, 0, "NavBike test") }
        b(R.id.btnTestRound).setOnClickListener { test(Turn.ROUNDABOUT_LEFT, 80, 900, 2, "Take the 2nd exit") }
        b(R.id.btnTestClear).setOnClickListener { ClusterLink.sendTest(TbtFrame.stopFrame(), 3) }

        findViewById<SwitchMaterial>(R.id.swEnabled).apply {
            isChecked = Prefs.enabled(context)
            setOnCheckedChangeListener { _, v ->
                Prefs.setEnabled(context, v)
                if (!v) ClusterLink.onNavEnded()
            }
        }
        findViewById<SwitchMaterial>(R.id.swBlink).apply {
            isChecked = Prefs.blink(context)
            setOnCheckedChangeListener { _, v -> Prefs.setBlink(context, v) }
        }
    }

    override fun onResume() {
        super.onResume()
        AppState.addListener(listener)
        render()
    }

    override fun onPause() {
        AppState.removeListener(listener)
        super.onPause()
    }

    private fun b(id: Int) = findViewById<Button>(id)
    private fun t(id: Int) = findViewById<TextView>(id)

    private fun test(turn: Turn, step: Int, total: Int, exit: Int, text: String) {
        val c = Calendar.getInstance().apply { add(Calendar.MINUTE, 15) }
        val h = c.get(Calendar.HOUR).let { if (it == 0) 12 else it }
        val frame = TbtFrame.build(
            true, if (step < 100 && Prefs.blink(this)) turn.blinkCode else turn.code,
            step, total, h, c.get(Calendar.MINUTE), c.get(Calendar.AM_PM) == Calendar.AM, exit, text,
        )
        AppState.log("Test frame: ${turn.name} ${step} m")
        ClusterLink.sendTest(frame)
    }

    private fun hasNotifAccess() =
        NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)

    private fun hasBt() = Build.VERSION.SDK_INT < 31 ||
        checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun chooseBike() {
        if (!hasBt()) { b(R.id.btnBt).performClick(); return }
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return
        val devices = adapter.bondedDevices.orEmpty().sortedByDescending { (it.name ?: "").uppercase().startsWith("PULSAR") }
        if (devices.isEmpty()) {
            AlertDialog.Builder(this).setMessage("No paired devices. Pair the bike once using Bajaj Ride Connect or Bluetooth settings.").show()
            return
        }
        val labels = devices.map { "${it.name ?: "(no name)"}\n${it.address}" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Paired devices")
            .setItems(labels) { _, i ->
                Prefs.setBike(this, devices[i].address, devices[i].name ?: "")
                ClusterLink.disconnect()
                render()
            }.show()
    }

    @SuppressLint("SetTextI18n")
    private fun render() {
        val notif = hasNotifAccess()
        t(R.id.txtNotif).text = if (notif) "✅ Notification access granted" else "❌ Notification access needed (to read Google Maps directions)"
        b(R.id.btnNotif).visibility = if (notif) android.view.View.GONE else android.view.View.VISIBLE
        if (notif) {
            // Nudge the system to (re)bind the listener if it was killed.
            android.service.notification.NotificationListenerService.requestRebind(
                ComponentName(this, MapsNotificationListener::class.java)
            )
        }

        val bt = hasBt()
        t(R.id.txtBt).text = if (bt) "✅ Bluetooth permission granted" else "❌ Bluetooth permission needed"
        b(R.id.btnBt).visibility = if (bt) android.view.View.GONE else android.view.View.VISIBLE

        val name = Prefs.bikeName(this)
        t(R.id.txtBike).text = if (name.isNotEmpty() || Prefs.bikeAddress(this).isNotEmpty())
            "🏍  Bike: $name (${Prefs.bikeAddress(this)})"
        else "🏍  Bike: auto (first paired device named PULSAR…)"

        t(R.id.txtLink).text = "State: ${ClusterLink.state}   frames sent: ${AppState.framesSent}   MTU: ${AppState.mtu}"

        val nav = AppState.nav
        t(R.id.txtNav).text = if (nav == null) "No active Google Maps navigation.\nStart navigation in Google Maps — directions will appear here and on the cluster."
        else buildString {
            append("➡  ${nav.instruction}\n")
            append("Cluster: ${nav.turn.name}")
            if (nav.roundaboutExit > 0) append(" (exit ${nav.roundaboutExit})")
            append("  in ${fmtDist(nav.stepMeters)}\n")
            append("Text: \"${nav.clusterText}\"\n")
            append("Remaining ${fmtDist(nav.totalMeters)} · ETA %d:%02d %s".format(nav.etaHour12, nav.etaMinute, if (nav.etaIsAm) "am" else "pm"))
        }
        val frame = AppState.lastFrame
        t(R.id.txtFrame).text = (if (frame != null) "Last frame:\n${TbtFrame.toHex(frame)}\n\n" else "") +
            (if (AppState.rawMaps.isNotEmpty()) "Maps raw:\n${AppState.rawMaps}" else "")
        t(R.id.txtLog).text = AppState.logText()
    }

    private fun fmtDist(m: Int) = if (m < 1000) "$m m" else "%.1f km".format(m / 1000.0)

    @Suppress("unused")
    private fun openAppSettings() =
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
}
