package com.rahulgorai.navbike.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.ble.ClusterLink
import com.rahulgorai.navbike.data.ButtonAction
import com.rahulgorai.navbike.data.LinkMode
import com.rahulgorai.navbike.data.Settings
import com.rahulgorai.navbike.data.TextMode
import com.rahulgorai.navbike.maps.IconClassifier
import com.rahulgorai.navbike.phone.RideActions
import com.rahulgorai.navbike.protocol.AlertKind
import com.rahulgorai.navbike.protocol.CallStateCode
import com.rahulgorai.navbike.service.RideService
import com.rahulgorai.navbike.ui.components.ChoiceRow
import com.rahulgorai.navbike.ui.components.Explainer
import com.rahulgorai.navbike.ui.components.NavigationRow
import com.rahulgorai.navbike.ui.components.PrimaryButton
import com.rahulgorai.navbike.ui.components.Section
import com.rahulgorai.navbike.ui.components.SecondaryButton
import com.rahulgorai.navbike.ui.components.StatusRow
import com.rahulgorai.navbike.ui.components.SwitchRow
import com.rahulgorai.navbike.ui.components.TertiaryButton
import com.rahulgorai.navbike.ui.theme.NavBikeBorders
import com.rahulgorai.navbike.util.Permissions

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeaturesScreen(onPickApps: () -> Unit, onOpenSettings: () -> Unit, onOpenOButton: () -> Unit, bottomInset: Dp) {
    val s by Settings.state.collectAsStateWithLifecycle()
    val live by AppState.live.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resume = rememberResumeKey()
    var learned by remember { mutableIntStateOf(IconClassifier.learnedCount) }
    // Known only once connected; the N160 S cluster reports no buttons at all.
    val noButtons = live.buttonsSupported == false
    val perms = remember(resume) {
        object {
            val location = Permissions.location(context)
            val phone = Permissions.phone(context)
            val answer = Permissions.answerCalls(context)
            val sms = Permissions.sms(context)
            val overlay = Permissions.overlay(context)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Features", style = MaterialTheme.typography.titleLarge) },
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
            if (!s.full) {
                Spacer(Modifier.height(8.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.shapes.large)
                        .border(NavBikeBorders.container(), MaterialTheme.shapes.large)
                        .padding(18.dp),
                ) {
                    Text("Navigation-only mode", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Take Me Home, alerts, music, calls and button remapping need Full mode, where Nav Bike replaces Ride Connect on the cluster.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                    Spacer(Modifier.height(14.dp))
                    PrimaryButton("Switch to Full mode", {
                        Settings.update { it.copy(mode = LinkMode.FULL) }
                        ClusterLink.reconfigure(); RideService.startIfAllowed(context)
                    }, Modifier.fillMaxWidth())
                }
            }

            // 1 — text line
            Section("Cluster text line") {
                Explainer("Per the N160 S owner's manual, the top display only shows TURN-XXXX / XXXX distances, not street names, so this line is mostly for other Pulsar clusters. The speed warning below uses the bottom display instead.")
                ChoiceRow(
                    "Show", null, s.textMode, TextMode.entries,
                    label = { when (it) { TextMode.AUTO -> "Instruction, or road if too long"; TextMode.INSTRUCTION -> "Full instruction"; TextMode.ROAD -> "Road name only" } },
                    onPick = { m -> Settings.update { it.copy(textMode = m) } },
                )
                ChoiceRow(
                    "Speed warning", "Shows SLOW DOWN in the bottom display (where caller names appear) while you're over it. Uses GPS.",
                    s.speedAlertKmh, listOf(0, 40, 50, 60, 70, 80, 90, 100, 110),
                    label = { if (it == 0) "Off" else "Above $it km/h" },
                    onPick = { v -> Settings.update { it.copy(speedAlertKmh = v) } },
                )
                if (s.speedAlertKmh > 0 && !perms.location) StatusRow(false, "", "Needs location permission (Ride → Permissions)")
                SwitchRow("Blink arrow near the turn", "Under 100 m, like Ride Connect does", s.blink, { v -> Settings.update { it.copy(blink = v) } })
            }

            // 2 — smoothing
            Section("Smooth distance countdown") {
                Explainer("Google Maps only updates its distance in steps (6.6 km, 6.5 km…). Between steps Nav Bike counts down using your speed, never going past the next step Maps will show.")
                SwitchRow("Smooth countdown", if (perms.location) "Using GPS speed" else "Using the rate Maps' numbers fall (grant location for GPS)", s.smoothing, { v -> Settings.update { it.copy(smoothing = v) } })
            }

            // 3 — arrow recognition
            Section("Read Maps' arrow picture") {
                Explainer("When Maps' wording is vague (\"Continue onto NH 48\"), the arrow picture decides. Nav Bike learns each arrow from turns whose wording is clear, so it gets better the more you ride.")
                SwitchRow("Use arrow picture", "$learned arrow shapes learned", s.iconLearning, { v -> Settings.update { it.copy(iconLearning = v) } })
                Spacer(Modifier.height(6.dp))
                TertiaryButton("Forget learned arrows", { IconClassifier.forget(); learned = 0 })
            }

            // 4 — take me home
            Section("Navigate home") {
                Explainer(
                    if (noButtons) "Your cluster doesn't send its buttons to the phone, so this works from the phone instead: long-press the Nav Bike icon and pick \"Navigate home\" (or drag that shortcut onto your home screen). Google Maps starts in two-wheeler mode and the arrows go to the cluster."
                    else "Starts Google Maps two-wheeler navigation to this address — from the cluster's Take Me Home button, or by long-pressing the Nav Bike icon. The arrows then come back to the cluster as usual."
                )
                Spacer(Modifier.height(10.dp))
                TextSetting("Home address", s.homeAddress, "e.g. Shivaji Nagar, Pune") { v -> Settings.update { it.copy(homeAddress = v) } }
                Spacer(Modifier.height(8.dp))
                if (perms.location) TertiaryButton("Use my current location", {
                    RideActions.lastLocation()?.let { l -> Settings.update { it.copy(homeAddress = "%.6f,%.6f".format(l.latitude, l.longitude)) } }
                }, icon = Icons.Filled.MyLocation)
                if (!noButtons) {
                    ChoiceRow(
                        "When Take Me Home is pressed", null, s.takeMeHomeAction, ButtonAction.entries,
                        label = { it.label }, onPick = { a -> Settings.update { it.copy(takeMeHomeAction = a) } },
                    )
                    if (!perms.overlay) StatusRow(false, "", "Without \"Display over other apps\" you'll get a notification to tap instead")
                }
                Spacer(Modifier.height(8.dp))
                SecondaryButton("Try it now", { RideActions.navigateHome() }, Modifier.fillMaxWidth(), enabled = s.homeAddress.isNotBlank())
            }

            // 5 — alerts
            Section("Alerts from any app") {
                StatusRow(false, "", "N160 S: message alerts are an icon only, and it didn't light in testing")
                Spacer(Modifier.height(10.dp))
                Explainer("The owner's manual says a message only blinks an icon for 6 seconds — never the text. In a Bluetooth capture Ride Connect sent WhatsApp alerts in exactly Nav Bike's format and the icon didn't light for either app. For text you can read, use \"Message on cluster\" on the Ride tab.")
                Spacer(Modifier.height(6.dp))
                NavigationRow("Apps", "${s.alertApps.size} selected", onPickApps)
                SwitchRow("Prefix with app name", "\"Instagram: Priya\" instead of \"Priya\"", s.alertShowAppName, { v -> Settings.update { it.copy(alertShowAppName = v) } })
                TertiaryButton("Send a test alert", { ClusterLink.sendAlert(AlertKind.WHATSAPP, "Nav Bike test alert") }, icon = Icons.Filled.Notifications, enabled = s.full)
            }

            // 6 — music + the ○ button
            Section("Music and the ○ button") {
                Explainer("Song and artist from whatever is playing — Spotify, YouTube Music, anything.")
                SwitchRow("Send music to cluster", live.music?.let { "Now: ${it.title} (${it.app})" } ?: "Nothing playing", s.musicEnabled, { v -> Settings.update { it.copy(musicEnabled = v) } })
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                NavigationRow(
                    "○ button actions",
                    "${s.oButtonWhen.label} · tap, double-tap, triple-tap and hold for each situation",
                    onOpenOButton,
                )
            }

            // 7 — calls
            Section("Calls and quick reply") {
                SwitchRow("Calls on the cluster", "Caller name on the cluster; ○ actions are set under \"○ button actions\"", s.callsEnabled, { v -> Settings.update { it.copy(callsEnabled = v) } })
                if (!perms.phone || !perms.answer) StatusRow(false, "", "Needs Phone, Call log and Answer calls permissions")
                Spacer(Modifier.height(10.dp))
                TextSetting("Quick reply SMS", s.quickReply, "Riding, will call back") { v -> Settings.update { it.copy(quickReply = v) } }
                Spacer(Modifier.height(4.dp))
                Explainer("Sent by any ○ rule set to \"Reject + send quick reply\" — by default, holding ○ for 3 s on an incoming call.")
                SwitchRow(
                    "Also send it for calls I miss while riding",
                    "When a call rings out while the bike is connected",
                    s.replyOnReject, { v -> Settings.update { it.copy(replyOnReject = v) } },
                )
                if (!perms.sms) StatusRow(false, "", "Needs SMS permission")
            }

            // 8 — remapping
            Section(if (noButtons) "Share my location" else "Remap buttons") {
                if (noButtons) {
                    StatusRow(false, "", "Your cluster doesn't send button presses to the phone")
                    Spacer(Modifier.height(10.dp))
                    Explainer("Checked with a Bluetooth capture: the N160 S cluster answers the button channel with no data, to Ride Connect as well. Its handlebar buttons only move through the cluster's own screens. Location sharing still works from here and from the Nav Bike icon's long-press menu.")
                } else {
                    Explainer("Give the cluster's less-used buttons a new job. \"Default\" keeps what Ride Connect does.")
                    ChoiceRow("Stop button", "Default: stop music", s.stopAction, ButtonAction.entries,
                        label = { it.label }, onPick = { a -> Settings.update { it.copy(stopAction = a) } })
                    HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    ChoiceRow("Media player button", "Default: open the music app", s.launchMediaAction, ButtonAction.entries,
                        label = { it.label }, onPick = { a -> Settings.update { it.copy(launchMediaAction = a) } })
                }
                Spacer(Modifier.height(10.dp))
                TextSetting("Contact for \"text my location\"", s.shareContact, "+91 98xxxxxxxx", KeyboardType.Phone) { v -> Settings.update { it.copy(shareContact = v) } }
                Spacer(Modifier.height(8.dp))
                SecondaryButton("Send my location now", { RideActions.shareLocation() }, Modifier.fillMaxWidth(), enabled = s.shareContact.isNotBlank())
            }

            Spacer(Modifier.height(48.dp + padding.calculateBottomPadding() + bottomInset))
        }
    }
}

/** Text field that saves on every change; prefs writes are cheap and async. */
@Composable
private fun TextSetting(label: String, value: String, placeholder: String, keyboard: KeyboardType = KeyboardType.Text, onChange: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it; onChange(it) },
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    )
}
