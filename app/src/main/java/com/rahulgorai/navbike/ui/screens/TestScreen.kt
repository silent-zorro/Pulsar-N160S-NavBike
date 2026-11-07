package com.rahulgorai.navbike.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.LinkState
import com.rahulgorai.navbike.ble.ClusterLink
import com.rahulgorai.navbike.data.Settings
import com.rahulgorai.navbike.protocol.AlertKind
import com.rahulgorai.navbike.protocol.TbtFrame
import com.rahulgorai.navbike.protocol.TbtFrame.Turn
import com.rahulgorai.navbike.ui.components.Explainer
import com.rahulgorai.navbike.ui.components.Section
import com.rahulgorai.navbike.ui.components.StatusRow
import com.rahulgorai.navbike.ui.components.SwitchRow
import com.rahulgorai.navbike.ui.components.TertiaryButton
import com.rahulgorai.navbike.ui.components.fmtDist
import com.rahulgorai.navbike.ui.components.icon
import com.rahulgorai.navbike.ui.components.label
import java.util.Calendar

/**
 * Bench tools for the cluster: every turn arrow, a test alert, raw button data and the log.
 * Kept off the Ride tab so riding stays uncluttered.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TestScreen(bottomInset: Dp) {
    val live by AppState.live.collectAsStateWithLifecycle()
    val settings by Settings.state.collectAsStateWithLifecycle()
    val log by AppState.log.collectAsStateWithLifecycle()
    val diag by AppState.diag.collectAsStateWithLifecycle()
    var blinkTest by remember { mutableStateOf(false) }
    var distance by remember { mutableIntStateOf(250) }
    var lastTested by remember { mutableStateOf<Turn?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Test", style = MaterialTheme.typography.titleLarge) },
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
            StatusRow(
                ok = live.link == LinkState.READY,
                okText = "Cluster connected — tests go straight to the bike",
                badText = "Bike not connected — tests will wait for it",
                modifier = Modifier.padding(top = 4.dp),
            )

            Section("Turn arrows") {
                Explainer("Tap any arrow to show it on the cluster for 8 seconds. Not every code renders on every Pulsar cluster — if the previous arrow stays, this one isn't supported on yours.")
                Spacer(Modifier.height(12.dp))
                Text("Distance", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(80, 250, 1400).forEach { d ->
                        TertiaryButton(
                            (if (d == distance) "✓ " else "") + fmtDist(d), { distance = d },
                            Modifier.weight(1f),
                        )
                    }
                }
                SwitchRow("Blinking version", "The +32 code Ride Connect uses under 100 m", blinkTest, { blinkTest = it })
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Turn.entries.forEach { t ->
                        TertiaryButton(
                            t.label(),
                            {
                                lastTested = t
                                sendTurn(t, distance, blinkTest)
                            },
                            icon = t.icon(),
                        )
                    }
                }
                lastTested?.let { t ->
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Last sent: ${t.label()} · code ${if (blinkTest) t.blinkCode else t.code} (${(if (blinkTest) t.blinkCode else t.code).toChar()}) · ${fmtDist(distance)}",
                        style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(10.dp))
                TertiaryButton("Clear the cluster", { ClusterLink.sendTest(TbtFrame.stopFrame(), 3) }, Modifier.fillMaxWidth(), icon = Icons.Filled.Clear)
            }

            TapTestSection()

            NameFieldSection()

            Section("Alerts") {
                Explainer("Sends a WhatsApp-style alert and bumps the unread count. On the N160 S this only lights an icon, per the owner's manual.")
                Spacer(Modifier.height(10.dp))
                TertiaryButton("Send test alert", {
                    AppState.log("Test alert sent (${Settings.now.protocol} format)")
                    AppState.set { it.copy(alertCount = it.alertCount + 1) }
                    ClusterLink.pushGeneral()
                    ClusterLink.sendAlert(AlertKind.WHATSAPP, "Nav Bike test alert")
                }, Modifier.fillMaxWidth(), icon = Icons.Filled.Notifications, enabled = settings.full)
            }

            Section("Button diagnostics") {
                Explainer("Raw data from the cluster's button channel. On the N160 S it is empty until a call (real or borrowed) is on screen; then a ○ tap bumps byte 1 and a 3-second hold bumps byte 2.")
                Spacer(Modifier.height(10.dp))
                Mono(
                    "last ○: ${live.lastButton.ifEmpty { "—" }}\n" +
                        "button channel reads: ${diag.controlReads}\n${diag.controlHex.ifEmpty { "(nothing read yet)" }}\n\n" +
                        "${diag.deviceInfo}\n\nchannels: ${diag.channels}\n\nother notifications:\n${diag.extraNotify.ifEmpty { "(none yet)" }}",
                )
            }

            Section("Activity log") {
                Mono(log.take(60).joinToString("\n").ifEmpty { "Nothing yet." })
            }

            Spacer(Modifier.height(48.dp + padding.calculateBottomPadding() + bottomInset))
        }
    }
}

@Composable
private fun Mono(text: String) {
    Text(
        text = text,
        fontFamily = FontFamily.Monospace,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium)
            .padding(12.dp),
    )
}

private fun sendTurn(turn: Turn, step: Int, blink: Boolean) {
    val c = Calendar.getInstance().apply { add(Calendar.MINUTE, 15) }
    val h = c.get(Calendar.HOUR).let { if (it == 0) 12 else it }
    val exit = if (turn == Turn.ROUNDABOUT_LEFT || turn == Turn.ROUNDABOUT_RIGHT) 2 else 0
    val frame = TbtFrame.build(
        true, if (blink) turn.blinkCode else turn.code,
        step, step * 4, h, c.get(Calendar.MINUTE), c.get(Calendar.AM_PM) == Calendar.AM, exit, turn.label(),
    )
    AppState.log("Test frame: ${turn.label()} ${fmtDist(step)}${if (blink) " (blink)" else ""}")
    ClusterLink.sendTest(frame)
}


/** Runs [com.rahulgorai.navbike.cluster.NameFieldTest] and shows which text is on the cluster now. */
@Composable
private fun NameFieldSection() {
    val running by com.rahulgorai.navbike.cluster.NameFieldTest.current.collectAsStateWithLifecycle()
    var pad by remember { mutableStateOf(com.rahulgorai.navbike.protocol.ClusterFrames.padName) }
    Section("Caller-name area") {
        Explainer(
            "Shows ${com.rahulgorai.navbike.cluster.NameFieldTest.SAMPLES.joinToString(", ")} — " +
                "${com.rahulgorai.navbike.cluster.NameFieldTest.STEP_SECONDS} s each. Write down what the cluster shows for each one.",
        )
        SwitchRow("Add a leading space", "Run once with this on and once off", pad, { v ->
            pad = v
            com.rahulgorai.navbike.protocol.ClusterFrames.padName = v
        })
        Spacer(Modifier.height(8.dp))
        if (running != null) {
            StatusRow(true, "Now on the cluster: $running", "")
            Spacer(Modifier.height(8.dp))
            TertiaryButton("Stop", { com.rahulgorai.navbike.cluster.NameFieldTest.stop() }, Modifier.fillMaxWidth())
        } else {
            TertiaryButton("Run name test", { com.rahulgorai.navbike.cluster.NameFieldTest.start(pad) }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            TertiaryButton("Run padding test (RAHUL × ${com.rahulgorai.navbike.cluster.NameFieldTest.PADS.size})", {
                com.rahulgorai.navbike.cluster.NameFieldTest.startPadTest()
            }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(4.dp))
            Text(
                "Padding test: note which numbers show all five letters R A H U L.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}


/** Live list of ○ presses as the phone receives them (see [com.rahulgorai.navbike.cluster.TapTest]). */
@Composable
private fun TapTestSection() {
    val active by com.rahulgorai.navbike.cluster.TapTest.active.collectAsStateWithLifecycle()
    val presses by com.rahulgorai.navbike.cluster.TapTest.presses.collectAsStateWithLifecycle()
    Section("○ tap test") {
        Explainer("Puts \"TAP TEST\" on the cluster and lists every ○ press the phone receives, with the time since the previous one. No music or call action runs. Tap at different speeds — one per second, then faster — and compare with how many times you pressed.")
        Spacer(Modifier.height(10.dp))
        if (active) {
            StatusRow(true, "Listening — ${presses.count { it.kind == "tap" }} taps, ${presses.count { it.kind == "hold" }} holds received", "")
            Spacer(Modifier.height(8.dp))
            TertiaryButton("Stop tap test", { com.rahulgorai.navbike.cluster.TapTest.stop() }, Modifier.fillMaxWidth())
        } else {
            TertiaryButton("Start tap test", { com.rahulgorai.navbike.cluster.TapTest.start() }, Modifier.fillMaxWidth())
        }
        if (presses.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Mono(presses.take(30).joinToString("\n") { p -> "${p.time}  ${p.kind}${p.gapMs?.let { "  +${it} ms" } ?: ""}" })
        }
    }
}
