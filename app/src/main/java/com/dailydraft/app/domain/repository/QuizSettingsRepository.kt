package com.dailydraft.app.domain.repository

import com.dailydraft.app.domain.model.QuizSettings
import kotlinx.coroutines.flow.Flow

interface QuizSettingsRepository {
    fun observeQuizSettings(): Flow<QuizSettings>

    fun getQuizSettings(): QuizSettings

    /**
     * Persists [settings] for daily quiz generation and translation evaluation.
     *
     * @throws IllegalArgumentException if either model ID is blank or contains invalid characters.
     */
    fun saveQuizSettings(settings: QuizSettings)
}
