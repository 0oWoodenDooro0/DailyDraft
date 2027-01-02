package com.dailydraft.app.ui.settings

import com.dailydraft.app.domain.backup.BackupSummary
import com.dailydraft.app.domain.backup.LocalBackupDocument
import com.dailydraft.app.domain.model.CategoryDifficultySnapshot
import com.dailydraft.app.domain.model.QuizSettings
import com.dailydraft.app.domain.model.ReminderSettings
import com.dailydraft.app.domain.model.TargetBand

enum class FeedbackTone {
    SUCCESS,
    ERROR,
}

data class SettingsFeedback(
    val message: String,
    val tone: FeedbackTone,
)

data class BackupRestorePreview(
    val document: LocalBackupDocument,
    val summary: BackupSummary,
)

data class SettingsUiState(
    val hasSavedApiKey: Boolean = false,
    val apiKeyInput: String = "",
    val apiKeyVisible: Boolean = false,
    val apiKeyFeedback: SettingsFeedback? = null,
    val targetBand: TargetBand = TargetBand.BAND_7_5,
    val categoryDifficultySnapshot: CategoryDifficultySnapshot? = null,
    val targetBandFeedback: SettingsFeedback? = null,
    val quizGeneratorModelId: String = QuizSettings.DEFAULT_QUIZ_GENERATOR_MODEL_ID,
    val translationEvaluatorModelId: String = QuizSettings.DEFAULT_TRANSLATION_EVALUATOR_MODEL_ID,
    val modelFeedback: SettingsFeedback? = null,
    val isTestingConnection: Boolean = false,
    val connectionTestFeedback: SettingsFeedback? = null,
    val reminderEnabled: Boolean = false,
    val reminderHour: Int = ReminderSettings.DEFAULT_HOUR,
    val reminderMinute: Int = ReminderSettings.DEFAULT_MINUTE,
    val showReminderPermissionWarning: Boolean = false,
    val reminderFeedback: SettingsFeedback? = null,
    val isBackupBusy: Boolean = false,
    val pendingRestorePreview: BackupRestorePreview? = null,
    val backupFeedback: SettingsFeedback? = null,
) {
    val reminderTimeFormatted: String
        get() = ReminderSettings.formatTime(reminderHour, reminderMinute)
}
