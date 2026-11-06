package com.rahulgorai.navbike.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.MusicOff
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.TwoWheeler
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.cluster.ClusterMessages
import com.rahulgorai.navbike.cluster.OButton
import com.rahulgorai.navbike.data.Gesture
import com.rahulgorai.navbike.data.OAction
import com.rahulgorai.navbike.data.OButtonRules
import com.rahulgorai.navbike.data.OButtonWhen
import com.rahulgorai.navbike.data.OContext
import com.rahulgorai.navbike.data.Settings
import com.rahulgorai.navbike.protocol.CallStateCode
import com.rahulgorai.navbike.ui.components.BorderedIconButton
import com.rahulgorai.navbike.ui.components.ChoiceRow
import com.rahulgorai.navbike.ui.components.Explainer
import com.rahulgorai.navbike.ui.components.RowLabel
import com.rahulgorai.navbike.ui.components.Section
import com.rahulgorai.navbike.ui.components.TertiaryButton
import com.rahulgorai.navbike.ui.theme.NavBikeBorders

/**
 * Rules for the cluster's ○ button: one card per situation, one dropdown per gesture.
 * The situation that applies right now is highlighted, so the rider can see what a press will do.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OButtonScreen(onBack: () -> Unit) {
    val s by Settings.state.collectAsStateWithLifecycle()
    val live by AppState.live.collectAsStateWithLifecycle()
    val now = remember(live.call, live.music?.state) { OButton.context() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("○ button") },
                navigationIcon = { BorderedIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack, Modifier.padding(start = 12.dp)) },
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
            Text("What ○ does, and when", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(4.dp))
            Text(
                "The right-hand ○ button on the left switch. The cluster reports a tap or a 3-second hold; Nav Bike tells 1, 2 and 3 taps apart by timing.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Section("Keep ○ active") {
                Explainer("Your cluster only passes ○ to the phone while it shows a call. Outside real calls, Nav Bike can show one itself — the song or your text sits where the caller name goes, with the call icon on.")
                Spacer(Modifier.height(12.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    OButtonWhen.entries.forEachIndexed { i, w ->
                        SegmentedButton(
                            selected = s.oButtonWhen == w,
                            onClick = { Settings.update { it.copy(oButtonWhen = w) } },
                            shape = SegmentedButtonDefaults.itemShape(i, OButtonWhen.entries.size),
                            border = NavBikeBorders.interactive(),
                            label = { Text(when (w) { OButtonWhen.OFF -> "Calls only"; OButtonWhen.WITH_MUSIC -> "+ Music"; OButtonWhen.ALWAYS -> "Always" }, maxLines = 1) },
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(s.oButtonWhen.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (s.oButtonWhen != OButtonWhen.OFF) {
                    ChoiceRow(
                        "Display style", "Incoming is the style verified to pass ○ through",
                        s.musicButtonStyle, listOf(CallStateCode.INCOMING, CallStateCode.ACTIVE),
                        label = { if (it == CallStateCode.INCOMING) "Incoming call (blinking icon)" else "Ongoing call (steady icon)" },
                        onPick = { v -> Settings.update { it.copy(musicButtonStyle = v) } },
                    )
                }
                if (s.oButtonWhen == OButtonWhen.ALWAYS) {
                    Spacer(Modifier.height(6.dp))
                    var idle by remember(s.idleText) { mutableStateOf(s.idleText) }
                    OutlinedTextField(
                        value = idle,
                        onValueChange = { v -> idle = v.take(ClusterMessages.MAX_LEN); Settings.update { it.copy(idleText = idle) } },
                        label = { Text("Shown when nothing is playing") },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            val used = OContext.entries.flatMap { c -> Gesture.entries.map { g -> OButtonRules.resolve(s.oButtonRules, c, g) } }.toSet()
            if (OAction.SHARE_LOCATION in used && s.shareContact.isBlank()) {
                Spacer(Modifier.height(16.dp))
                com.rahulgorai.navbike.ui.components.StatusRow(false, "", "A rule uses \"Text my location\" — set the number in Features → Text my location")
            }
            if (OAction.NAVIGATE_HOME in used && s.homeAddress.isBlank()) {
                Spacer(Modifier.height(10.dp))
                com.rahulgorai.navbike.ui.components.StatusRow(false, "", "A rule uses \"Navigate home\" — set your address in Features → Navigate home")
            }

            OContext.entries.forEach { ctx ->
                ContextCard(ctx, s.oButtonRules, isNow = ctx == now, reachable = reachable(ctx, s.oButtonWhen))
            }

            Spacer(Modifier.height(16.dp))
            TertiaryButton("Reset all to defaults", { Settings.update { it.copy(oButtonRules = emptyMap()) } }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(48.dp + padding.calculateBottomPadding()))
        }
    }
}

private fun reachable(ctx: OContext, w: OButtonWhen): Boolean = when (ctx) {
    OContext.INCOMING_CALL, OContext.ONGOING_CALL -> true
    OContext.MUSIC_PLAYING, OContext.MUSIC_PAUSED -> w != OButtonWhen.OFF
    OContext.IDLE -> w == OButtonWhen.ALWAYS
}

private fun ctxIcon(ctx: OContext): ImageVector = when (ctx) {
    OContext.INCOMING_CALL -> Icons.Filled.Call
    OContext.ONGOING_CALL -> Icons.Filled.PhoneInTalk
    OContext.MUSIC_PLAYING -> Icons.Filled.MusicNote
    OContext.MUSIC_PAUSED -> Icons.Filled.MusicOff
    OContext.IDLE -> Icons.Filled.TwoWheeler
}

@Composable
private fun ContextCard(ctx: OContext, rules: Map<String, OAction>, isNow: Boolean, reachable: Boolean) {
    Spacer(Modifier.height(16.dp))
    Column(
        Modifier
            .fillMaxWidth()
            .background(
                if (isNow) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                MaterialTheme.shapes.large,
            )
            .border(if (isNow) NavBikeBorders.accent() else NavBikeBorders.container(), MaterialTheme.shapes.large)
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(36.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(ctxIcon(ctx), null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(ctx.label, style = MaterialTheme.typography.titleMedium)
                Text(
                    if (isNow) "Happening now" else ctx.hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isNow) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!reachable) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Inactive: change \"Keep ○ active\" above for these to work.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            )
        }
        Spacer(Modifier.height(8.dp))
        Gesture.entries.forEachIndexed { i, g ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            GestureRow(ctx, g, OButtonRules.resolve(rules, ctx, g))
        }
    }
}

@Composable
private fun GestureRow(ctx: OContext, g: Gesture, current: OAction) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        RowLabel(g.label)
        Box {
            TertiaryButton(current.label, { open = true })
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                OButtonRules.allowed(ctx).forEach { a ->
                    DropdownMenuItem(
                        text = { Text(a.label) },
                        onClick = {
                            open = false
                            Settings.update { st ->
                                val k = OButtonRules.key(ctx, g)
                                val m = st.oButtonRules.toMutableMap()
                                // Store only real overrides, so future default changes still apply.
                                if (OButtonRules.DEFAULTS[k] ?: OAction.NOTHING == a) m.remove(k) else m[k] = a
                                st.copy(oButtonRules = m)
                            }
                        },
                    )
                }
            }
        }
    }
}
