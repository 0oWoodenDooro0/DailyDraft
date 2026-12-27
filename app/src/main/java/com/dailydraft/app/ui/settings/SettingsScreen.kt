package com.dailydraft.app.ui.settings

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
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailydraft.app.domain.model.ReviewSettings

@Composable
fun SettingsRoute(
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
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
            modifier = Modifier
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

            PrivacyNote()
            Spacer(modifier = Modifier.height(8.dp))
        }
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
                        text = if (uiState.hasSavedApiKey) {
                            "Replace saved API key"
                        } else {
                            "Enter Gemini API key"
                        },
                    )
                },
                placeholder = { Text(text = "AIza...") },
                singleLine = true,
                visualTransformation = if (uiState.apiKeyVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = onToggleApiKeyVisibility) {
                        Icon(
                            imageVector = if (uiState.apiKeyVisible) {
                                Icons.Outlined.VisibilityOff
                            } else {
                                Icons.Outlined.Visibility
                            },
                            contentDescription = if (uiState.apiKeyVisible) {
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
    val containerColor = if (hasSavedApiKey) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = if (hasSavedApiKey) {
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

@Composable
private fun FeedbackBanner(feedback: SettingsFeedback) {
    val containerColor = when (feedback.tone) {
        FeedbackTone.SUCCESS -> MaterialTheme.colorScheme.primaryContainer
        FeedbackTone.ERROR -> MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = when (feedback.tone) {
        FeedbackTone.SUCCESS -> MaterialTheme.colorScheme.onPrimaryContainer
        FeedbackTone.ERROR -> MaterialTheme.colorScheme.error
    }
    val icon = when (feedback.tone) {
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
        modifier = Modifier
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
            text = "Your API key is encrypted on this device with Android Keystore (AES-256-GCM), excluded from backups, and sent only in request headers to Google's Gemini API.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
