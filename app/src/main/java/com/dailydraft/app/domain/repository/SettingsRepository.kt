package com.dailydraft.app.domain.repository

import com.dailydraft.app.domain.model.ReviewSettings
import kotlinx.coroutines.flow.Flow

interface ApiKeyStore {
    fun observeHasApiKey(): Flow<Boolean>

    fun hasApiKey(): Boolean

    fun getApiKey(): String?

    fun saveApiKey(rawKey: String): Result<Unit>

    fun clearApiKey()
}

interface ModelSettingsRepository {
    fun observeSettings(): Flow<ReviewSettings>

    fun getSettings(): ReviewSettings

    fun saveSettings(
        standardModelId: String,
        deeperModelId: String,
    ): Result<ReviewSettings>

    fun resetToDefaults(): ReviewSettings
}
