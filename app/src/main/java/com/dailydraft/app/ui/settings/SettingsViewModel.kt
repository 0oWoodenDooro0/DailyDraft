package com.dailydraft.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailydraft.app.domain.backup.BackupDocumentIo
import com.dailydraft.app.domain.backup.BackupParseResult
import com.dailydraft.app.domain.backup.LocalBackupCoordinator
import com.dailydraft.app.domain.backup.RestoreOutcome
import com.dailydraft.app.domain.model.ReminderSettings
import com.dailydraft.app.domain.reminder.DailyReminderScheduler
import com.dailydraft.app.domain.repository.ApiKeyStore
import com.dailydraft.app.domain.repository.ModelSettingsRepository
import com.dailydraft.app.domain.repository.ReminderSettingsRepository
import com.dailydraft.app.domain.review.DegradedEventLogger
import com.dailydraft.app.domain.review.ReviewAiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel
    @Inject
    constructor(
        private val apiKeyStore: ApiKeyStore,
        private val modelSettingsRepository: ModelSettingsRepository,
        private val reviewAiClient: ReviewAiClient,
        private val reminderSettingsRepository: ReminderSettingsRepository,
        private val dailyReminderScheduler: DailyReminderScheduler,
        private val localBackupCoordinator: LocalBackupCoordinator,
        private val backupDocumentIo: BackupDocumentIo,
        private val degradedEventLogger: DegradedEventLogger,
    ) : ViewModel() {
        private val _uiState =
            MutableStateFlow(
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

        fun onApiKeyAction(action: ApiKeyAction) {
            when (action) {
                is ApiKeyAction.InputChanged -> {
                    _uiState.update { it.copy(apiKeyInput = action.value, apiKeyFeedback = null) }
                }

                ApiKeyAction.ToggleVisibility -> {
                    _uiState.update { it.copy(apiKeyVisible = !it.apiKeyVisible) }
                }

                ApiKeyAction.Save -> {
                    val rawInput = _uiState.value.apiKeyInput
                    apiKeyStore.saveApiKey(rawInput).fold(
                        onSuccess = {
                            _uiState.update { state ->
                                state.copy(
                                    hasSavedApiKey = true,
                                    apiKeyInput = "",
                                    apiKeyVisible = false,
                                    apiKeyFeedback =
                                        SettingsFeedback(
                                            message = "API key encrypted and saved locally.",
                                            tone = FeedbackTone.SUCCESS,
                                        ),
                                    connectionTestFeedback = null,
                                )
                            }
                        },
                        onFailure = { error ->
                            val message =
                                sanitizeSecret(error.message ?: "API key could not be saved.", rawInput.trim())
                            _uiState.update {
                                it.copy(apiKeyFeedback = SettingsFeedback(message = message, tone = FeedbackTone.ERROR))
                            }
                        },
                    )
                }

                ApiKeyAction.Clear -> {
                    apiKeyStore.clearApiKey()
                    _uiState.update {
                        it.copy(
                            hasSavedApiKey = false,
                            apiKeyInput = "",
                            apiKeyVisible = false,
                            apiKeyFeedback =
                                SettingsFeedback(
                                    message = "API key cleared from this device.",
                                    tone = FeedbackTone.SUCCESS,
                                ),
                            connectionTestFeedback = null,
                        )
                    }
                }
            }
        }

        fun onModelAction(action: ModelAction) {
            when (action) {
                is ModelAction.StandardIdChanged -> {
                    _uiState.update { it.copy(standardModelId = action.value, modelFeedback = null) }
                }

                is ModelAction.DeeperIdChanged -> {
                    _uiState.update { it.copy(deeperModelId = action.value, modelFeedback = null) }
                }

                ModelAction.Save -> {
                    val state = _uiState.value
                    modelSettingsRepository
                        .saveSettings(
                            standardModelId = state.standardModelId,
                            deeperModelId = state.deeperModelId,
                        ).fold(
                            onSuccess = { saved ->
                                _uiState.update {
                                    it.copy(
                                        standardModelId = saved.standardModelId,
                                        deeperModelId = saved.deeperModelId,
                                        modelFeedback =
                                            SettingsFeedback(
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
                                        modelFeedback =
                                            SettingsFeedback(
                                                message = error.message ?: "Invalid model settings.",
                                                tone = FeedbackTone.ERROR,
                                            ),
                                    )
                                }
                            },
                        )
                }

                ModelAction.ResetDefaults -> {
                    val defaults = modelSettingsRepository.resetToDefaults()
                    _uiState.update {
                        it.copy(
                            standardModelId = defaults.standardModelId,
                            deeperModelId = defaults.deeperModelId,
                            modelFeedback =
                                SettingsFeedback(
                                    message = "Models reset to defaults.",
                                    tone = FeedbackTone.SUCCESS,
                                ),
                            connectionTestFeedback = null,
                        )
                    }
                }
            }
        }

        fun onTestConnection() {
            val currentState = _uiState.value
            if (currentState.isTestingConnection) return

            val candidateKey =
                currentState.apiKeyInput.trim().ifEmpty {
                    apiKeyStore.getApiKey()?.trim().orEmpty()
                }
            val standardModel = currentState.standardModelId.trim()
            val deeperModel = currentState.deeperModelId.trim()
            val validationError =
                validateConnectionInputs(
                    candidateKey = candidateKey,
                    standardModel = standardModel,
                    deeperModel = deeperModel,
                )
            if (validationError != null) {
                _uiState.update { it.copy(connectionTestFeedback = validationError) }
                return
            }

            viewModelScope.launch {
                _uiState.update { it.copy(isTestingConnection = true, connectionTestFeedback = null) }
                val feedback =
                    probeConfiguredModels(
                        reviewAiClient = reviewAiClient,
                        apiKey = candidateKey,
                        standardModel = standardModel,
                        deeperModel = deeperModel,
                    )
                _uiState.update { it.copy(isTestingConnection = false, connectionTestFeedback = feedback) }
            }
        }

        fun onReminderAction(action: ReminderAction) {
            when (action) {
                is ReminderAction.EnabledChanged -> {
                    updateReminderEnabled(action.enabled)
                }

                ReminderAction.PermissionDenied -> {
                    handleReminderPermissionDenied()
                }

                is ReminderAction.NotificationPermissionChanged -> {
                    if (action.isGranted && _uiState.value.showReminderPermissionWarning) {
                        _uiState.update { it.copy(showReminderPermissionWarning = false) }
                    }
                }

                is ReminderAction.TimeChanged -> {
                    updateReminderTime(action.hour, action.minute)
                }
            }
        }

        fun onBackupAction(action: BackupAction) {
            when (action) {
                is BackupAction.ExportJson -> {
                    runBackupExport(
                        uriString = action.uriString,
                        produceContent = { localBackupCoordinator.exportBackupJson() },
                        successMessage = "Local backup exported. Your Gemini API key was excluded for safety.",
                        writeFailureFallback = "Could not export backup.",
                        unexpectedFailureMessage = "Could not export local backup.",
                        degradedEventName = "backup_export_json_failed",
                    )
                }

                is BackupAction.ExportPlainText -> {
                    runBackupExport(
                        uriString = action.uriString,
                        produceContent = { localBackupCoordinator.exportPlainTextDiary() },
                        successMessage = "Diary exported as plain text.",
                        writeFailureFallback = "Could not export diary text.",
                        unexpectedFailureMessage = "Could not export diary as plain text.",
                        degradedEventName = "backup_export_plain_text_failed",
                    )
                }

                is BackupAction.SelectFileForRestore -> {
                    handleRestoreSelection(action.uriString)
                }

                BackupAction.DismissRestorePreview -> {
                    _uiState.update { it.copy(pendingRestorePreview = null) }
                }

                BackupAction.ConfirmRestore -> {
                    handleConfirmRestore()
                }
            }
        }

        fun suggestedBackupFileName(): String = localBackupCoordinator.suggestedBackupFileName()

        fun suggestedDiaryTextFileName(): String = localBackupCoordinator.suggestedDiaryTextFileName()

        private fun updateReminderEnabled(enabled: Boolean) {
            val current = _uiState.value
            val updated =
                ReminderSettings(enabled = enabled, hour = current.reminderHour, minute = current.reminderMinute)
            reminderSettingsRepository.saveReminderSettings(updated)
            if (enabled) dailyReminderScheduler.scheduleNext(updated) else dailyReminderScheduler.cancel()
            val message =
                if (enabled) {
                    "Daily reminder scheduled for ${updated.formattedTime()}."
                } else {
                    "Daily reminder turned off."
                }
            _uiState.update {
                it.copy(
                    reminderEnabled = updated.enabled,
                    showReminderPermissionWarning = if (enabled) false else it.showReminderPermissionWarning,
                    reminderFeedback = SettingsFeedback(message = message, tone = FeedbackTone.SUCCESS),
                )
            }
        }

        private fun handleReminderPermissionDenied() {
            val current = _uiState.value
            val disabled =
                ReminderSettings(enabled = false, hour = current.reminderHour, minute = current.reminderMinute)
            reminderSettingsRepository.saveReminderSettings(disabled)
            dailyReminderScheduler.cancel()
            _uiState.update {
                it.copy(reminderEnabled = false, showReminderPermissionWarning = true, reminderFeedback = null)
            }
        }

        private fun updateReminderTime(
            hour: Int,
            minute: Int,
        ) {
            if (!ReminderSettings.isValidTime(hour, minute)) {
                _uiState.update {
                    it.copy(
                        reminderFeedback =
                            SettingsFeedback(
                                message = "Please choose a valid time between 00:00 and 23:59.",
                                tone = FeedbackTone.ERROR,
                            ),
                    )
                }
                return
            }
            val updated = ReminderSettings(enabled = _uiState.value.reminderEnabled, hour = hour, minute = minute)
            reminderSettingsRepository.saveReminderSettings(updated)
            if (updated.enabled) dailyReminderScheduler.scheduleNext(updated)
            _uiState.update {
                it.copy(
                    reminderHour = updated.hour,
                    reminderMinute = updated.minute,
                    reminderFeedback =
                        SettingsFeedback(
                            message = "Reminder time updated to ${updated.formattedTime()}.",
                            tone = FeedbackTone.SUCCESS,
                        ),
                )
            }
        }

        // Intentional fault-isolation boundary: CancellationException is rethrown and fatal Errors
        // propagate, while unexpected failures log a non-secret DEGRADED event (no exception messages).
        @Suppress("TooGenericExceptionCaught")
        private fun runBackupExport(
            uriString: String,
            produceContent: suspend () -> String,
            successMessage: String,
            writeFailureFallback: String,
            unexpectedFailureMessage: String,
            degradedEventName: String,
        ) {
            if (_uiState.value.isBackupBusy) return
            viewModelScope.launch {
                _uiState.update { it.copy(isBackupBusy = true, backupFeedback = null) }
                val feedback =
                    try {
                        val content = produceContent()
                        backupDocumentIo.writeText(uriString, content).fold(
                            onSuccess = { SettingsFeedback(message = successMessage, tone = FeedbackTone.SUCCESS) },
                            onFailure = { error ->
                                SettingsFeedback(
                                    message = error.message ?: writeFailureFallback,
                                    tone = FeedbackTone.ERROR,
                                )
                            },
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        degradedEventLogger.warn(
                            LOG_TAG,
                            "status=\"DEGRADED\" event=\"$degradedEventName\" cause=\"${e::class.simpleName ?: "UnknownException"}\"",
                        )
                        SettingsFeedback(message = unexpectedFailureMessage, tone = FeedbackTone.ERROR)
                    }
                _uiState.update { it.copy(isBackupBusy = false, backupFeedback = feedback) }
            }
        }

        // Intentional fault-isolation boundary: CancellationException is rethrown and fatal Errors
        // propagate, while unexpected failures log a non-secret DEGRADED event (no exception messages).
        @Suppress("TooGenericExceptionCaught")
        private fun handleRestoreSelection(uriString: String) {
            if (_uiState.value.isBackupBusy) return
            viewModelScope.launch {
                _uiState.update { it.copy(isBackupBusy = true, pendingRestorePreview = null, backupFeedback = null) }
                try {
                    val jsonText =
                        backupDocumentIo.readText(uriString).getOrElse { error ->
                            _uiState.update {
                                it.copy(
                                    isBackupBusy = false,
                                    backupFeedback =
                                        SettingsFeedback(
                                            message = error.message ?: "Could not read backup file.",
                                            tone = FeedbackTone.ERROR,
                                        ),
                                )
                            }
                            return@launch
                        }
                    when (val parsed = localBackupCoordinator.prepareRestore(jsonText)) {
                        is BackupParseResult.Valid -> {
                            _uiState.update {
                                it.copy(
                                    isBackupBusy = false,
                                    pendingRestorePreview = BackupRestorePreview(parsed.document, parsed.summary),
                                )
                            }
                        }

                        is BackupParseResult.Invalid -> {
                            _uiState.update {
                                it.copy(
                                    isBackupBusy = false,
                                    backupFeedback = SettingsFeedback(parsed.errorMessage, FeedbackTone.ERROR),
                                )
                            }
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    degradedEventLogger.warn(
                        LOG_TAG,
                        "status=\"DEGRADED\" event=\"backup_restore_preview_failed\" cause=\"${e::class.simpleName ?: "UnknownException"}\"",
                    )
                    _uiState.update {
                        it.copy(
                            isBackupBusy = false,
                            backupFeedback =
                                SettingsFeedback(
                                    message = "Could not validate the selected backup file.",
                                    tone = FeedbackTone.ERROR,
                                ),
                        )
                    }
                }
            }
        }

        private fun handleConfirmRestore() {
            val state = _uiState.value
            val preview = state.pendingRestorePreview ?: return
            if (state.isBackupBusy) return

            viewModelScope.launch {
                _uiState.update { it.copy(isBackupBusy = true, pendingRestorePreview = null, backupFeedback = null) }
                val outcome = localBackupCoordinator.confirmRestore(preview.document)
                val feedback = restoreOutcomeFeedback(outcome)
                if (outcome is RestoreOutcome.InvalidBackup) {
                    _uiState.update { it.copy(isBackupBusy = false, backupFeedback = feedback) }
                } else {
                    val currentModels = modelSettingsRepository.getSettings()
                    val currentReminder = reminderSettingsRepository.getReminderSettings()
                    _uiState.update {
                        it.copy(
                            isBackupBusy = false,
                            standardModelId = currentModels.standardModelId,
                            deeperModelId = currentModels.deeperModelId,
                            reminderEnabled = currentReminder.enabled,
                            reminderHour = currentReminder.hour,
                            reminderMinute = currentReminder.minute,
                            backupFeedback = feedback,
                        )
                    }
                }
            }
        }

        companion object {
            private const val LOG_TAG = "SettingsViewModel"
        }
    }
