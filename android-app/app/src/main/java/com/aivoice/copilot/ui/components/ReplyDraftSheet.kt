package com.aivoice.copilot.ui.components

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aivoice.copilot.ui.CopilotViewModel

private val TONES = listOf("professional", "friendly", "casual", "concise")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReplyDraftSheet(viewModel: CopilotViewModel) {
    val target by viewModel.draftTarget.collectAsStateWithLifecycle()
    val draftState by viewModel.draftState.collectAsStateWithLifecycle()
    val notification = target ?: return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    var tone by remember(notification.localId) {
        mutableStateOf(draftState.tone.ifBlank { "professional" })
    }
    var contextInput by remember(notification.localId) { mutableStateOf("") }
    var instructions by remember(notification.localId) { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = viewModel::closeDraft,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Reply draft", style = MaterialTheme.typography.titleLarge)
            Text(
                "${notification.appName} · ${notification.title}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "Drafts are never sent automatically. Review the text, then copy or save it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
            Text("Tone", style = MaterialTheme.typography.labelSmall)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TONES.forEach { option ->
                    FilterChip(
                        selected = tone == option,
                        onClick = { tone = option },
                        label = { Text(option) }
                    )
                }
            }
            OutlinedTextField(
                value = contextInput,
                onValueChange = { contextInput = it },
                label = { Text("Optional context") },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 3
            )
            OutlinedTextField(
                value = instructions,
                onValueChange = { instructions = it },
                label = { Text("Optional instructions") },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 3
            )
            Button(
                onClick = { viewModel.generateReplyDraft(tone, contextInput, instructions) },
                enabled = !draftState.loading,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (draftState.loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Generating draft...")
                } else {
                    Text("Generate draft")
                }
            }
            draftState.message?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val draftText = draftState.draft
            if (draftText != null) {
                OutlinedTextField(
                    value = draftText,
                    onValueChange = viewModel::updateDraftText,
                    label = { Text("Draft (editable)") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 4,
                    shape = RoundedCornerShape(12.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = viewModel::saveDraftText,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Save draft")
                    }
                    Button(
                        onClick = {
                            clipboard.setText(AnnotatedString(draftState.draft.orEmpty()))
                            Toast.makeText(context, "Draft copied", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Copy draft")
                    }
                }
                val source = draftState.source
                if (source != null) {
                    val aiNote = if (draftState.usedAi) " · AI assisted" else ""
                    Text(
                        text = "Source: $source$aiNote",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "No send action is available in this app. Copy the draft into the target app to send it manually.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
