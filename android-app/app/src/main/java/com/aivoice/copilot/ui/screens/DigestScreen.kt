package com.aivoice.copilot.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aivoice.copilot.data.repository.DigestUiModel
import com.aivoice.copilot.ui.CopilotViewModel
import com.aivoice.copilot.ui.components.EmptyState
import com.aivoice.copilot.ui.components.NotificationCard
import com.aivoice.copilot.ui.components.SectionCard
import com.aivoice.copilot.ui.components.StatusBadge

private val CATEGORIES = listOf("urgent", "finance", "work", "social", "promotions", "system", "other")
private val PRIORITIES = listOf("high", "medium", "low")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DigestScreen(viewModel: CopilotViewModel) {
    val digest by viewModel.digest.collectAsStateWithLifecycle()
    val filters by viewModel.digestFilters.collectAsStateWithLifecycle()
    val loading by viewModel.digestLoading.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.refreshDigest(remoteRefresh = true)
    }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = if (settings.localOnly) "Local digest" else "Notification digest",
                style = MaterialTheme.typography.headlineMedium
            )
        }
        item {
            SectionCard(title = "Filters") {
                Text("Category", style = MaterialTheme.typography.labelSmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = filters.category == null,
                        onClick = { viewModel.setCategoryFilter(null) },
                        label = { Text("All") }
                    )
                    CATEGORIES.forEach { category ->
                        FilterChip(
                            selected = filters.category == category,
                            onClick = {
                                viewModel.setCategoryFilter(
                                    if (filters.category == category) null else category
                                )
                            },
                            label = { Text(category) }
                        )
                    }
                }
                Text("Priority", style = MaterialTheme.typography.labelSmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = filters.priority == null,
                        onClick = { viewModel.setPriorityFilter(null) },
                        label = { Text("All") }
                    )
                    PRIORITIES.forEach { priority ->
                        FilterChip(
                            selected = filters.priority == priority,
                            onClick = {
                                viewModel.setPriorityFilter(
                                    if (filters.priority == priority) null else priority
                                )
                            },
                            label = { Text(priority) }
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = filters.unreadOnly,
                        onClick = { viewModel.setUnreadOnly(!filters.unreadOnly) },
                        label = { Text("Unread only") }
                    )
                    OutlinedButton(onClick = viewModel::clearFilters) {
                        Text("Reset")
                    }
                    Button(
                        onClick = { viewModel.refreshDigest(remoteRefresh = true) },
                        enabled = !loading
                    ) {
                        Text(if (loading) "Refreshing..." else "Refresh")
                    }
                }
            }
        }
        if (loading) {
            item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
        }
        item {
            DigestSummaryCard(digest = digest, localOnly = settings.localOnly)
        }
        if (digest.items.isEmpty()) {
            item { EmptyState("No notifications match the current filters.") }
        } else {
            items(digest.items, key = { it.localId }) { notification ->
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
private fun DigestSummaryCard(digest: DigestUiModel, localOnly: Boolean) {
    SectionCard(title = "Summary") {
        if (digest.summary.isNotBlank()) {
            Text(text = digest.summary, style = MaterialTheme.typography.bodyMedium)
        } else {
            Text(
                text = "No summary yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusBadge(
                if (localOnly) "local only" else if (digest.fromRemote) "backend" else "local",
                MaterialTheme.colorScheme.secondaryContainer,
                MaterialTheme.colorScheme.onSecondaryContainer
            )
            StatusBadge(
                "source: ${digest.summarySource}",
                MaterialTheme.colorScheme.surfaceVariant,
                MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            text = "${digest.total} total · ${digest.unread} unread",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (digest.countsByPriority.isNotEmpty()) {
            Text(
                text = "Priority: " + digest.countsByPriority.entries.joinToString(", ") { "${it.key} ${it.value}" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (digest.countsByCategory.isNotEmpty()) {
            Text(
                text = "Categories: " + digest.countsByCategory.entries.joinToString(", ") { "${it.key} ${it.value}" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        digest.message?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}
