package com.dailydraft.app.ui.settings

sealed interface ApiKeyAction {
    data class InputChanged(
        val value: String,
    ) : ApiKeyAction

    data object ToggleVisibility : ApiKeyAction

    data object Save : ApiKeyAction

    data object Clear : ApiKeyAction
}

sealed interface ModelAction {
    data class StandardIdChanged(
        val value: String,
    ) : ModelAction

    data class DeeperIdChanged(
        val value: String,
    ) : ModelAction

    data object Save : ModelAction

    data object ResetDefaults : ModelAction
}

sealed interface ReminderAction {
    data class EnabledChanged(
        val enabled: Boolean,
    ) : ReminderAction

    data object PermissionDenied : ReminderAction

    data class NotificationPermissionChanged(
        val isGranted: Boolean,
    ) : ReminderAction

    data class TimeChanged(
        val hour: Int,
        val minute: Int,
    ) : ReminderAction
}

sealed interface BackupAction {
    data class ExportJson(
        val uriString: String,
    ) : BackupAction

    data class ExportPlainText(
        val uriString: String,
    ) : BackupAction

    data class SelectFileForRestore(
        val uriString: String,
    ) : BackupAction

    data object DismissRestorePreview : BackupAction

    data object ConfirmRestore : BackupAction
}
