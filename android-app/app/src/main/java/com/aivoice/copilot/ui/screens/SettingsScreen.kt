package com.aivoice.copilot.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aivoice.copilot.calls.CallScreeningRole
import com.aivoice.copilot.ui.CopilotViewModel
import com.aivoice.copilot.ui.components.BannerCard
import com.aivoice.copilot.ui.components.SectionCard
import com.aivoice.copilot.ui.components.StatusBadge
import com.aivoice.copilot.ui.components.openAccessSettings
import com.aivoice.copilot.ui.components.rememberCallScreeningRoleState
import com.aivoice.copilot.ui.components.rememberNotificationAccessState

@Composable
fun SettingsScreen(viewModel: CopilotViewModel) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val health by viewModel.health.collectAsStateWithLifecycle()
    val pendingCount by viewModel.pendingCount.collectAsStateWithLifecycle()
    val hasAccess by rememberNotificationAccessState()
    val hasCallScreeningRole by rememberCallScreeningRoleState()
    val callScreeningSupported = CallScreeningRole.isSupported(context)
    val screeningRoleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { }

    var backendUrl by remember(settings.backendUrl) { mutableStateOf(settings.backendUrl) }
    var allowlistText by remember(settings.allowlist) {
        mutableStateOf(settings.allowlist.joinToString("\n"))
    }
    var blocklistText by remember(settings.blocklist) {
        mutableStateOf(settings.blocklist.joinToString("\n"))
    }
    var eodSummaryTime by remember(settings.eodSummaryTime) {
        mutableStateOf(settings.eodSummaryTime)
    }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Privacy, backend, and capture preferences",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item {
            BannerCard(
                text = "Privacy first: notification content is processed on-device when local-only mode is enabled, and nothing is sent automatically to any app.",
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                icon = Icons.Default.Lock
            )
        }
        item {
            SectionCard(
                title = "Backend",
                subtitle = "Where synced notifications are sent",
                icon = Icons.Default.Cloud
            ) {
                Text(
                    "Default: http://127.0.0.1:8004. On an Android emulator use http://10.0.2.2:8004 to reach a backend on the host machine.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = backendUrl,
                    onValueChange = { backendUrl = it },
                    label = { Text("Backend base URL") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.saveBackendUrl(backendUrl) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Save URL")
                    }
                    OutlinedButton(
                        onClick = viewModel::checkHealth,
                        enabled = !health.checking,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (health.checking) "Testing..." else "Test")
                    }
                }
                val healthMessage = health.message
                if (healthMessage != null) {
                    val ok = health.ok == true
                    StatusBadge(
                        text = if (ok) "Connected: $healthMessage" else "Failed: $healthMessage",
                        containerColor = if (ok) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.errorContainer
                        },
                        contentColor = if (ok) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onErrorContainer
                        }
                    )
                }
            }
        }
        item {
            SectionCard(
                title = "Privacy",
                subtitle = "Local-only mode and app filtering",
                icon = Icons.Default.Security
            ) {
                ToggleRow(
                    title = "Local-only mode",
                    description = "Keep notifications in the on-device Room database. Disables backend uploads, remote digest, and remote reply drafting.",
                    checked = settings.localOnly,
                    onCheckedChange = viewModel::setLocalOnly
                )
                ToggleRow(
                    title = "Auto-sync captured notifications",
                    description = "Upload newly captured notifications right away when local-only mode is off.",
                    checked = settings.autoSync,
                    onCheckedChange = viewModel::setAutoSync
                )
                ToggleRow(
                    title = "Pause notification capture",
                    description = "Temporarily ignore incoming notifications (voice commands can also mute/unmute).",
                    checked = settings.muted,
                    onCheckedChange = viewModel::setMuted
                )
                Spacer(Modifier.height(2.dp))
                OutlinedTextField(
                    value = allowlistText,
                    onValueChange = { allowlistText = it },
                    label = { Text("App allowlist") },
                    placeholder = { Text("e.g. Messages\nBank") },
                    supportingText = {
                        Text("Comma or newline separated app names or package names. Empty = allow all apps.")
                    },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 5,
                    shape = MaterialTheme.shapes.medium
                )
                OutlinedTextField(
                    value = blocklistText,
                    onValueChange = { blocklistText = it },
                    label = { Text("App blocklist") },
                    placeholder = { Text("e.g. TikTok\ncom.example.promo") },
                    supportingText = {
                        Text("Blocklist takes precedence over the allowlist. Matching is case-insensitive.")
                    },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 5,
                    shape = MaterialTheme.shapes.medium
                )
                Button(
                    onClick = {
                        viewModel.savePrivacyLists(allowlistText, blocklistText)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Save privacy lists")
                }
            }
        }
        item {
            SectionCard(
                title = "Call Screening",
                subtitle = "iPhone-style screening for incoming calls",
                icon = Icons.Default.Call
            ) {
                ToggleRow(
                    title = "Call Screening",
                    description = "Screen incoming calls with QuietMind and allow, silence, or reject callers based on local risk rules.",
                    checked = settings.callScreeningEnabled,
                    onCheckedChange = viewModel::setCallScreeningEnabled
                )
                StatusBadge(
                    text = when {
                        hasCallScreeningRole -> "Call Screening role active"
                        !callScreeningSupported -> "Not supported on this Android version"
                        else -> "Call Screening role required"
                    },
                    containerColor = if (hasCallScreeningRole) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    },
                    contentColor = if (hasCallScreeningRole) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onErrorContainer
                    }
                )
                Text(
                    text = "Android requires QuietMind to hold the Call Screening role before it can screen incoming calls. Screened calls are logged locally on this device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = {
                        val intent = CallScreeningRole.requestIntent(context)
                            ?: CallScreeningRole.openRoleSettings(context)
                        screeningRoleLauncher.launch(intent)
                    },
                    enabled = callScreeningSupported && !hasCallScreeningRole,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (hasCallScreeningRole) {
                            "Call Screening role active"
                        } else {
                            "Enable Call Screening role"
                        }
                    )
                }
            }
        }
        item {
            SectionCard(
                title = "End-of-day summary",
                subtitle = "Daily summary notification time",
                icon = Icons.Default.Schedule
            ) {
                Text(
                    text = "A daily EOD summary notification is scheduled for ${settings.eodSummaryTime}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = eodSummaryTime,
                    onValueChange = { eodSummaryTime = it },
                    label = { Text("EOD summary time (24-hour HH:mm)") },
                    placeholder = { Text("20:00") },
                    supportingText = {
                        Text("Default is 20:00. Use 24-hour time between 00:00 and 23:59.")
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("18:00", "20:00", "22:00").forEach { preset ->
                        OutlinedButton(
                            onClick = { eodSummaryTime = preset },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(preset)
                        }
                    }
                }
                Button(
                    onClick = {
                        if (viewModel.saveEodSummaryTime(eodSummaryTime)) {
                            eodSummaryTime = eodSummaryTime.trim()
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Save EOD summary time")
                }
            }
        }
        item {
            SectionCard(
                title = "Notification access",
                subtitle = "Permission to read incoming notifications",
                icon = Icons.Default.Notifications
            ) {
                StatusBadge(
                    text = if (hasAccess) "Access granted" else "Access required",
                    containerColor = if (hasAccess) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    },
                    contentColor = if (hasAccess) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onErrorContainer
                    }
                )
                Text(
                    text = if (hasAccess) {
                        "Notification access is granted."
                    } else {
                        "Notification access is not granted. The app cannot capture notifications until you enable it."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (hasAccess) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.error
                    }
                )
                Button(
                    onClick = { openAccessSettings(context) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (hasAccess) "Manage notification access" else "Grant notification access")
                }
            }
        }
        item {
            SectionCard(
                title = "Offline queue",
                subtitle = "Pending uploads waiting for the backend",
                icon = Icons.Default.Refresh
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null
                        )
                        Text(
                            text = "$pendingCount notification${if (pendingCount == 1) "" else "s"} waiting to sync.",
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                }
                Text(
                    "Captured notifications are stored in Room first, then uploaded when a backend is reachable. Failed uploads stay queued for retry.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = viewModel::syncNow,
                    enabled = !settings.localOnly,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Retry pending uploads")
                }
            }
        }
        item { Spacer(Modifier.height(4.dp)) }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}
