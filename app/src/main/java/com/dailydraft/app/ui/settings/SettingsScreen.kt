package com.dailydraft.app.ui.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailydraft.app.data.work.hasPostNotificationsPermission
import com.dailydraft.app.domain.model.ReviewSettings

@Composable
fun SettingsRoute(
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val notificationPermissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) { granted ->
            if (granted) {
                viewModel.onReminderEnabledChanged(true)
            } else {
                viewModel.onReminderPermissionDenied()
            }
        }
    val exportBackupLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("application/json"),
        ) { uri ->
            if (uri != null) {
                viewModel.onExportBackup(uri.toString())
            }
        }
    val restoreBackupLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) {
                viewModel.onBackupFileSelectedForRestore(uri.toString())
            }
        }
    val exportDiaryTextLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("text/plain"),
        ) { uri ->
            if (uri != null) {
                viewModel.onExportPlainTextDiary(uri.toString())
            }
        }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.onNotificationPermissionStatusChanged(
            isGranted = hasPostNotificationsPermission(context),
        )
    }

    SettingsScreen(
        uiState = uiState,
        onApiKeyInputChanged = viewModel::onApiKeyInputChanged,
        onToggleApiKeyVisibility = viewModel::onToggleApiKeyVisibility,
        onSaveApiKey = viewModel::onSaveApiKey,
        onClearApiKey = viewModel::onClearApiKey,
        onStandardModelIdChanged = viewModel::onStandardModelIdChanged,
        onDeeperModelIdChanged = viewModel::onDeeperModelIdChanged,
        onSaveModels = viewModel::onSaveModels,
        onResetModelsToDefaults = viewModel::onResetModelsToDefaults,
        onTestConnection = viewModel::onTestConnection,
        onReminderToggle = { enabled ->
            if (!enabled) {
                viewModel.onReminderEnabledChanged(false)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !hasPostNotificationsPermission(context)
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                viewModel.onReminderEnabledChanged(true)
            }
        },
        onReminderTimeChanged = viewModel::onReminderTimeChanged,
        onExportBackupClick = {
            exportBackupLauncher.launch(viewModel.suggestedBackupFileName())
        },
        onRestoreBackupClick = {
            restoreBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        },
        onExportDiaryTextClick = {
            exportDiaryTextLauncher.launch(viewModel.suggestedDiaryTextFileName())
        },
        onConfirmRestore = viewModel::onConfirmRestore,
        onDismissRestorePreview = viewModel::onDismissRestorePreview,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onApiKeyInputChanged: (String) -> Unit,
    onToggleApiKeyVisibility: () -> Unit,
    onSaveApiKey: () -> Unit,
    onClearApiKey: () -> Unit,
    onStandardModelIdChanged: (String) -> Unit,
    onDeeperModelIdChanged: (String) -> Unit,
    onSaveModels: () -> Unit,
    onResetModelsToDefaults: () -> Unit,
    onTestConnection: () -> Unit,
    onReminderToggle: (Boolean) -> Unit,
    onReminderTimeChanged: (hour: Int, minute: Int) -> Unit,
    onExportBackupClick: () -> Unit,
    onRestoreBackupClick: () -> Unit,
    onExportDiaryTextClick: () -> Unit,
    onConfirmRestore: () -> Unit,
    onDismissRestorePreview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(text = "Settings") },
            )
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ApiKeyCard(
                uiState = uiState,
                onApiKeyInputChanged = onApiKeyInputChanged,
                onToggleApiKeyVisibility = onToggleApiKeyVisibility,
                onSaveApiKey = onSaveApiKey,
                onClearApiKey = onClearApiKey,
            )

            ModelSettingsCard(
                uiState = uiState,
                onStandardModelIdChanged = onStandardModelIdChanged,
                onDeeperModelIdChanged = onDeeperModelIdChanged,
                onSaveModels = onSaveModels,
                onResetModelsToDefaults = onResetModelsToDefaults,
            )

            ConnectionTestCard(
                uiState = uiState,
                onTestConnection = onTestConnection,
            )

            DailyReminderCard(
                uiState = uiState,
                onReminderToggle = onReminderToggle,
                onReminderTimeChanged = onReminderTimeChanged,
            )

            DataAndBackupCard(
                uiState = uiState,
                onExportBackupClick = onExportBackupClick,
                onRestoreBackupClick = onRestoreBackupClick,
                onExportDiaryTextClick = onExportDiaryTextClick,
            )

            PrivacyNote()
            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    uiState.pendingRestorePreview?.let { preview ->
        RestoreConfirmationDialog(
            preview = preview,
            onConfirm = onConfirmRestore,
            onDismiss = onDismissRestorePreview,
        )
    }
}

@Composable
private fun ApiKeyCard(
    uiState: SettingsUiState,
    onApiKeyInputChanged: (String) -> Unit,
    onToggleApiKeyVisibility: () -> Unit,
    onSaveApiKey: () -> Unit,
    onClearApiKey: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Key,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Gemini API Key",
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            ApiKeyStatusChip(hasSavedApiKey = uiState.hasSavedApiKey)

            OutlinedTextField(
                value = uiState.apiKeyInput,
                onValueChange = onApiKeyInputChanged,
                modifier = Modifier.fillMaxWidth(),
                label = {
                    Text(
                        text =
                            if (uiState.hasSavedApiKey) {
                                "Replace saved API key"
                            } else {
                                "Enter Gemini API key"
                            },
                    )
                },
                placeholder = { Text(text = "AIza...") },
                singleLine = true,
                visualTransformation =
                    if (uiState.apiKeyVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = onToggleApiKeyVisibility) {
                        Icon(
                            imageVector =
                                if (uiState.apiKeyVisible) {
                                    Icons.Outlined.VisibilityOff
                                } else {
                                    Icons.Outlined.Visibility
                                },
                            contentDescription =
                                if (uiState.apiKeyVisible) {
                                    "Hide API key"
                                } else {
                                    "Show API key"
                                },
                        )
                    }
                },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = onSaveApiKey) {
                    Text(text = if (uiState.hasSavedApiKey) "Update Key" else "Save Key")
                }
                OutlinedButton(
                    onClick = onClearApiKey,
                    enabled = uiState.hasSavedApiKey,
                ) {
                    Text(text = "Clear")
                }
            }

            uiState.apiKeyFeedback?.let { feedback ->
                FeedbackBanner(feedback = feedback)
            }
        }
    }
}

@Composable
private fun ApiKeyStatusChip(hasSavedApiKey: Boolean) {
    val containerColor =
        if (hasSavedApiKey) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        }
    val contentColor =
        if (hasSavedApiKey) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = MaterialTheme.shapes.small,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = if (hasSavedApiKey) Icons.Outlined.CheckCircle else Icons.Outlined.Lock,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = if (hasSavedApiKey) "API key saved securely" else "No API key saved",
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun ModelSettingsCard(
    uiState: SettingsUiState,
    onStandardModelIdChanged: (String) -> Unit,
    onDeeperModelIdChanged: (String) -> Unit,
    onSaveModels: () -> Unit,
    onResetModelsToDefaults: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Review Models",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = "Override Gemini 3 model IDs if Google updates or rate-limits a preview model.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
                value = uiState.standardModelId,
                onValueChange = onStandardModelIdChanged,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(text = "Standard model (LOW thinking)") },
                supportingText = { Text(text = "Default: ${ReviewSettings.DEFAULT_STANDARD_MODEL_ID}") },
                singleLine = true,
            )

            OutlinedTextField(
                value = uiState.deeperModelId,
                onValueChange = onDeeperModelIdChanged,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(text = "Deeper model (HIGH thinking)") },
                supportingText = { Text(text = "Default: ${ReviewSettings.DEFAULT_DEEPER_MODEL_ID}") },
                singleLine = true,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(onClick = onSaveModels) {
                    Text(text = "Save Models")
                }
                TextButton(onClick = onResetModelsToDefaults) {
                    Text(text = "Reset Defaults")
                }
            }

            uiState.modelFeedback?.let { feedback ->
                FeedbackBanner(feedback = feedback)
            }
        }
    }
}

@Composable
private fun ConnectionTestCard(
    uiState: SettingsUiState,
    onTestConnection: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Connectivity",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = "Send a minimal JSON probe to verify your API key and configured Standard and Deeper models.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedButton(
                onClick = onTestConnection,
                enabled = !uiState.isTestingConnection,
            ) {
                if (uiState.isTestingConnection) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "Testing...")
                } else {
                    Text(text = "Test Connection")
                }
            }

            uiState.connectionTestFeedback?.let { feedback ->
                FeedbackBanner(feedback = feedback)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DailyReminderCard(
    uiState: SettingsUiState,
    onReminderToggle: (Boolean) -> Unit,
    onReminderTimeChanged: (hour: Int, minute: Int) -> Unit,
) {
    var showTimePicker by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.NotificationsActive,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Daily Reminder",
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier =
                        Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "Daily writing reminder",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "Only reminds you if you haven't written today",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = uiState.reminderEnabled,
                    onCheckedChange = onReminderToggle,
                )
            }

            Surface(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable { showTimePicker = true },
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.small,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Schedule,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "Reminder time",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Text(
                        text = uiState.reminderTimeFormatted,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            if (uiState.showReminderPermissionWarning) {
                FeedbackBanner(
                    feedback =
                        SettingsFeedback(
                            message =
                                "Notifications are blocked in Android settings — " +
                                    "enable them to receive daily reminders.",
                            tone = FeedbackTone.ERROR,
                        ),
                )
            }

            uiState.reminderFeedback?.let { feedback ->
                FeedbackBanner(feedback = feedback)
            }
        }
    }

    if (showTimePicker) {
        val timePickerState =
            rememberTimePickerState(
                initialHour = uiState.reminderHour,
                initialMinute = uiState.reminderMinute,
                is24Hour = true,
            )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text(text = "Reminder time") },
            text = {
                TimePicker(state = timePickerState)
            },
            confirmButton = {
                Button(
                    onClick = {
                        showTimePicker = false
                        onReminderTimeChanged(timePickerState.hour, timePickerState.minute)
                    },
                ) {
                    Text(text = "Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) {
                    Text(text = "Cancel")
                }
            },
        )
    }
}

@Composable
private fun DataAndBackupCard(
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Backup,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Data & Backup",
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            Text(
                text =
                    "Export all entries, reviews, vocabulary, weekly digests, and preferences as JSON, " +
                        "or save your diary as plain text. Your Gemini API key is never included in backups.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Button(
                onClick = onExportBackupClick,
                enabled = !uiState.isBackupBusy,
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
                enabled = !uiState.isBackupBusy,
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
                enabled = !uiState.isBackupBusy,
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
                FeedbackBanner(feedback = feedback)
            }
        }
    }
}

@Composable
private fun RestoreConfirmationDialog(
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

@Composable
private fun FeedbackBanner(feedback: SettingsFeedback) {
    val containerColor =
        when (feedback.tone) {
            FeedbackTone.SUCCESS -> MaterialTheme.colorScheme.primaryContainer
            FeedbackTone.ERROR -> MaterialTheme.colorScheme.errorContainer
        }
    val contentColor =
        when (feedback.tone) {
            FeedbackTone.SUCCESS -> MaterialTheme.colorScheme.onPrimaryContainer
            FeedbackTone.ERROR -> MaterialTheme.colorScheme.error
        }
    val icon =
        when (feedback.tone) {
            FeedbackTone.SUCCESS -> Icons.Outlined.CheckCircle
            FeedbackTone.ERROR -> Icons.Outlined.ErrorOutline
        }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = containerColor,
        contentColor = contentColor,
        shape = MaterialTheme.shapes.small,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = feedback.message,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun PrivacyNote() {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Lock,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text =
                "Your API key is encrypted on this device with Android Keystore (AES-256-GCM), " +
                    "excluded from backups, and sent only in request headers to Google's Gemini API.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
