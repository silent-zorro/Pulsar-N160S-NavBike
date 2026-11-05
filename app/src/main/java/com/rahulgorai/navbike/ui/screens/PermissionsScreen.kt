package com.rahulgorai.navbike.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.rahulgorai.navbike.ble.ClusterLink
import com.rahulgorai.navbike.service.RideService
import com.rahulgorai.navbike.ui.components.BorderedIconButton
import com.rahulgorai.navbike.ui.components.SecondaryButton
import com.rahulgorai.navbike.ui.theme.NavBikeBorders
import com.rahulgorai.navbike.util.Permissions
import com.rahulgorai.navbike.util.open

private data class PermissionRow(
    val title: String,
    /** What stops working without it — the reason to care, not the API name. */
    val why: String,
    val granted: Boolean,
    val required: Boolean,
    val onFix: () -> Unit,
)

/** Live grant status, with the consequence of each missing one spelled out. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val resume = rememberResumeKey()
    var bump by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        bump++
        ClusterLink.reconfigure()
        RideService.startIfAllowed(context)
    }
    fun ask(vararg p: String) = launcher.launch(arrayOf(*p))

    val rows = remember(resume, bump) {
        buildList {
            add(PermissionRow("Notification access", "How Nav Bike reads Google Maps' directions, your music, and app alerts. Without it nothing reaches the cluster.",
                Permissions.notificationAccess(context), true) { context.open(Permissions.notificationAccessSettings()) })
            add(PermissionRow("Nearby devices", "Lets Nav Bike talk to the paired bike over Bluetooth.",
                Permissions.bluetooth(context), true) { if (Build.VERSION.SDK_INT >= 31) ask(Manifest.permission.BLUETOOTH_CONNECT) })
            if (Build.VERSION.SDK_INT >= 33) add(PermissionRow("Notifications", "Shows the ride status, and button actions that need a tap.",
                Permissions.postNotifications(context), false) { ask(Manifest.permission.POST_NOTIFICATIONS) })
            add(PermissionRow("Phone and call log", "Caller name on the cluster, missed calls, and the number for quick replies.",
                Permissions.phone(context), false) { ask(Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CALL_LOG) })
            add(PermissionRow("Contacts", "Turns an incoming number into a name on the cluster.",
                Permissions.contacts(context), false) { ask(Manifest.permission.READ_CONTACTS) })
            add(PermissionRow("Answer calls", "Accept and reject calls from the bike's buttons.",
                Permissions.answerCalls(context), false) { ask(Manifest.permission.ANSWER_PHONE_CALLS) })
            add(PermissionRow("Send SMS", "Quick replies when you reject a call, and texting your location.",
                Permissions.sms(context), false) { ask(Manifest.permission.SEND_SMS) })
            add(PermissionRow("Location", "GPS speed for the smoother countdown and the speed warning, and sharing your location.",
                Permissions.location(context), false) { ask(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION) })
            add(PermissionRow("Display over other apps", "Lets the Take Me Home button open Google Maps by itself. Without it you get a notification to tap.",
                Permissions.overlay(context), false) { context.open(Permissions.overlaySettings(context)) })
            add(PermissionRow("Unrestricted battery", "Battery optimisation is the usual reason the bike link works for a day and then stops.",
                Permissions.batteryUnrestricted(context), false) { context.open(Permissions.batterySettings(context)) })
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Permissions") },
                navigationIcon = {
                    BorderedIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack, Modifier.padding(start = 12.dp))
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
            contentPadding = PaddingValues(16.dp, padding.calculateTopPadding() + 16.dp, 16.dp, padding.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    "The first two are required. Each of the others switches on one feature, and a missing one fails quietly rather than with an error.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(rows, key = { it.title }) { row ->
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = if (row.granted || !row.required) MaterialTheme.colorScheme.surfaceContainerLow
                        else MaterialTheme.colorScheme.errorContainer,
                    ),
                    // Only the failures are outlined; ringing every card would make it mean nothing.
                    border = if (row.granted) null else if (row.required) NavBikeBorders.error() else NavBikeBorders.container(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (row.granted) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline, null,
                                tint = when {
                                    row.granted -> MaterialTheme.colorScheme.primary
                                    row.required -> MaterialTheme.colorScheme.onErrorContainer
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(row.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            if (!row.required && !row.granted) Text("Optional", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            row.why, style = MaterialTheme.typography.bodySmall,
                            color = if (row.granted || !row.required) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onErrorContainer,
                        )
                        if (!row.granted) {
                            Spacer(Modifier.height(14.dp))
                            SecondaryButton("Grant", row.onFix, Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}
