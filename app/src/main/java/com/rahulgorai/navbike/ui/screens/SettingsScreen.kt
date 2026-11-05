package com.rahulgorai.navbike.ui.screens

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.TwoWheeler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.ble.ClusterLink
import com.rahulgorai.navbike.data.LinkMode
import com.rahulgorai.navbike.data.Settings
import com.rahulgorai.navbike.data.ThemeMode
import com.rahulgorai.navbike.protocol.ProtocolGen
import com.rahulgorai.navbike.service.RideService
import com.rahulgorai.navbike.ui.components.Explainer
import com.rahulgorai.navbike.ui.components.NavigationRow
import com.rahulgorai.navbike.ui.components.RowLabel
import com.rahulgorai.navbike.ui.components.Section
import com.rahulgorai.navbike.ui.components.SecondaryButton
import com.rahulgorai.navbike.ui.components.SettingRow
import com.rahulgorai.navbike.ui.components.SwitchRow
import com.rahulgorai.navbike.ui.theme.NavBikeBorders
import com.rahulgorai.navbike.util.Permissions

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onOpenPermissions: () -> Unit, bottomInset: Dp) {
    val s by Settings.state.collectAsStateWithLifecycle()
    val log by AppState.log.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var pickBike by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .consumeWindowInsets(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Section("Bike") {
                SettingRow(
                    title = s.bikeName.ifEmpty { "Automatic" },
                    subtitle = s.bikeAddress.ifEmpty { "First paired device named PULSAR…" },
                )
                Spacer(Modifier.height(14.dp))
                SecondaryButton("Choose paired bike", { pickBike = true }, Modifier.fillMaxWidth(), icon = Icons.Filled.TwoWheeler)
            }

            Section("Mode") {
                Segments(
                    listOf(LinkMode.FULL to "Full", LinkMode.NAV_ONLY to "Navigation only"), s.mode,
                ) { m ->
                    Settings.update { it.copy(mode = m) }
                    ClusterLink.reconfigure()
                    if (m == LinkMode.FULL) RideService.startIfAllowed(context) else RideService.stop(context)
                }
                Spacer(Modifier.height(12.dp))
                Explainer(
                    if (s.full) "Nav Bike is the cluster's phone app: navigation, alerts, music, calls and buttons. Keep Ride Connect closed so buttons aren't handled twice."
                    else "Only turn-by-turn goes to the cluster. Ride Connect can stay connected for calls and music; both share the Bluetooth link."
                )
            }

            Section("Cluster protocol") {
                Segments(listOf(ProtocolGen.CLASSIC to "Classic", ProtocolGen.V2 to "V2"), s.protocol) { p ->
                    Settings.update { it.copy(protocol = p) }
                    ClusterLink.pushGeneral()
                }
                Spacer(Modifier.height(12.dp))
                Explainer("Bajaj uses two versions of the status/alert packets and picks one per model from its servers. Turn-by-turn is the same in both. If phone battery, signal or caller names look wrong on the cluster in Full mode, try the other one.")
            }

            Section("Appearance") {
                RowLabel("Theme")
                Spacer(Modifier.height(10.dp))
                Segments(listOf(ThemeMode.AUTO to "Auto", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark"), s.themeMode) { t ->
                    Settings.update { it.copy(themeMode = t) }
                }
                Spacer(Modifier.height(18.dp))
                SettingRow("Device accent colour", "Material You — follows your wallpaper") {
                    Switch(checked = s.dynamicColor, onCheckedChange = { v -> Settings.update { it.copy(dynamicColor = v) } })
                }
            }

            Section("Permissions") {
                NavigationRow("Review permissions", "See which features can actually work right now", onOpenPermissions)
            }

            Section("Navigation") {
                SwitchRow("Send Google Maps navigation", "Master switch for turn-by-turn on the cluster", s.navEnabled, { v ->
                    Settings.update { it.copy(navEnabled = v) }
                    if (!v) ClusterLink.onNavEnded()
                })
            }

            Section("Activity log") {
                Text(
                    text = log.take(40).joinToString("\n").ifEmpty { "Nothing yet." },
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium)
                        .padding(12.dp),
                )
            }

            Section("About") {
                val v = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
                SettingRow("Version", "$v · protocol from Bajaj Ride Connect 1.11.80")
            }

            Spacer(Modifier.height(48.dp + padding.calculateBottomPadding() + bottomInset))
        }
    }

    if (pickBike) BikePicker(onDismiss = { pickBike = false })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Segments(options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (value, label) ->
            SegmentedButton(
                selected = value == selected,
                onClick = { onPick(value) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                border = NavBikeBorders.interactive(),
                label = { Text(label) },
            )
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
private fun BikePicker(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val devices: List<BluetoothDevice> = remember {
        if (!Permissions.bluetooth(context)) emptyList()
        else context.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty()
            .sortedByDescending { (it.name ?: "").uppercase().startsWith("PULSAR") }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Paired devices") },
        text = {
            Column {
                if (devices.isEmpty()) Explainer("No paired devices visible. Grant Bluetooth permission, and pair the bike once with Ride Connect or Bluetooth settings.")
                devices.forEach { d ->
                    NavigationRow(d.name ?: "(no name)", d.address) {
                        Settings.update { it.copy(bikeAddress = d.address, bikeName = d.name ?: "") }
                        ClusterLink.reconfigure()
                        onDismiss()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
