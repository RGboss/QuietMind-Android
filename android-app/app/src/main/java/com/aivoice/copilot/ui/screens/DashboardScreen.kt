package com.aivoice.copilot.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aivoice.copilot.data.local.NotificationEntity
import com.aivoice.copilot.data.local.ScreenedCallEntity
import com.aivoice.copilot.data.prefs.AppSettings
import com.aivoice.copilot.data.repository.EodSummaryUiModel
import com.aivoice.copilot.data.repository.NextStepUiModel
import com.aivoice.copilot.calls.CallScreeningRole
import com.aivoice.copilot.ui.CopilotViewModel
import com.aivoice.copilot.ui.HealthUiState
import com.aivoice.copilot.ui.VoiceQueryState
import com.aivoice.copilot.ui.components.BannerCard
import com.aivoice.copilot.ui.components.EmptyState
import com.aivoice.copilot.ui.components.NotificationAccessCard
import com.aivoice.copilot.ui.components.NotificationCard
import com.aivoice.copilot.ui.components.SectionCard
import com.aivoice.copilot.ui.components.StatPill
import com.aivoice.copilot.ui.components.StatusBadge
import com.aivoice.copilot.ui.components.openAccessSettings
import com.aivoice.copilot.ui.components.priorityColors
import com.aivoice.copilot.ui.components.priorityDotColor
import com.aivoice.copilot.ui.components.rememberCallLogPermissionState
import com.aivoice.copilot.ui.components.rememberCallScreeningRoleState
import com.aivoice.copilot.ui.components.rememberNotificationAccessState
import com.aivoice.copilot.ui.theme.CyberCyan
import com.aivoice.copilot.ui.theme.ElectricViolet
import com.aivoice.copilot.ui.theme.HeroGradient
import com.aivoice.copilot.ui.theme.NeonLime
import com.aivoice.copilot.ui.theme.PinkHot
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
    val hasCallLogPermission by rememberCallLogPermissionState()
    val hasCallScreeningRole by rememberCallScreeningRoleState()
    val screenedCalls by viewModel.screenedCalls.collectAsStateWithLifecycle()
    val eodSummary by viewModel.eodSummary.collectAsStateWithLifecycle()
    val eodLoading by viewModel.eodLoading.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.refreshEodSummary()
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.startListening()
        } else {
            viewModel.reportSpeechError("Microphone permission is required for voice commands.")
        }
    }
    val callLogPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.refreshEodSummary()
        }
    }
    val screeningRoleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { }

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
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            HeroHeader(
                unread = notifications.count { !it.isRead },
                total = notifications.size,
                localOnly = settings.localOnly,
                hasAccess = hasAccess
            )
        }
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
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    icon = Icons.Default.Lock
                )
            }
        }
        if (settings.muted) {
            item {
                BannerCard(
                    text = "Notification capture is paused. Voice and digest features still work with saved notifications.",
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    icon = Icons.Default.Info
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
            ScreenedCallsCard(
                calls = screenedCalls,
                screeningEnabled = settings.callScreeningEnabled,
                hasRole = hasCallScreeningRole,
                roleSupported = CallScreeningRole.isSupported(context),
                onToggleScreening = viewModel::setCallScreeningEnabled,
                onRequestRole = {
                    val intent = CallScreeningRole.requestIntent(context)
                        ?: CallScreeningRole.openRoleSettings(context)
                    screeningRoleLauncher.launch(intent)
                }
            )
        }
        item {
            EodSummaryCard(
                summary = eodSummary,
                loading = eodLoading,
                hasCallLogPermission = hasCallLogPermission,
                onRefresh = viewModel::refreshEodSummary,
                onRequestCallLogPermission = {
                    callLogPermissionLauncher.launch(Manifest.permission.READ_CALL_LOG)
                }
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
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Recent notifications",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${notifications.size} captured · ${notifications.count { !it.isRead }} unread",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalButton(onClick = onOpenDigest) {
                    Icon(
                        imageVector = Icons.Default.List,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Digest")
                }
                FilledTonalIconButton(onClick = viewModel::syncNow) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Sync pending notifications"
                    )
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
private fun HeroHeader(
    unread: Int,
    total: Int,
    localOnly: Boolean,
    hasAccess: Boolean
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(HeroGradient))
    ) {
        Box(
            modifier = Modifier
                .size(170.dp)
                .clip(RoundedCornerShape(90.dp))
                .background(Color.White.copy(alpha = 0.10f))
                .padding(0.dp)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(text = "✨", fontSize = 20.sp)
                Text(
                    text = "QUIETMIND",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.85f),
                    letterSpacing = 2.sp
                )
            }
            Text(
                text = if (unread > 0) {
                    "You have $unread unread\nnotification${if (unread == 1) "" else "s"}."
                } else {
                    "Your notifications,\ndecoded."
                },
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = Color.White.copy(alpha = 0.18f),
                    contentColor = Color.White,
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        text = if (localOnly) "🔒 Local only" else "☁️ Cloud sync",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
                Surface(
                    color = Color.White.copy(alpha = 0.18f),
                    contentColor = Color.White,
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        text = if (hasAccess) "🟢 Capturing" else "🟠 Access needed",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
                Spacer(Modifier.weight(1f))
                Surface(
                    color = Color.White.copy(alpha = 0.18f),
                    contentColor = Color.White,
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        text = "$total captured",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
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
    val scheme = MaterialTheme.colorScheme
    val unread = notifications.count { !it.isRead }
    val high = notifications.count { it.priority == "high" }
    SectionCard(
        title = "Overview",
        subtitle = "Capture and sync status",
        icon = Icons.Default.Notifications
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatPill(
                emoji = "🗂️",
                label = "Total",
                value = notifications.size.toString(),
                accent = ElectricViolet,
                modifier = Modifier.weight(1f)
            )
            StatPill(
                emoji = "🔥",
                label = "Unread",
                value = unread.toString(),
                accent = CyberCyan,
                modifier = Modifier.weight(1f)
            )
            StatPill(
                emoji = "⚡",
                label = "High",
                value = high.toString(),
                accent = NeonLime,
                modifier = Modifier.weight(1f)
            )
            StatPill(
                emoji = "⏳",
                label = "Pending",
                value = pendingCount.toString(),
                accent = PinkHot,
                modifier = Modifier.weight(1f)
            )
        }
        Surface(
            color = scheme.surfaceVariant,
            contentColor = scheme.onSurfaceVariant,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "Backend: ${settings.backendUrl}",
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onCheckHealth,
                enabled = !health.checking,
                modifier = Modifier.weight(1f)
            ) {
                Text(if (health.checking) "Checking..." else "Test connection")
            }
            Button(
                onClick = onSync,
                enabled = !syncing && !settings.localOnly,
                modifier = Modifier.weight(1f)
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
            StatusBadge(
                text = if (ok) "Connected: $healthMessage" else "Offline: $healthMessage",
                containerColor = if (ok) scheme.secondaryContainer else scheme.errorContainer,
                contentColor = if (ok) scheme.onSecondaryContainer else scheme.onErrorContainer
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
private fun EodSummaryCard(
    summary: EodSummaryUiModel,
    loading: Boolean,
    hasCallLogPermission: Boolean,
    onRefresh: () -> Unit,
    onRequestCallLogPermission: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    SectionCard(
        title = "EOD Summary & Next Steps",
        subtitle = "End-of-day recap and prioritized follow-ups",
        icon = Icons.Default.Info
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusBadge(
                text = if (summary.fromRemote) "backend" else "local",
                containerColor = scheme.secondaryContainer,
                contentColor = scheme.onSecondaryContainer
            )
            StatusBadge(
                text = "source: ${summary.source}",
                containerColor = scheme.surfaceVariant,
                contentColor = scheme.onSurfaceVariant
            )
            if (summary.usedAi) {
                StatusBadge(
                    text = "AI",
                    containerColor = scheme.tertiaryContainer,
                    contentColor = scheme.onTertiaryContainer
                )
            }
        }
        if (loading) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp
                )
                Text(
                    text = "Building your end-of-day summary...",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
        }
        Surface(
            color = scheme.surfaceVariant,
            contentColor = scheme.onSurface,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = summary.summary.ifBlank {
                    if (loading) "Loading summary..." else "No EOD summary yet."
                },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(14.dp)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatPill(
                emoji = "🗂️",
                label = "Today",
                value = summary.totalNotifications.toString(),
                accent = ElectricViolet,
                modifier = Modifier.weight(1f)
            )
            StatPill(
                emoji = "🔥",
                label = "Unread",
                value = summary.unread.toString(),
                accent = CyberCyan,
                modifier = Modifier.weight(1f)
            )
            StatPill(
                emoji = "📞",
                label = "Calls",
                value = summary.callLogsCount.toString(),
                accent = NeonLime,
                modifier = Modifier.weight(1f)
            )
        }
        Text(
            text = "Next steps",
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurfaceVariant
        )
        if (summary.nextSteps.isEmpty()) {
            Text(
                text = if (summary.totalNotifications == 0 && summary.callLogsCount == 0) {
                    "Nothing pending — you're all caught up."
                } else {
                    "No prioritized next steps yet."
                },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        } else {
            summary.nextSteps.take(6).forEach { step ->
                NextStepRow(step)
            }
        }
        summary.message?.let { message ->
            Surface(
                color = scheme.errorContainer,
                contentColor = scheme.onErrorContainer,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onRefresh,
                enabled = !loading,
                modifier = Modifier.weight(1f)
            ) {
                Text(if (loading) "Refreshing..." else "Refresh EOD")
            }
            OutlinedButton(
                onClick = onRequestCallLogPermission,
                enabled = !hasCallLogPermission,
                modifier = Modifier.weight(1f)
            ) {
                Text(if (hasCallLogPermission) "Call logs on" else "Allow call logs")
            }
        }
        Text(
            text = if (hasCallLogPermission) {
                "Recent call logs are included in the EOD summary."
            } else {
                "Grant call log permission to include recent calls in the EOD summary."
            },
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
    }
}

@Composable
private fun NextStepRow(step: NextStepUiModel) {
    val scheme = MaterialTheme.colorScheme
    val (container, content) = priorityColors(step.priority)
    Surface(
        color = scheme.surfaceVariant.copy(alpha = 0.65f),
        contentColor = scheme.onSurface,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusBadge(
                    text = step.priority.uppercase(),
                    containerColor = container,
                    contentColor = content,
                    dotColor = priorityDotColor(step.priority)
                )
                Text(
                    text = step.action,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
            }
            if (step.reason.isNotBlank()) {
                Text(
                    text = step.reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun VoiceCommandCard(
    viewModel: CopilotViewModel,
    voice: VoiceQueryState,
    speech: SpeechUiState,
    onToggleListening: () -> Unit
) {
    var commandText by rememberSaveable { mutableStateOf("") }
    val listening = speech is SpeechUiState.Listening

    SectionCard(
        title = "Voice commands",
        subtitle = "Ask by voice or type a command",
        icon = Icons.Default.Mic
    ) {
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
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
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
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (speech.partial.isNotBlank()) {
                            "Hearing: ${speech.partial}"
                        } else {
                            "Listening..."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            is SpeechUiState.Result -> {
                Text(
                    text = "Heard: \"${speech.text}\"",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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

@Composable
private fun VoiceResultCard(
    voice: VoiceQueryState,
    onOpenDraft: (NotificationEntity) -> Unit,
    onToggleRead: (NotificationEntity, Boolean) -> Unit
) {
    if (voice.loading) return
    SectionCard(title = "Voice result", icon = Icons.Default.Info) {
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
            StatusBadge(
                text = "Intent: ${voice.intent}",
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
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
                style = MaterialTheme.typography.labelMedium,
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


@Composable
private fun ScreenedCallsCard(
    calls: List<ScreenedCallEntity>,
    screeningEnabled: Boolean,
    hasRole: Boolean,
    roleSupported: Boolean,
    onToggleScreening: (Boolean) -> Unit,
    onRequestRole: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val rejected = calls.count { it.screeningAction == "reject" }
    val silenced = calls.count { it.screeningAction == "silence" }
    SectionCard(
        title = "Screened Calls",
        subtitle = "iPhone-style call screening activity",
        icon = Icons.Default.Call
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusBadge(
                text = if (hasRole) "Role active" else if (roleSupported) "Role needed" else "Unsupported",
                containerColor = if (hasRole) scheme.secondaryContainer else scheme.errorContainer,
                contentColor = if (hasRole) scheme.onSecondaryContainer else scheme.onErrorContainer
            )
            StatusBadge(
                text = if (screeningEnabled) "Screening on" else "Screening off",
                containerColor = if (screeningEnabled) scheme.primaryContainer else scheme.surfaceVariant,
                contentColor = if (screeningEnabled) scheme.onPrimaryContainer else scheme.onSurfaceVariant
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatPill(
                emoji = "📞",
                label = "Screened",
                value = calls.size.toString(),
                accent = CyberCyan,
                modifier = Modifier.weight(1f)
            )
            StatPill(
                emoji = "🔕",
                label = "Silenced",
                value = silenced.toString(),
                accent = NeonLime,
                modifier = Modifier.weight(1f)
            )
            StatPill(
                emoji = "⛔",
                label = "Rejected",
                value = rejected.toString(),
                accent = PinkHot,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { onToggleScreening(!screeningEnabled) },
                modifier = Modifier.weight(1f)
            ) {
                Text(if (screeningEnabled) "Turn screening off" else "Turn screening on")
            }
            OutlinedButton(
                onClick = onRequestRole,
                enabled = roleSupported && !hasRole,
                modifier = Modifier.weight(1f)
            ) {
                Text(if (hasRole) "Role active" else "Enable role")
            }
        }
        if (calls.isEmpty()) {
            Text(
                text = if (hasRole) {
                    "No calls screened yet. Incoming calls will be screened locally."
                } else {
                    "Enable the Call Screening role to screen incoming calls on this device."
                },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        } else {
            calls.take(5).forEach { call ->
                ScreenedCallRow(call)
            }
        }
    }
}

@Composable
private fun ScreenedCallRow(call: ScreenedCallEntity) {
    val scheme = MaterialTheme.colorScheme
    val (container, content) = when (call.screeningAction) {
        "reject" -> scheme.errorContainer to scheme.onErrorContainer
        "silence" -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        else -> scheme.secondaryContainer to scheme.onSecondaryContainer
    }
    Surface(
        color = scheme.surfaceVariant.copy(alpha = 0.65f),
        contentColor = scheme.onSurface,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusBadge(
                    text = call.screeningAction.uppercase(),
                    containerColor = container,
                    contentColor = content
                )
                Text(
                    text = call.callerName.ifBlank { "Unknown caller" },
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                StatusBadge(
                    text = call.riskLevel,
                    containerColor = scheme.surfaceVariant,
                    contentColor = scheme.onSurfaceVariant
                )
            }
            Text(
                text = call.callerNumber.ifBlank { "Unknown number" },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
            if (call.suggestedReply.isNotBlank()) {
                Text(
                    text = "Suggested reply: ${call.suggestedReply}",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
        }
    }
}
