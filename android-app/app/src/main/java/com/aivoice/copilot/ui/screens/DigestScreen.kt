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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aivoice.copilot.data.repository.DigestUiModel
import com.aivoice.copilot.ui.CopilotViewModel
import com.aivoice.copilot.ui.components.EmptyState
import com.aivoice.copilot.ui.components.NotificationCard
import com.aivoice.copilot.ui.components.SectionCard
import com.aivoice.copilot.ui.components.StatPill
import com.aivoice.copilot.ui.components.StatusBadge
import com.aivoice.copilot.ui.components.priorityColors
import com.aivoice.copilot.ui.components.priorityDotColor
import com.aivoice.copilot.ui.theme.CyberCyan
import com.aivoice.copilot.ui.theme.ElectricViolet
import com.aivoice.copilot.ui.theme.NeonLime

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
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (settings.localOnly) "Local digest" else "Notification digest",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Summary of your captured notifications",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item {
            SectionCard(
                title = "Filters",
                subtitle = "Narrow down your digest",
                icon = Icons.Default.FilterList
            ) {
                Text(
                    "Category",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
                            label = { Text(category.replaceFirstChar { it.uppercase() }) }
                        )
                    }
                }
                Text(
                    "Priority",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
                            label = { Text(priority.replaceFirstChar { it.uppercase() }) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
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
                        enabled = !loading,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (loading) "Refreshing..." else "Refresh")
                    }
                }
            }
        }
        if (loading) {
            item {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }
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
    val scheme = MaterialTheme.colorScheme
    SectionCard(
        title = "Summary",
        subtitle = "Overview of the filtered set",
        icon = Icons.Default.Info
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatPill(
                emoji = "🗂️",
                label = "Total",
                value = digest.total.toString(),
                accent = ElectricViolet,
                modifier = Modifier.weight(1f)
            )
            StatPill(
                emoji = "🔥",
                label = "Unread",
                value = digest.unread.toString(),
                accent = CyberCyan,
                modifier = Modifier.weight(1f)
            )
            StatPill(
                emoji = "🏷️",
                label = "Categories",
                value = digest.countsByCategory.size.toString(),
                accent = NeonLime,
                modifier = Modifier.weight(1f)
            )
        }
        if (digest.summary.isNotBlank()) {
            Surface(
                color = scheme.surfaceVariant,
                contentColor = scheme.onSurface,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = digest.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(14.dp)
                )
            }
        } else {
            Text(
                text = "No summary yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusBadge(
                if (localOnly) "local only" else if (digest.fromRemote) "backend" else "local",
                scheme.secondaryContainer,
                scheme.onSecondaryContainer
            )
            StatusBadge(
                "source: ${digest.summarySource}",
                scheme.surfaceVariant,
                scheme.onSurfaceVariant
            )
        }
        if (digest.countsByPriority.isNotEmpty()) {
            Text(
                text = "Priority",
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                digest.countsByPriority.entries.forEach { (priority, count) ->
                    val (container, content) = priorityColors(priority)
                    StatusBadge(
                        text = "${priority.replaceFirstChar { it.uppercase() }} $count",
                        containerColor = container,
                        contentColor = content,
                        dotColor = priorityDotColor(priority)
                    )
                }
            }
        }
        if (digest.countsByCategory.isNotEmpty()) {
            Text(
                text = "Categories",
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                digest.countsByCategory.entries.forEach { (category, count) ->
                    StatusBadge(
                        text = "${category.replaceFirstChar { it.uppercase() }} $count",
                        containerColor = scheme.surfaceVariant,
                        contentColor = scheme.onSurfaceVariant
                    )
                }
            }
        }
        digest.message?.let { message ->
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
    }
}

