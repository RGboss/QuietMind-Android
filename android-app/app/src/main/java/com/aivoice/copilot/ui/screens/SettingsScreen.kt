package com.aivoice.copilot.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.aivoice.copilot.ui.CopilotViewModel
import com.aivoice.copilot.ui.components.BannerCard
import com.aivoice.copilot.ui.components.SectionCard
import com.aivoice.copilot.ui.components.openAccessSettings
import com.aivoice.copilot.ui.components.rememberNotificationAccessState

@Composable
fun SettingsScreen(viewModel: CopilotViewModel) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val health by viewModel.health.collectAsStateWithLifecycle()
    val pendingCount by viewModel.pendingCount.collectAsStateWithLifecycle()
    val hasAccess by rememberNotificationAccessState()

    var backendUrl by remember(settings.backendUrl) { mutableStateOf(settings.backendUrl) }
    var allowlistText by remember(settings.allowlist) {
        mutableStateOf(settings.allowlist.joinToString("\n"))
    }
    var blocklistText by remember(settings.blocklist) {
        mutableStateOf(settings.blocklist.joinToString("\n"))
    }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(text = "Settings", style = MaterialTheme.typography.headlineMedium)
        }
        item {
            BannerCard(
                text = "Privacy first: notification content is processed on-device when local-only mode is enabled, and nothing is sent automatically to any app.",
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        item {
            SectionCard(title = "Backend") {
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
                    singleLine = true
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
                    Text(
                        text = if (ok) "Connected: $healthMessage" else "Failed: $healthMessage",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (ok) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                    )
                }
            }
        }
        item {
            SectionCard(title = "Privacy") {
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
                    maxLines = 5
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
                    maxLines = 5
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
            SectionCard(title = "Notification access") {
                Text(
                    text = if (hasAccess) {
                        "Notification access is granted."
                    } else {
                        "Notification access is not granted. The app cannot capture notifications until you enable it."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (hasAccess) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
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
            SectionCard(title = "Offline queue") {
                Text(
                    text = "$pendingCount notification${if (pendingCount == 1) "" else "s"} waiting to sync.",
                    style = MaterialTheme.typography.bodyMedium
                )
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
        item { Spacer(Modifier.width(1.dp)) }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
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
