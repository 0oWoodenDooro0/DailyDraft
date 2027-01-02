package com.dailydraft.app.data.repository

import android.content.SharedPreferences
import com.dailydraft.app.domain.model.QuizSettings
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.repository.QuizSettingsRepository
import com.dailydraft.app.domain.review.DegradedEventLogger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class SharedPrefsQuizSettingsRepository(
    private val preferences: SharedPreferences,
    private val degradedEventLogger: DegradedEventLogger,
) : QuizSettingsRepository {
    private val settingsFlow = MutableStateFlow(readSettings())

    override fun observeQuizSettings(): Flow<QuizSettings> = settingsFlow.asStateFlow()

    override fun getQuizSettings(): QuizSettings = readSettings()

    override fun saveQuizSettings(settings: QuizSettings) {
        val trimmedGenerator = settings.quizGeneratorModelId.trim()
        val trimmedEvaluator = settings.translationEvaluatorModelId.trim()
        require(QuizSettings.isValidModelId(trimmedGenerator)) {
            "Quiz generator model ID is blank or contains invalid characters."
        }
        require(QuizSettings.isValidModelId(trimmedEvaluator)) {
            "Translation evaluator model ID is blank or contains invalid characters."
        }

        val saved =
            preferences
                .edit()
                .putString(KEY_TARGET_BAND, settings.targetBand.name)
                .putString(KEY_QUIZ_GENERATOR_MODEL_ID, trimmedGenerator)
                .putString(KEY_TRANSLATION_EVALUATOR_MODEL_ID, trimmedEvaluator)
                .commit()
        check(saved) { "Failed to persist quiz settings." }

        settingsFlow.value =
            QuizSettings(
                targetBand = settings.targetBand,
                quizGeneratorModelId = trimmedGenerator,
                translationEvaluatorModelId = trimmedEvaluator,
            )
    }

    private fun readSettings(): QuizSettings =
        QuizSettings(
            targetBand = readTargetBand(),
            quizGeneratorModelId =
                readModelId(
                    key = KEY_QUIZ_GENERATOR_MODEL_ID,
                    defaultValue = QuizSettings.DEFAULT_QUIZ_GENERATOR_MODEL_ID,
                ),
            translationEvaluatorModelId =
                readModelId(
                    key = KEY_TRANSLATION_EVALUATOR_MODEL_ID,
                    defaultValue = QuizSettings.DEFAULT_TRANSLATION_EVALUATOR_MODEL_ID,
                ),
        )

    private fun readTargetBand(): TargetBand {
        val raw =
            readStringOrLogDegraded(KEY_TARGET_BAND) ?: return TargetBand.BAND_7_5
        return TargetBand.fromNameOrNull(raw) ?: run {
            logDegraded(field = KEY_TARGET_BAND, cause = "invalid_target_band")
            TargetBand.BAND_7_5
        }
    }

    private fun readModelId(
        key: String,
        defaultValue: String,
    ): String {
        val raw = readStringOrLogDegraded(key) ?: return defaultValue
        val trimmed = raw.trim()
        return trimmed.takeIf { QuizSettings.isValidModelId(it) } ?: run {
            logDegraded(field = key, cause = "invalid_model_id")
            defaultValue
        }
    }

    private fun readStringOrLogDegraded(key: String): String? =
        try {
            preferences.getString(key, null)
        } catch (_: ClassCastException) {
            logDegraded(field = key, cause = "ClassCastException")
            null
        }

    private fun logDegraded(
        field: String,
        cause: String,
    ) {
        degradedEventLogger.warn(
            LOG_TAG,
            "status=\"DEGRADED\" component=\"SharedPrefsQuizSettingsRepository\" event=\"invalid_persisted_setting\" field=\"$field\" cause=\"$cause\"",
        )
    }

    companion object {
        private const val LOG_TAG = "SharedPrefsQuizSettings"
        const val PREFS_NAME = "dailydraft_quiz_settings"
        const val KEY_TARGET_BAND = "target_band"
        const val KEY_QUIZ_GENERATOR_MODEL_ID = "quiz_generator_model_id"
        const val KEY_TRANSLATION_EVALUATOR_MODEL_ID = "translation_evaluator_model_id"
    }
}
