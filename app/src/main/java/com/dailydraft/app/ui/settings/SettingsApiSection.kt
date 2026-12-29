package com.dailydraft.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.dailydraft.app.domain.model.ReviewSettings

@Composable
internal fun ApiKeyCard(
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
            SettingsCardHeader(icon = Icons.Outlined.Key, title = "Gemini API Key")
            ApiKeyStatusChip(hasSavedApiKey = uiState.hasSavedApiKey)
            ApiKeyInputField(
                value = uiState.apiKeyInput,
                hasSavedApiKey = uiState.hasSavedApiKey,
                visible = uiState.apiKeyVisible,
                onValueChange = onApiKeyInputChanged,
                onToggleVisibility = onToggleApiKeyVisibility,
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
                SettingsFeedbackBanner(feedback = feedback)
            }
        }
    }
}

@Composable
private fun ApiKeyInputField(
    value: String,
    hasSavedApiKey: Boolean,
    visible: Boolean,
    onValueChange: (String) -> Unit,
    onToggleVisibility: () -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = {
            Text(text = if (hasSavedApiKey) "Replace saved API key" else "Enter Gemini API key")
        },
        placeholder = { Text(text = "AIza...") },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = onToggleVisibility) {
                Icon(
                    imageVector = if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = if (visible) "Hide API key" else "Show API key",
                )
            }
        },
    )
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
internal fun ModelSettingsCard(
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
                SettingsFeedbackBanner(feedback = feedback)
            }
        }
    }
}

@Composable
internal fun ConnectionTestCard(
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
                SettingsFeedbackBanner(feedback = feedback)
            }
        }
    }
}
