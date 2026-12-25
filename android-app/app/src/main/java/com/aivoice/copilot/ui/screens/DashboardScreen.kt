package com.aivoice.copilot.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aivoice.copilot.data.local.NotificationEntity
import com.aivoice.copilot.data.prefs.AppSettings
import com.aivoice.copilot.ui.CopilotViewModel
import com.aivoice.copilot.ui.HealthUiState
import com.aivoice.copilot.ui.VoiceQueryState
import com.aivoice.copilot.ui.components.BannerCard
import com.aivoice.copilot.ui.components.EmptyState
import com.aivoice.copilot.ui.components.NotificationAccessCard
import com.aivoice.copilot.ui.components.NotificationCard
import com.aivoice.copilot.ui.components.SectionCard
import com.aivoice.copilot.ui.components.openAccessSettings
import com.aivoice.copilot.ui.components.rememberNotificationAccessState
import com.aivoice.copilot.voice.SpeechUiState

@Composable
fun DashboardScreen(
    viewModel: CopilotViewModel,
    onOpenDigest: () -> Unit
) {
    val context = LocalContext.current
    val notifications by viewModel.notifications.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val pendingCount by viewModel.pendingCount.collectAsStateWithLifecycle()
    val syncing by viewModel.syncing.collectAsStateWithLifecycle()
    val syncMessage by viewModel.syncMessage.collectAsStateWithLifecycle()
    val health by viewModel.health.collectAsStateWithLifecycle()
    val voice by viewModel.voice.collectAsStateWithLifecycle()
    val speech by viewModel.speechState.collectAsStateWithLifecycle()
    val hasAccess by rememberNotificationAccessState()

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.startListening()
        } else {
            viewModel.reportSpeechError("Microphone permission is required for voice commands.")
        }
    }

    fun toggleListening() {
        if (speech is SpeechUiState.Listening) {
            viewModel.stopListening()
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            viewModel.startListening()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            NotificationAccessCard(granted = hasAccess) {
                openAccessSettings(context)
            }
        }
        if (settings.localOnly) {
            item {
                BannerCard(
                    text = "Local-only mode is on. Notifications stay in the on-device Room database and are not uploaded.",
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }
        }
        if (settings.muted) {
            item {
                BannerCard(
                    text = "Notification capture is paused. Voice and digest features still work with saved notifications.",
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item {
            SummaryCard(
                notifications = notifications,
                pendingCount = pendingCount,
                settings = settings,
                health = health,
                syncing = syncing,
                syncMessage = syncMessage,
                onCheckHealth = viewModel::checkHealth,
                onSync = viewModel::syncNow
            )
        }
        item {
            VoiceCommandCard(
                viewModel = viewModel,
                voice = voice,
                speech = speech,
                onToggleListening = ::toggleListening
            )
        }
        if (voice.loading || voice.response != null || voice.error != null) {
            item {
                VoiceResultCard(
                    voice = voice,
                    onOpenDraft = viewModel::openDraft,
                    onToggleRead = viewModel::setRead
                )
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Recent notifications",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onOpenDigest) { Text("Digest") }
                IconButton(onClick = viewModel::syncNow) {
                    Icon(Icons.Default.Refresh, contentDescription = "Sync pending notifications")
                }
            }
        }
        if (notifications.isEmpty()) {
            item {
                EmptyState(
                    "No notifications captured yet. Grant notification access, then notifications that pass your privacy rules will appear here."
                )
            }
        } else {
            items(notifications.take(25), key = { it.localId }) { notification ->
                NotificationCard(
                    notification = notification,
                    onClick = { viewModel.openDraft(notification) },
                    onToggleRead = { viewModel.setRead(notification, !notification.isRead) }
                )
            }
        }
    }
}

@Composable
private fun SummaryCard(
    notifications: List<NotificationEntity>,
    pendingCount: Int,
    settings: AppSettings,
    health: HealthUiState,
    syncing: Boolean,
    syncMessage: String?,
    onCheckHealth: () -> Unit,
    onSync: () -> Unit
) {
    val unread = notifications.count { !it.isRead }
    val high = notifications.count { it.priority == "high" }
    SectionCard(title = "Overview") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            StatTile("Total", notifications.size.toString())
            StatTile("Unread", unread.toString())
            StatTile("High", high.toString())
            StatTile("Pending", pendingCount.toString())
        }
        Text(
            text = "Backend: ${settings.backendUrl}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onCheckHealth,
                enabled = !health.checking
            ) {
                Text(if (health.checking) "Checking..." else "Test connection")
            }
            Button(
                onClick = onSync,
                enabled = !syncing && !settings.localOnly
            ) {
                if (syncing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Syncing...")
                } else {
                    Text("Sync now")
                }
            }
        }
        val healthMessage = health.message
        if (healthMessage != null) {
            val ok = health.ok == true
            Text(
                text = if (ok) "Connected: $healthMessage" else "Offline: $healthMessage",
                style = MaterialTheme.typography.bodySmall,
                color = if (ok) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
            )
        }
        if (syncMessage != null) {
            Text(
                text = syncMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (settings.localOnly) {
            Text(
                text = "Local-only mode blocks uploads and auto-sync.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StatTile(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = value, style = MaterialTheme.typography.titleLarge)
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VoiceCommandCard(
    viewModel: CopilotViewModel,
    voice: VoiceQueryState,
    speech: SpeechUiState,
    onToggleListening: () -> Unit
) {
    var commandText by rememberSaveable { mutableStateOf("") }
    val listening = speech is SpeechUiState.Listening

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Voice commands", style = MaterialTheme.typography.titleMedium)
            Text(
                "Tap the mic and say \"summarize my notifications\" or \"show urgent notifications\".",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(onClick = onToggleListening) {
                    Icon(
                        imageVector = if (listening) Icons.Default.Stop else Icons.Default.Mic,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (listening) "Stop listening" else "Speak command")
                }
                if (voice.loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp
                    )
                }
            }
            when (speech) {
                is SpeechUiState.Listening -> {
                    Text(
                        text = if (speech.partial.isNotBlank()) {
                            "Hearing: ${speech.partial}"
                        } else {
                            "Listening..."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                is SpeechUiState.Result -> {
                    Text(
                        text = "Heard: \"${speech.text}\"",
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                is SpeechUiState.Error -> {
                    Text(
                        text = speech.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                SpeechUiState.Idle -> Unit
            }
            OutlinedTextField(
                value = commandText,
                onValueChange = { commandText = it },
                label = { Text("Or type a command") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        viewModel.submitVoiceQuery(commandText)
                        commandText = ""
                    },
                    enabled = commandText.isNotBlank() && !voice.loading,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Run command")
                }
                OutlinedButton(
                    onClick = {
                        commandText = ""
                        viewModel.clearVoiceQuery()
                    }
                ) {
                    Text("Clear")
                }
            }
        }
    }
}

@Composable
private fun VoiceResultCard(
    voice: VoiceQueryState,
    onOpenDraft: (NotificationEntity) -> Unit,
    onToggleRead: (NotificationEntity, Boolean) -> Unit
) {
    if (voice.loading) return
    SectionCard(title = "Voice result") {
        if (voice.lastQuery != null) {
            Text(
                text = "Command: ${voice.lastQuery}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (voice.response != null) {
            Text(text = voice.response, style = MaterialTheme.typography.bodyMedium)
        }
        if (voice.intent != null) {
            Text(
                text = "Intent: ${voice.intent}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        if (voice.error != null) {
            Text(
                text = voice.error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        if (voice.notifications.isNotEmpty()) {
            Text(
                text = "Matching notifications (${voice.notifications.size})",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            voice.notifications.take(5).forEach { notification ->
                NotificationCard(
                    notification = notification,
                    onClick = { onOpenDraft(notification) },
                    onToggleRead = { onToggleRead(notification, !notification.isRead) }
                )
            }
        }
    }
}
