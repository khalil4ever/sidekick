package com.sidekick.app.ui.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sidekick.app.update.ReleaseInfo

sealed interface UpdateDialogState {
    data class Prompt(val release: ReleaseInfo) : UpdateDialogState
    data class Downloading(
        val release: ReleaseInfo,
        val percent: Int,
        val statusText: String = "Downloading update..."
    ) : UpdateDialogState
    data class Failed(
        val release: ReleaseInfo,
        val detailMessage: String
    ) : UpdateDialogState
}

@Composable
fun UpdateDialog(
    state: UpdateDialogState,
    onConfirmUpdate: (ReleaseInfo) -> Unit,
    onNotNow: () -> Unit,
    onCancelDownload: () -> Unit,
    onRetryDownload: (ReleaseInfo) -> Unit,
    onDismissFailed: () -> Unit
) {
    when (state) {
        is UpdateDialogState.Prompt -> {
            AlertDialog(
                onDismissRequest = onNotNow,
                title = {
                    Text(
                        text = "Update available (${state.release.tagName})",
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "What's new:",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = state.release.releaseNotes,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = { onConfirmUpdate(state.release) }) {
                        Text("Update")
                    }
                },
                dismissButton = {
                    TextButton(onClick = onNotNow) {
                        Text("Not now")
                    }
                }
            )
        }

        is UpdateDialogState.Downloading -> {
            AlertDialog(
                onDismissRequest = { /* Keep modal open while downloading; user can tap Cancel */ },
                title = {
                    Text(
                        text = "Updating to ${state.release.tagName}",
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = state.statusText,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        LinearProgressIndicator(
                            progress = { state.percent.coerceIn(0, 100) / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "${state.percent.coerceIn(0, 100)}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = onCancelDownload) {
                        Text("Cancel")
                    }
                }
            )
        }

        is UpdateDialogState.Failed -> {
            AlertDialog(
                onDismissRequest = onDismissFailed,
                title = {
                    Text(
                        text = "Download failed",
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Text(
                        text = state.detailMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                confirmButton = {
                    Button(onClick = { onRetryDownload(state.release) }) {
                        Text("Try again")
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissFailed) {
                        Text("Close")
                    }
                }
            )
        }
    }
}
