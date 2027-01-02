package com.dailydraft.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailydraft.app.domain.backup.BackupParseResult
import com.dailydraft.app.domain.backup.RestoreOutcome
import com.dailydraft.app.domain.model.QuizSettings
import com.dailydraft.app.domain.model.ReminderSettings
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.quiz.CategoryDifficultyCoordinator
import com.dailydraft.app.domain.quiz.QuizAiClient
import com.dailydraft.app.domain.reminder.DailyReminderScheduler
import com.dailydraft.app.domain.repository.ApiKeyStore
import com.dailydraft.app.domain.repository.QuizSettingsRepository
import com.dailydraft.app.domain.repository.ReminderSettingsRepository
import com.dailydraft.app.domain.review.DegradedEventLogger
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
        private val quizSettingsRepository: QuizSettingsRepository,
        private val quizAiClient: QuizAiClient,
        private val reminderSettingsRepository: ReminderSettingsRepository,
        private val dailyReminderScheduler: DailyReminderScheduler,
        private val backupServices: BackupServices,
        private val categoryDifficultyCoordinator: CategoryDifficultyCoordinator,
        private val degradedEventLogger: DegradedEventLogger,
    ) : ViewModel() {
        private val _uiState =
            MutableStateFlow(
                run {
                    val quizSettings = quizSettingsRepository.getQuizSettings()
                    val reminderSettings = reminderSettingsRepository.getReminderSettings()
                    SettingsUiState(
                        hasSavedApiKey = apiKeyStore.hasApiKey(),
                        apiKeyInput = "",
                        targetBand = quizSettings.targetBand,
                        quizGeneratorModelId = quizSettings.quizGeneratorModelId,
                        translationEvaluatorModelId = quizSettings.translationEvaluatorModelId,
                        reminderEnabled = reminderSettings.enabled,
                        reminderHour = reminderSettings.hour,
                        reminderMinute = reminderSettings.minute,
                    )
                },
            )
        val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

        init {
            viewModelScope.launch {
                categoryDifficultyCoordinator.ensureInitialized()
            }
            viewModelScope.launch {
                categoryDifficultyCoordinator.observeSnapshot().collect { snapshot ->
                    _uiState.update { it.copy(categoryDifficultySnapshot = snapshot) }
                }
            }
        }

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

        fun onTargetBandSelected(targetBand: TargetBand) {
            val currentPersisted = quizSettingsRepository.getQuizSettings()
            val isLowering = targetBand.numericValue < currentPersisted.targetBand.numericValue
            try {
                quizSettingsRepository.saveQuizSettings(currentPersisted.copy(targetBand = targetBand))
                val message =
                    if (isLowering) {
                        "Target band lowered to ${targetBand.label}. Categories above it were clamped."
                    } else {
                        "Target band updated to ${targetBand.label}. Adaptive progress kept."
                    }
                _uiState.update {
                    it.copy(
                        targetBand = targetBand,
                        targetBandFeedback =
                            SettingsFeedback(
                                message = message,
                                tone = FeedbackTone.SUCCESS,
                            ),
                    )
                }
                viewModelScope.launch {
                    categoryDifficultyCoordinator.clampToTargetBand(targetBand)
                }
            } catch (e: IllegalArgumentException) {
                logTargetBandSaveFailed(e)
            } catch (e: IllegalStateException) {
                logTargetBandSaveFailed(e)
            }
        }

        fun onResetAdaptiveDifficulties() {
            val targetBand = quizSettingsRepository.getQuizSettings().targetBand
            viewModelScope.launch {
                categoryDifficultyCoordinator.resetToTargetBand(targetBand)
                _uiState.update {
                    it.copy(
                        targetBandFeedback =
                            SettingsFeedback(
                                message = "Adaptive levels reset to ${targetBand.label}.",
                                tone = FeedbackTone.SUCCESS,
                            ),
                    )
                }
            }
        }

        private fun logTargetBandSaveFailed(e: RuntimeException) {
            degradedEventLogger.warn(
                LOG_TAG,
                "status=\"DEGRADED\" event=\"target_band_save_failed\" cause=\"${e::class.simpleName ?: "UnknownException"}\"",
            )
            _uiState.update {
                it.copy(
                    targetBandFeedback =
                        SettingsFeedback(
                            message = "Could not save target band preference.",
                            tone = FeedbackTone.ERROR,
                        ),
                )
            }
        }

        fun onModelAction(action: ModelAction) {
            when (action) {
                is ModelAction.GeneratorIdChanged -> {
                    _uiState.update { it.copy(quizGeneratorModelId = action.value, modelFeedback = null) }
                }

                is ModelAction.EvaluatorIdChanged -> {
                    _uiState.update { it.copy(translationEvaluatorModelId = action.value, modelFeedback = null) }
                }

                ModelAction.Save -> {
                    val state = _uiState.value
                    val trimmedGenerator = state.quizGeneratorModelId.trim()
                    val trimmedEvaluator = state.translationEvaluatorModelId.trim()
                    try {
                        quizSettingsRepository.saveQuizSettings(
                            QuizSettings(
                                targetBand = quizSettingsRepository.getQuizSettings().targetBand,
                                quizGeneratorModelId = trimmedGenerator,
                                translationEvaluatorModelId = trimmedEvaluator,
                            ),
                        )
                        _uiState.update {
                            it.copy(
                                quizGeneratorModelId = trimmedGenerator,
                                translationEvaluatorModelId = trimmedEvaluator,
                                modelFeedback = SettingsFeedback("Model settings saved.", FeedbackTone.SUCCESS),
                                connectionTestFeedback = null,
                            )
                        }
                    } catch (e: IllegalArgumentException) {
                        _uiState.update {
                            it.copy(
                                modelFeedback =
                                    SettingsFeedback(
                                        message = e.message ?: "Invalid model settings.",
                                        tone = FeedbackTone.ERROR,
                                    ),
                            )
                        }
                    } catch (e: IllegalStateException) {
                        degradedEventLogger.warn(
                            LOG_TAG,
                            "status=\"DEGRADED\" event=\"model_settings_save_failed\" cause=\"${e::class.simpleName ?: "UnknownException"}\"",
                        )
                        _uiState.update {
                            it.copy(
                                modelFeedback = SettingsFeedback("Could not save model settings.", FeedbackTone.ERROR),
                            )
                        }
                    }
                }

                ModelAction.ResetDefaults -> {
                    val currentBand = quizSettingsRepository.getQuizSettings().targetBand
                    val defaults = QuizSettings(targetBand = currentBand)
                    quizSettingsRepository.saveQuizSettings(defaults)
                    _uiState.update {
                        it.copy(
                            quizGeneratorModelId = defaults.quizGeneratorModelId,
                            translationEvaluatorModelId = defaults.translationEvaluatorModelId,
                            modelFeedback = SettingsFeedback("Models reset to defaults.", FeedbackTone.SUCCESS),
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
            val generatorModel = currentState.quizGeneratorModelId.trim()
            val evaluatorModel = currentState.translationEvaluatorModelId.trim()
            val validationError =
                validateConnectionInputs(
                    candidateKey = candidateKey,
                    generatorModel = generatorModel,
                    evaluatorModel = evaluatorModel,
                )
            if (validationError != null) {
                _uiState.update { it.copy(connectionTestFeedback = validationError) }
                return
            }

            viewModelScope.launch {
                _uiState.update { it.copy(isTestingConnection = true, connectionTestFeedback = null) }
                val feedback =
                    probeConfiguredModels(
                        quizAiClient = quizAiClient,
                        apiKey = candidateKey,
                        generatorModel = generatorModel,
                        evaluatorModel = evaluatorModel,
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
                    val current = _uiState.value
                    val disabled =
                        ReminderSettings(enabled = false, hour = current.reminderHour, minute = current.reminderMinute)
                    reminderSettingsRepository.saveReminderSettings(disabled)
                    dailyReminderScheduler.cancel()
                    _uiState.update {
                        it.copy(reminderEnabled = false, showReminderPermissionWarning = true, reminderFeedback = null)
                    }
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
                is BackupAction.ExportJson -> handleExportJson(action.uriString)
                is BackupAction.SelectFileForRestore -> handleRestoreSelection(action.uriString)
                BackupAction.DismissRestorePreview -> _uiState.update { it.copy(pendingRestorePreview = null) }
                BackupAction.ConfirmRestore -> handleConfirmRestore()
            }
        }

        fun suggestedBackupFileName(): String = backupServices.coordinator.suggestedBackupFileName()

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
        private fun handleExportJson(uriString: String) {
            if (_uiState.value.isBackupBusy) return
            viewModelScope.launch {
                _uiState.update { it.copy(isBackupBusy = true, backupFeedback = null) }
                val feedback =
                    try {
                        val content = backupServices.coordinator.exportBackupJson()
                        when (val parsed = backupServices.coordinator.prepareRestore(content)) {
                            is BackupParseResult.Invalid -> {
                                SettingsFeedback(message = parsed.errorMessage, tone = FeedbackTone.ERROR)
                            }

                            is BackupParseResult.Valid -> {
                                backupServices.documentIo.writeText(uriString, content).fold(
                                    onSuccess = { exportSuccessFeedback(parsed.summary) },
                                    onFailure = { error ->
                                        SettingsFeedback(
                                            message = error.message ?: "Could not export backup.",
                                            tone = FeedbackTone.ERROR,
                                        )
                                    },
                                )
                            }
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        degradedEventLogger.warn(
                            LOG_TAG,
                            "status=\"DEGRADED\" event=\"backup_export_json_failed\" cause=\"${e::class.simpleName ?: "UnknownException"}\"",
                        )
                        SettingsFeedback(message = "Could not export local backup.", tone = FeedbackTone.ERROR)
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
                        backupServices.documentIo.readText(uriString).getOrElse { error ->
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
                    when (val parsed = backupServices.coordinator.prepareRestore(jsonText)) {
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
                val outcome = backupServices.coordinator.confirmRestore(preview.document)
                val feedback = restoreOutcomeFeedback(outcome)
                if (outcome is RestoreOutcome.InvalidBackup) {
                    _uiState.update { it.copy(isBackupBusy = false, backupFeedback = feedback) }
                } else {
                    val currentQuiz = quizSettingsRepository.getQuizSettings()
                    val currentReminder = reminderSettingsRepository.getReminderSettings()
                    _uiState.update {
                        it.copy(
                            isBackupBusy = false,
                            targetBand = currentQuiz.targetBand,
                            quizGeneratorModelId = currentQuiz.quizGeneratorModelId,
                            translationEvaluatorModelId = currentQuiz.translationEvaluatorModelId,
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
