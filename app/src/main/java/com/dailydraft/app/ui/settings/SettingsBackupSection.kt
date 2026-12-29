package com.dailydraft.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun DataAndBackupCard(
    uiState: SettingsUiState,
    onExportBackupClick: () -> Unit,
    onRestoreBackupClick: () -> Unit,
    onExportDiaryTextClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsCardHeader(icon = Icons.Outlined.Backup, title = "Data & Backup")
            Text(
                text =
                    "Export all entries, reviews, vocabulary, weekly digests, and preferences as JSON, " +
                        "or save your diary as plain text. Your Gemini API key is never included in backups.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            BackupActionButtons(
                enabled = !uiState.isBackupBusy,
                onExportBackupClick = onExportBackupClick,
                onRestoreBackupClick = onRestoreBackupClick,
                onExportDiaryTextClick = onExportDiaryTextClick,
            )

            if (uiState.isBackupBusy) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Text(
                        text = "Processing file...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            uiState.backupFeedback?.let { feedback ->
                SettingsFeedbackBanner(feedback = feedback)
            }
        }
    }
}

@Composable
private fun BackupActionButtons(
    enabled: Boolean,
    onExportBackupClick: () -> Unit,
    onRestoreBackupClick: () -> Unit,
    onExportDiaryTextClick: () -> Unit,
) {
    Button(
        onClick = onExportBackupClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(
            imageVector = Icons.Outlined.Backup,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = "Export Local Backup (.json)")
    }

    OutlinedButton(
        onClick = onRestoreBackupClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(
            imageVector = Icons.Outlined.Restore,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = "Restore from Backup (.json)")
    }

    OutlinedButton(
        onClick = onExportDiaryTextClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(
            imageVector = Icons.Outlined.Description,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = "Export Diary as Text (.txt)")
    }
}

@Composable
internal fun RestoreConfirmationDialog(
    preview: BackupRestorePreview,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val summary = preview.summary
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "Restore local backup?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "This backup contains:",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(text = "Diary entries: ${summary.entryCount}", style = MaterialTheme.typography.bodySmall)
                        Text(text = "Reviews: ${summary.reviewCount}", style = MaterialTheme.typography.bodySmall)
                        Text(
                            text = "Vocabulary items: ${summary.vocabularyCount}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = "Weekly digests: ${summary.weeklyDigestCount}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Text(
                    text =
                        "All existing local data will be replaced atomically. " +
                            "Your Gemini API key is NOT included in backups and will remain unchanged on this device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text(text = "Replace & Restore")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Cancel")
            }
        },
    )
}
