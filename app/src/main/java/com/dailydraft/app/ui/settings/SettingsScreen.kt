package com.dailydraft.app.ui.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailydraft.app.data.work.hasPostNotificationsPermission
import com.dailydraft.app.domain.model.TargetBand

@Composable
fun SettingsRoute(
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val notificationPermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            viewModel.onReminderAction(
                if (granted) ReminderAction.EnabledChanged(true) else ReminderAction.PermissionDenied,
            )
        }
    val exportBackupLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            uri?.let { viewModel.onBackupAction(BackupAction.ExportJson(it.toString())) }
        }
    val restoreBackupLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let { viewModel.onBackupAction(BackupAction.SelectFileForRestore(it.toString())) }
        }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.onReminderAction(
            ReminderAction.NotificationPermissionChanged(isGranted = hasPostNotificationsPermission(context)),
        )
    }

    SettingsScreen(
        uiState = uiState,
        onTargetBandSelected = viewModel::onTargetBandSelected,
        onResetAdaptiveDifficulties = viewModel::onResetAdaptiveDifficulties,
        onApiKeyInputChanged = { viewModel.onApiKeyAction(ApiKeyAction.InputChanged(it)) },
        onToggleApiKeyVisibility = { viewModel.onApiKeyAction(ApiKeyAction.ToggleVisibility) },
        onSaveApiKey = { viewModel.onApiKeyAction(ApiKeyAction.Save) },
        onClearApiKey = { viewModel.onApiKeyAction(ApiKeyAction.Clear) },
        onGeneratorModelIdChanged = { viewModel.onModelAction(ModelAction.GeneratorIdChanged(it)) },
        onEvaluatorModelIdChanged = { viewModel.onModelAction(ModelAction.EvaluatorIdChanged(it)) },
        onSaveModels = { viewModel.onModelAction(ModelAction.Save) },
        onResetModelsToDefaults = { viewModel.onModelAction(ModelAction.ResetDefaults) },
        onTestConnection = viewModel::onTestConnection,
        onReminderToggle = { enabled ->
            if (!enabled) {
                viewModel.onReminderAction(ReminderAction.EnabledChanged(false))
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !hasPostNotificationsPermission(context)
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                viewModel.onReminderAction(ReminderAction.EnabledChanged(true))
            }
        },
        onReminderTimeChanged = { hour, minute ->
            viewModel.onReminderAction(ReminderAction.TimeChanged(hour, minute))
        },
        onExportBackupClick = { exportBackupLauncher.launch(viewModel.suggestedBackupFileName()) },
        onRestoreBackupClick = { restoreBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
        onConfirmRestore = { viewModel.onBackupAction(BackupAction.ConfirmRestore) },
        onDismissRestorePreview = { viewModel.onBackupAction(BackupAction.DismissRestorePreview) },
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onTargetBandSelected: (TargetBand) -> Unit,
    onResetAdaptiveDifficulties: () -> Unit,
    onApiKeyInputChanged: (String) -> Unit,
    onToggleApiKeyVisibility: () -> Unit,
    onSaveApiKey: () -> Unit,
    onClearApiKey: () -> Unit,
    onGeneratorModelIdChanged: (String) -> Unit,
    onEvaluatorModelIdChanged: (String) -> Unit,
    onSaveModels: () -> Unit,
    onResetModelsToDefaults: () -> Unit,
    onTestConnection: () -> Unit,
    onReminderToggle: (Boolean) -> Unit,
    onReminderTimeChanged: (hour: Int, minute: Int) -> Unit,
    onExportBackupClick: () -> Unit,
    onRestoreBackupClick: () -> Unit,
    onConfirmRestore: () -> Unit,
    onDismissRestorePreview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(title = { Text(text = "Settings") }) },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            TargetBandCard(
                uiState = uiState,
                onTargetBandSelected = onTargetBandSelected,
                onResetAdaptiveDifficulties = onResetAdaptiveDifficulties,
            )
            ApiKeyCard(
                uiState = uiState,
                onApiKeyInputChanged = onApiKeyInputChanged,
                onToggleApiKeyVisibility = onToggleApiKeyVisibility,
                onSaveApiKey = onSaveApiKey,
                onClearApiKey = onClearApiKey,
            )
            ModelSettingsCard(
                uiState = uiState,
                onGeneratorModelIdChanged = onGeneratorModelIdChanged,
                onEvaluatorModelIdChanged = onEvaluatorModelIdChanged,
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
