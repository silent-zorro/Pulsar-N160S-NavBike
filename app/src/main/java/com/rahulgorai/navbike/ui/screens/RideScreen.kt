package com.rahulgorai.navbike.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.TurnLeft
import androidx.compose.material.icons.filled.TurnRight
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.RoundaboutLeft
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.LinkState
import com.rahulgorai.navbike.ble.ClusterLink
import com.rahulgorai.navbike.data.Settings
import com.rahulgorai.navbike.phone.RideActions
import com.rahulgorai.navbike.protocol.AlertKind
import com.rahulgorai.navbike.protocol.CallStateCode
import com.rahulgorai.navbike.protocol.PlayState
import com.rahulgorai.navbike.protocol.TbtFrame
import com.rahulgorai.navbike.protocol.TbtFrame.Turn
import com.rahulgorai.navbike.ui.components.BorderedIconButton
import com.rahulgorai.navbike.ui.components.Explainer
import com.rahulgorai.navbike.ui.components.PrimaryButton
import com.rahulgorai.navbike.ui.components.SecondaryButton
import com.rahulgorai.navbike.ui.components.StatTile
import com.rahulgorai.navbike.ui.components.StatusRow
import com.rahulgorai.navbike.ui.components.TertiaryButton
import com.rahulgorai.navbike.ui.components.fmtDist
import com.rahulgorai.navbike.ui.components.icon
import com.rahulgorai.navbike.ui.components.label
import com.rahulgorai.navbike.ui.theme.NavBikeBorders
import com.rahulgorai.navbike.util.Permissions
import com.rahulgorai.navbike.util.open
import java.util.Calendar
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.rahulgorai.navbike.cluster.ClusterMessages

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RideScreen(onOpenPermissions: () -> Unit, bottomInset: Dp) {
    val live by AppState.live.collectAsStateWithLifecycle()
    val settings by Settings.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resume = rememberResumeKey()
    val setupOk = remember(resume) { Permissions.notificationAccess(context) && Permissions.bluetooth(context) }
    val rideConnectInstalled = remember(resume) { Permissions.isInstalled(context, "com.bajajconnect.rideapp") }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Ride", style = MaterialTheme.typography.titleLarge) },
                actions = {
                    BorderedIconButton(Icons.Outlined.Shield, "Permissions", onOpenPermissions, Modifier.padding(end = 12.dp))
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(padding)
                .verticalScroll(rememberScrollState())
                .padding(PaddingValues(16.dp, padding.calculateTopPadding() + 4.dp, 16.dp, padding.calculateBottomPadding() + bottomInset + 32.dp)),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Headline(live.link, settings.bikeName, settings.full)

            if (!setupOk) {
                AttentionCard(
                    title = "Finish setup",
                    body = "Nav Bike needs notification access and Bluetooth permission before anything reaches the cluster.",
                    action = "Review permissions", onAction = onOpenPermissions,
                )
            }

            if (settings.full && rideConnectInstalled) {
                AttentionCard(
                    title = "Keep Ride Connect closed",
                    body = "In Full mode Nav Bike answers the cluster's buttons itself. If Ride Connect is also connected, every press is handled twice (play then pause, for example). Force-stop it, or switch Nav Bike to Navigation-only mode in Settings.",
                    action = "Open Ride Connect app info",
                    onAction = { context.open(Permissions.appDetails("com.bajajconnect.rideapp")) },
                    error = false,
                )
            }

            NavCard(live, settings.blink, onOpenMaps = { context.packageManager.getLaunchIntentForPackage(RideActions.MAPS)?.let { context.open(it) } })

            if (settings.full) MessagePanel(live)

            if (settings.full) PhoneCard(live)

            run {
                Panel {
                    StatusRow(
                        ok = live.link == LinkState.READY,
                        okText = "Cluster connected · ${if (settings.full) "full" else "navigation-only"} mode",
                        badText = linkText(live.link),
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("Turn frames sent", live.framesSent.toString(), Modifier.weight(1f))
                        StatTile("MTU", live.mtu.toString(), Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryButton("Connect", { ClusterLink.connect() }, Modifier.weight(1f), icon = Icons.Filled.Bluetooth)
                        SecondaryButton("Disconnect", { ClusterLink.disconnect() }, Modifier.weight(1f), icon = Icons.Filled.BluetoothDisabled)
                    }
                }
            }

            TestPanel(settings.blink, settings.full)

            if (settings.full) Panel {
                Text("Button diagnostics", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(6.dp))
                Explainer("Raw data from the cluster. Press each handlebar button on different cluster screens: anything that reaches the phone appears under \"other notifications\".")
                Spacer(Modifier.height(10.dp))
                Text(
                    "button channel reads: ${live.controlReads}\n${live.controlHex.ifEmpty { "(nothing read yet)" }}\n\n" +
                        "${live.deviceInfo}\n\nchannels: ${live.channels}\n\nother notifications:\n${live.extraNotify.ifEmpty { "(none yet)" }}",
                    fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium).padding(12.dp),
                )
            }
        }
    }
}

@Composable
private fun Headline(link: LinkState, bike: String, full: Boolean) {
    Column(Modifier.padding(bottom = 4.dp)) {
        Text(
            text = when (link) {
                LinkState.READY -> "Connected to ${bike.ifEmpty { "your bike" }}"
                LinkState.CONNECTING, LinkState.DISCOVERING -> "Waiting for ${bike.ifEmpty { "your bike" }}"
                else -> "Not connected"
            },
            style = MaterialTheme.typography.headlineSmall,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = if (link == LinkState.CONNECTING) "Switch on the ignition — the link comes up by itself."
            else if (full) "Navigation, alerts, music and calls go to the cluster." else "Only Google Maps directions go to the cluster.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun linkText(l: LinkState) = when (l) {
    LinkState.IDLE -> "Idle — connects when navigation starts"
    LinkState.NO_PERMISSION -> "Bluetooth permission missing"
    LinkState.BLUETOOTH_OFF -> "Bluetooth is off"
    LinkState.NO_BIKE -> "No paired Pulsar found — pick one in Settings"
    LinkState.CONNECTING -> "Waiting for the bike to come in range"
    LinkState.DISCOVERING -> "Connected, reading the cluster…"
    LinkState.READY -> "Connected"
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.shapes.large)
            .padding(18.dp),
        content = content,
    )
}

@Composable
private fun AttentionCard(title: String, body: String, action: String, onAction: () -> Unit, error: Boolean = true) {
    val bg = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.tertiaryContainer
    val fg = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onTertiaryContainer
    Column(
        Modifier
            .fillMaxWidth()
            .background(bg, MaterialTheme.shapes.large)
            .border(if (error) NavBikeBorders.error() else NavBikeBorders.container(), MaterialTheme.shapes.large)
            .padding(18.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = fg)
        Spacer(Modifier.height(6.dp))
        Text(body, style = MaterialTheme.typography.bodySmall, color = fg)
        Spacer(Modifier.height(14.dp))
        SecondaryButton(action, onAction, Modifier.fillMaxWidth(), contentColor = fg)
    }
}

/** The live turn: the same arrow, distance and text the cluster is showing. */
@Composable
private fun NavCard(live: com.rahulgorai.navbike.LiveState, blink: Boolean, onOpenMaps: () -> Unit) {
    val nav = live.nav
    Column(
        Modifier
            .fillMaxWidth()
            .background(
                if (nav != null) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                MaterialTheme.shapes.extraLarge,
            )
            .border(if (nav != null) NavBikeBorders.accent() else NavBikeBorders.container(), MaterialTheme.shapes.extraLarge)
            .padding(20.dp),
    ) {
        AnimatedContent(targetState = nav == null, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "nav") { empty ->
            if (empty) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Map, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("No active navigation", style = MaterialTheme.typography.titleLarge)
                    }
                    Spacer(Modifier.height(8.dp))
                    Explainer("Start a route in Google Maps (two-wheeler mode works). The turn shows up here and on the cluster within a second.")
                    Spacer(Modifier.height(16.dp))
                    PrimaryButton("Open Google Maps", onOpenMaps, Modifier.fillMaxWidth(), icon = Icons.Filled.Map)
                }
            } else if (nav != null) {
                val on = MaterialTheme.colorScheme.onPrimaryContainer
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(84.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(nav.turn.icon(), nav.turn.label(), tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(52.dp))
                        }
                        Spacer(Modifier.width(18.dp))
                        Column(Modifier.weight(1f)) {
                            Text(fmtDist(nav.stepMeters), style = MaterialTheme.typography.displaySmall, color = on)
                            Text(
                                nav.turn.label() + (if (nav.roundaboutExit > 0) " · exit ${nav.roundaboutExit}" else "") +
                                    (if (nav.turnSource == "icon") " · from arrow" else ""),
                                style = MaterialTheme.typography.labelLarge, color = on,
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(nav.instruction, style = MaterialTheme.typography.titleMedium, color = on, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(14.dp))
                    // What the cluster's text line actually says — ASCII, 31 characters.
                    Text(
                        TbtFrame.sanitizeText(nav.clusterText).ifEmpty { " " },
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.inverseSurface, MaterialTheme.shapes.small)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("Remaining", fmtDist(nav.totalMeters), Modifier.weight(1f))
                        StatTile("Arrive", "%d:%02d %s".format(nav.etaHour12, nav.etaMinute, if (nav.etaIsAm) "am" else "pm"), Modifier.weight(1f))
                        StatTile("Speed", live.speedKmh?.let { "$it km/h" } ?: "—", Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun PhoneCard(live: com.rahulgorai.navbike.LiveState) {
    Panel {
        Text("On the cluster", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(10.dp))
        LiveLine(Icons.Filled.MusicNote, live.music?.let {
            "${if (it.state == PlayState.PLAYING) "Playing" else "Paused"}: ${it.title}" + (if (it.artist.isNotEmpty()) " — ${it.artist}" else "")
        } ?: "Nothing playing")
        LiveLine(Icons.Filled.Call, when (live.call) {
            CallStateCode.INCOMING -> "Incoming: ${live.caller.ifEmpty { "unknown" }}"
            CallStateCode.ACTIVE, CallStateCode.OUTGOING -> if (live.caller.isEmpty()) "On a call" else "On a call: ${live.caller}"
            else -> if (live.missedCalls > 0) "${live.missedCalls} missed call(s)" else "No calls"
        })
        LiveLine(Icons.Filled.Notifications, if (live.alertCount > 0) "${live.alertCount} unread · ${live.lastAlert}" else "No new alerts")
        LiveLine(Icons.Filled.TouchApp, live.lastButton.ifEmpty { "No button presses yet" }.let { if (live.lastButton.isNotEmpty()) "Last button: $it" else it })
    }
}

@Composable
private fun LiveLine(icon: ImageVector, text: String) {
    Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TestPanel(blink: Boolean, full: Boolean) {
    Panel {
        Text("Test the cluster", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(6.dp))
        Explainer("Each test shows on the cluster for 8 seconds. Use these at the bike before your first ride.")
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TertiaryButton("Left", { test(Turn.TURN_LEFT, 250, 3200, 0, "MG Road", blink) }, Modifier.weight(1f), icon = Icons.Filled.TurnLeft)
            TertiaryButton("Right", { test(Turn.TURN_RIGHT, 1400, 12500, 0, "NavBike test", blink) }, Modifier.weight(1f), icon = Icons.Filled.TurnRight)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TertiaryButton("Roundabout", { test(Turn.ROUNDABOUT_LEFT, 80, 900, 2, "Take the 2nd exit", blink) }, Modifier.weight(1f), icon = Icons.Filled.RoundaboutLeft)
            TertiaryButton("Clear", { ClusterLink.sendTest(TbtFrame.stopFrame(), 3) }, Modifier.weight(1f), icon = Icons.Filled.Clear)
        }
        AnimatedVisibility(full) {
            Column {
                Spacer(Modifier.height(8.dp))
                TertiaryButton("Test alert", {
                    AppState.log("Test alert sent (${Settings.now.protocol} format)")
                    AppState.set { it.copy(alertCount = it.alertCount + 1) }
                    ClusterLink.pushGeneral()
                    ClusterLink.sendAlert(AlertKind.WHATSAPP, "Nav Bike test alert")
                }, Modifier.fillMaxWidth(), icon = Icons.Filled.Notifications)
            }
        }
    }
}

private fun test(turn: Turn, step: Int, total: Int, exit: Int, text: String, blink: Boolean) {
    val c = Calendar.getInstance().apply { add(Calendar.MINUTE, 15) }
    val h = c.get(Calendar.HOUR).let { if (it == 0) 12 else it }
    val frame = TbtFrame.build(
        true, if (step < 100 && blink) turn.blinkCode else turn.code,
        step, total, h, c.get(Calendar.MINUTE), c.get(Calendar.AM_PM) == Calendar.AM, exit, text,
    )
    AppState.log("Test frame: ${turn.label()} ${fmtDist(step)}")
    ClusterLink.sendTest(frame)
}


/**
 * Custom text on the cluster, shown where the caller name goes. The N160 S ignores alerts but
 * renders a caller name whenever a call state is set, so the message borrows one.
 */
@Composable
private fun MessagePanel(live: com.rahulgorai.navbike.LiveState) {
    var text by remember { mutableStateOf("") }
    var seconds by remember { mutableIntStateOf(15) }
    Panel {
        Text("Message on cluster", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(6.dp))
        Explainer("Shows your text where the caller name appears. It borrows the call display, so a call icon shows with it. Up to ${ClusterMessages.MAX_LEN} characters, letters and numbers only; longer text scrolls. A real call always takes over.")
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(ClusterMessages.MAX_LEN) },
            label = { Text("Message") },
            placeholder = { Text("e.g. FUEL AT 80 KM") },
            singleLine = true,
            supportingText = { Text("${text.length}/${ClusterMessages.MAX_LEN}") },
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(5, 15, 60).forEach { s ->
                if (s == seconds) PrimaryButton("${s}s", { seconds = s }, Modifier.weight(1f))
                else SecondaryButton("${s}s", { seconds = s }, Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(10.dp))
        // Two looks to compare on the bike: "on a call" vs "incoming call" may render differently.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TertiaryButton("As ongoing call", { ClusterMessages.show(text, CallStateCode.ACTIVE, seconds) },
                Modifier.weight(1f), icon = Icons.Filled.Chat, enabled = text.isNotBlank())
            TertiaryButton("As incoming call", { ClusterMessages.show(text, CallStateCode.INCOMING, seconds) },
                Modifier.weight(1f), icon = Icons.Filled.Call, enabled = text.isNotBlank())
        }
        Spacer(Modifier.height(8.dp))
        TertiaryButton("As outgoing call", { ClusterMessages.show(text, CallStateCode.OUTGOING, seconds) },
            Modifier.fillMaxWidth(), enabled = text.isNotBlank())
        if (live.message != null && live.message.text.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            SecondaryButton("Clear \"${live.message.text}\"", { ClusterMessages.clear() }, Modifier.fillMaxWidth(), icon = Icons.Filled.Clear)
        }
        androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
        StandingMessageEditor()
    }
}

/**
 * The always-there message: shown whenever connected and not navigating, for a set time after
 * each connect / end of navigation, or permanently.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StandingMessageEditor() {
    val s by Settings.state.collectAsStateWithLifecycle()
    var draft by remember(s.standingText) { mutableStateOf(s.standingText) }
    // Tick once a second so the "x s left" status counts down on screen.
    var tick by remember { mutableIntStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1000); tick++ } }
    val showing = remember(tick, s) { com.rahulgorai.navbike.cluster.StandingMessage.visible() }
    val left = remember(tick, s) { com.rahulgorai.navbike.cluster.StandingMessage.secondsLeft() }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Standing message", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(3.dp))
            Text(
                "Shown while connected and not navigating — each time the bike connects or a route ends.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        androidx.compose.material3.Switch(
            checked = s.standingEnabled,
            onCheckedChange = { v ->
                Settings.update { it.copy(standingEnabled = v) }
                if (v) com.rahulgorai.navbike.cluster.StandingMessage.restart()
                ClusterLink.pushGeneral()
            },
        )
    }
    Spacer(Modifier.height(10.dp))
    OutlinedTextField(
        value = draft,
        onValueChange = { v ->
            draft = v.take(ClusterMessages.MAX_LEN)
            Settings.update { it.copy(standingText = draft) }
        },
        label = { Text("Standing message") },
        placeholder = { Text("e.g. RIDE SAFE RAHUL") },
        singleLine = true,
        supportingText = { Text("${draft.length}/${ClusterMessages.MAX_LEN}") },
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(4.dp))
    Text("Show for", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(8.dp))
    val options = listOf(10 to "10 s", 30 to "30 s", 60 to "1 min", 300 to "5 min", 0 to "Always")
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (secs, label) ->
            SegmentedButton(
                selected = s.standingSeconds == secs,
                onClick = {
                    Settings.update { it.copy(standingSeconds = secs) }
                    com.rahulgorai.navbike.cluster.StandingMessage.restart()
                    ClusterLink.pushGeneral()
                },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                border = NavBikeBorders.interactive(),
                label = { Text(label, maxLines = 1, style = MaterialTheme.typography.labelMedium) },
            )
        }
    }
    Spacer(Modifier.height(12.dp))
    StatusRow(
        ok = showing,
        okText = if (left != null) "On the cluster now · ${left}s left" else "On the cluster now · always on",
        badText = when {
            !s.standingEnabled -> "Off"
            draft.isBlank() -> "Type a message to show"
            AppState.now.nav != null -> "Hidden while navigating"
            AppState.now.link != LinkState.READY -> "Shows when the bike connects"
            else -> "Not showing — tap Show now to restart the timer"
        },
    )
    Spacer(Modifier.height(10.dp))
    TertiaryButton(
        "Show now", {
            com.rahulgorai.navbike.cluster.StandingMessage.restart()
            ClusterLink.pushGeneral()
        },
        Modifier.fillMaxWidth(), enabled = s.standingEnabled && draft.isNotBlank(),
    )
}
