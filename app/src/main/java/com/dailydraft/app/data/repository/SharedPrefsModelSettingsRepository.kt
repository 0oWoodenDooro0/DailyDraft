package com.dailydraft.app.data.repository

import android.content.SharedPreferences
import com.dailydraft.app.domain.model.ReviewSettings
import com.dailydraft.app.domain.repository.ModelSettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class SharedPrefsModelSettingsRepository(
    private val preferences: SharedPreferences,
) : ModelSettingsRepository {
    private val settingsFlow = MutableStateFlow(readSettings())

    override fun observeSettings(): Flow<ReviewSettings> = settingsFlow.asStateFlow()

    override fun getSettings(): ReviewSettings = readSettings()

    override fun saveSettings(
        standardModelId: String,
        deeperModelId: String,
    ): Result<ReviewSettings> {
        val trimmedStandard = standardModelId.trim()
        val trimmedDeeper = deeperModelId.trim()
        if (!ReviewSettings.isValidModelId(trimmedStandard)) {
            return Result.failure(
                IllegalArgumentException("Standard model ID is blank or contains invalid characters."),
            )
        }
        if (!ReviewSettings.isValidModelId(trimmedDeeper)) {
            return Result.failure(IllegalArgumentException("Deeper model ID is blank or contains invalid characters."))
        }

        val saved =
            preferences
                .edit()
                .putString(KEY_STANDARD_MODEL_ID, trimmedStandard)
                .putString(KEY_DEEPER_MODEL_ID, trimmedDeeper)
                .commit()
        if (!saved) {
            return Result.failure(IllegalStateException("Failed to persist model settings."))
        }

        val updated =
            ReviewSettings(
                standardModelId = trimmedStandard,
                deeperModelId = trimmedDeeper,
            )
        settingsFlow.value = updated
        return Result.success(updated)
    }

    override fun resetToDefaults(): ReviewSettings {
        preferences
            .edit()
            .remove(KEY_STANDARD_MODEL_ID)
            .remove(KEY_DEEPER_MODEL_ID)
            .commit()
        val defaults = ReviewSettings()
        settingsFlow.value = defaults
        return defaults
    }

    private fun readSettings(): ReviewSettings {
        val standard =
            preferences
                .getString(KEY_STANDARD_MODEL_ID, null)
                ?.trim()
                ?.takeIf { ReviewSettings.isValidModelId(it) }
                ?: ReviewSettings.DEFAULT_STANDARD_MODEL_ID
        val deeper =
            preferences
                .getString(KEY_DEEPER_MODEL_ID, null)
                ?.trim()
                ?.takeIf { ReviewSettings.isValidModelId(it) }
                ?: ReviewSettings.DEFAULT_DEEPER_MODEL_ID
        return ReviewSettings(
            standardModelId = standard,
            deeperModelId = deeper,
        )
    }

    companion object {
        const val PREFS_NAME = "dailydraft_model_settings"
        const val KEY_STANDARD_MODEL_ID = "standard_model_id"
        const val KEY_DEEPER_MODEL_ID = "deeper_model_id"
    }
}
