package com.dailydraft.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailydraft.app.domain.model.ConnectionTestResult
import com.dailydraft.app.domain.model.ReminderSettings
import com.dailydraft.app.domain.model.ReviewAiError
import com.dailydraft.app.domain.model.ReviewSettings
import com.dailydraft.app.domain.reminder.DailyReminderScheduler
import com.dailydraft.app.domain.repository.ApiKeyStore
import com.dailydraft.app.domain.repository.ModelSettingsRepository
import com.dailydraft.app.domain.repository.ReminderSettingsRepository
import com.dailydraft.app.domain.review.ApiKeyRedactor
import com.dailydraft.app.domain.review.ReviewAiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val apiKeyStore: ApiKeyStore,
    private val modelSettingsRepository: ModelSettingsRepository,
    private val reviewAiClient: ReviewAiClient,
    private val reminderSettingsRepository: ReminderSettingsRepository,
    private val dailyReminderScheduler: DailyReminderScheduler,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        run {
            val modelSettings = modelSettingsRepository.getSettings()
            val reminderSettings = reminderSettingsRepository.getReminderSettings()
            SettingsUiState(
                hasSavedApiKey = apiKeyStore.hasApiKey(),
                apiKeyInput = "",
                standardModelId = modelSettings.standardModelId,
                deeperModelId = modelSettings.deeperModelId,
                reminderEnabled = reminderSettings.enabled,
                reminderHour = reminderSettings.hour,
                reminderMinute = reminderSettings.minute,
            )
        },
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    fun onApiKeyInputChanged(value: String) {
        _uiState.update {
            it.copy(
                apiKeyInput = value,
                apiKeyFeedback = null,
            )
        }
    }

    fun onToggleApiKeyVisibility() {
        _uiState.update { it.copy(apiKeyVisible = !it.apiKeyVisible) }
    }

    fun onSaveApiKey() {
        val rawInput = _uiState.value.apiKeyInput
        val result = apiKeyStore.saveApiKey(rawInput)
        result.fold(
            onSuccess = {
                _uiState.update {
                    it.copy(
                        hasSavedApiKey = true,
                        apiKeyInput = "",
                        apiKeyVisible = false,
                        apiKeyFeedback = SettingsFeedback(
                            message = "API key encrypted and saved locally.",
                            tone = FeedbackTone.SUCCESS,
                        ),
                        connectionTestFeedback = null,
                    )
                }
            },
            onFailure = { error ->
                val message = sanitize(error.message ?: "API key could not be saved.", rawInput.trim())
                _uiState.update {
                    it.copy(
                        apiKeyFeedback = SettingsFeedback(
                            message = message,
                            tone = FeedbackTone.ERROR,
                        ),
                    )
                }
            },
        )
    }

    fun onClearApiKey() {
        apiKeyStore.clearApiKey()
        _uiState.update {
            it.copy(
                hasSavedApiKey = false,
                apiKeyInput = "",
                apiKeyVisible = false,
                apiKeyFeedback = SettingsFeedback(
                    message = "API key cleared from this device.",
                    tone = FeedbackTone.SUCCESS,
                ),
                connectionTestFeedback = null,
            )
        }
    }

    fun onStandardModelIdChanged(value: String) {
        _uiState.update {
            it.copy(
                standardModelId = value,
                modelFeedback = null,
            )
        }
    }

    fun onDeeperModelIdChanged(value: String) {
        _uiState.update {
            it.copy(
                deeperModelId = value,
                modelFeedback = null,
            )
        }
    }

    fun onSaveModels() {
        val state = _uiState.value
        val result = modelSettingsRepository.saveSettings(
            standardModelId = state.standardModelId,
            deeperModelId = state.deeperModelId,
        )
        result.fold(
            onSuccess = { saved ->
                _uiState.update {
                    it.copy(
                        standardModelId = saved.standardModelId,
                        deeperModelId = saved.deeperModelId,
                        modelFeedback = SettingsFeedback(
                            message = "Model settings saved.",
                            tone = FeedbackTone.SUCCESS,
                        ),
                        connectionTestFeedback = null,
                    )
                }
            },
            onFailure = { error ->
                _uiState.update {
                    it.copy(
                        modelFeedback = SettingsFeedback(
                            message = error.message ?: "Invalid model settings.",
                            tone = FeedbackTone.ERROR,
                        ),
                    )
                }
            },
        )
    }

    fun onResetModelsToDefaults() {
        val defaults = modelSettingsRepository.resetToDefaults()
        _uiState.update {
            it.copy(
                standardModelId = defaults.standardModelId,
                deeperModelId = defaults.deeperModelId,
                modelFeedback = SettingsFeedback(
                    message = "Models reset to defaults.",
                    tone = FeedbackTone.SUCCESS,
                ),
                connectionTestFeedback = null,
            )
        }
    }

    fun onTestConnection() {
        val currentState = _uiState.value
        if (currentState.isTestingConnection) return

        val candidateKey = currentState.apiKeyInput.trim().ifEmpty {
            apiKeyStore.getApiKey()?.trim().orEmpty()
        }
        if (candidateKey.isEmpty()) {
            _uiState.update {
                it.copy(
                    connectionTestFeedback = SettingsFeedback(
                        message = ReviewAiError.MissingApiKey.userMessage,
                        tone = FeedbackTone.ERROR,
                    ),
                )
            }
            return
        }

        val standardModel = currentState.standardModelId.trim()
        val deeperModel = currentState.deeperModelId.trim()
        if (!ReviewSettings.isValidModelId(standardModel)) {
            _uiState.update {
                it.copy(
                    connectionTestFeedback = SettingsFeedback(
                        message = "Standard model: ${ReviewAiError.InvalidModel(standardModel).userMessage}",
                        tone = FeedbackTone.ERROR,
                    ),
                )
            }
            return
        }
        if (!ReviewSettings.isValidModelId(deeperModel)) {
            _uiState.update {
                it.copy(
                    connectionTestFeedback = SettingsFeedback(
                        message = "Deeper model: ${ReviewAiError.InvalidModel(deeperModel).userMessage}",
                        tone = FeedbackTone.ERROR,
                    ),
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isTestingConnection = true,
                    connectionTestFeedback = null,
                )
            }

            val standardResult = reviewAiClient.testConnection(candidateKey, standardModel)
            val feedback = when (standardResult) {
                is ConnectionTestResult.Failure -> SettingsFeedback(
                    message = "Standard model (${standardModel}): ${sanitize(standardResult.error.userMessage, candidateKey)}",
                    tone = FeedbackTone.ERROR,
                )
                is ConnectionTestResult.Success -> {
                    if (deeperModel == standardModel) {
                        SettingsFeedback(
                            message = "Connected to ${standardResult.modelId} (${standardResult.latencyMs} ms).",
                            tone = FeedbackTone.SUCCESS,
                        )
                    } else {
                        when (val deeperResult = reviewAiClient.testConnection(candidateKey, deeperModel)) {
                            is ConnectionTestResult.Failure -> SettingsFeedback(
                                message = "Deeper model (${deeperModel}): ${sanitize(deeperResult.error.userMessage, candidateKey)}",
                                tone = FeedbackTone.ERROR,
                            )
                            is ConnectionTestResult.Success -> SettingsFeedback(
                                message = "Connected: Standard ${standardResult.modelId} (${standardResult.latencyMs} ms), Deeper ${deeperResult.modelId} (${deeperResult.latencyMs} ms).",
                                tone = FeedbackTone.SUCCESS,
                            )
                        }
                    }
                }
            }

            _uiState.update {
                it.copy(
                    isTestingConnection = false,
                    connectionTestFeedback = feedback,
                )
            }
        }
    }

    fun onReminderEnabledChanged(enabled: Boolean) {
        val current = _uiState.value
        val updated = ReminderSettings(
            enabled = enabled,
            hour = current.reminderHour,
            minute = current.reminderMinute,
        )
        reminderSettingsRepository.saveReminderSettings(updated)
        if (enabled) {
            dailyReminderScheduler.scheduleNext(updated)
        } else {
            dailyReminderScheduler.cancel()
        }
        _uiState.update {
            it.copy(
                reminderEnabled = updated.enabled,
                showReminderPermissionWarning = if (enabled) false else it.showReminderPermissionWarning,
                reminderFeedback = SettingsFeedback(
                    message = if (enabled) {
                        "Daily reminder scheduled for ${updated.formattedTime()}."
                    } else {
                        "Daily reminder turned off."
                    },
                    tone = FeedbackTone.SUCCESS,
                ),
            )
        }
    }

    fun onReminderPermissionDenied() {
        val current = _uiState.value
        val disabled = ReminderSettings(
            enabled = false,
            hour = current.reminderHour,
            minute = current.reminderMinute,
        )
        reminderSettingsRepository.saveReminderSettings(disabled)
        dailyReminderScheduler.cancel()
        _uiState.update {
            it.copy(
                reminderEnabled = false,
                showReminderPermissionWarning = true,
                reminderFeedback = null,
            )
        }
    }

    fun onNotificationPermissionStatusChanged(isGranted: Boolean) {
        if (isGranted && _uiState.value.showReminderPermissionWarning) {
            _uiState.update { it.copy(showReminderPermissionWarning = false) }
        }
    }

    fun onReminderTimeChanged(hour: Int, minute: Int) {
        if (!ReminderSettings.isValidTime(hour, minute)) {
            _uiState.update {
                it.copy(
                    reminderFeedback = SettingsFeedback(
                        message = "Please choose a valid time between 00:00 and 23:59.",
                        tone = FeedbackTone.ERROR,
                    ),
                )
            }
            return
        }

        val current = _uiState.value
        val updated = ReminderSettings(
            enabled = current.reminderEnabled,
            hour = hour,
            minute = minute,
        )
        reminderSettingsRepository.saveReminderSettings(updated)
        if (updated.enabled) {
            dailyReminderScheduler.scheduleNext(updated)
        }
        _uiState.update {
            it.copy(
                reminderHour = updated.hour,
                reminderMinute = updated.minute,
                reminderFeedback = SettingsFeedback(
                    message = "Reminder time updated to ${updated.formattedTime()}.",
                    tone = FeedbackTone.SUCCESS,
                ),
            )
        }
    }

    private fun sanitize(message: String, secret: String): String =
        ApiKeyRedactor.redact(message, secret)
}
