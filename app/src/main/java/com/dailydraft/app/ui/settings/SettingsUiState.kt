package com.dailydraft.app.ui.settings

import com.dailydraft.app.domain.backup.BackupSummary
import com.dailydraft.app.domain.backup.LocalBackupDocument
import com.dailydraft.app.domain.model.ReminderSettings
import com.dailydraft.app.domain.model.ReviewSettings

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
    val standardModelId: String = ReviewSettings.DEFAULT_STANDARD_MODEL_ID,
    val deeperModelId: String = ReviewSettings.DEFAULT_DEEPER_MODEL_ID,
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
