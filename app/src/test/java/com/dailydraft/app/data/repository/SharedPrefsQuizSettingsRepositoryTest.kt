package com.dailydraft.app.data.repository

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.dailydraft.app.domain.model.QuizSettings
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.review.DegradedEventLogger
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SharedPrefsQuizSettingsRepositoryTest {
    private lateinit var prefs: SharedPreferences
    private lateinit var warnings: MutableList<Pair<String, String>>
    private lateinit var logger: DegradedEventLogger
    private lateinit var repository: SharedPrefsQuizSettingsRepository

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        prefs = context.getSharedPreferences(SharedPrefsQuizSettingsRepository.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        warnings = mutableListOf()
        logger = DegradedEventLogger { tag, message -> warnings.add(tag to message) }
        repository = SharedPrefsQuizSettingsRepository(prefs, logger)
    }

    @Test
    fun returnsDefaultsWithoutDegradedLogWhenUnconfigured() =
        runTest {
            val expected = QuizSettings()
            assertEquals(expected, repository.getQuizSettings())
            assertEquals(expected, repository.observeQuizSettings().first())
            assertTrue(warnings.isEmpty())
        }

    @Test
    fun savesTrimmedSettingsAndPersistsAcrossInstances() =
        runTest {
            repository.saveQuizSettings(
                QuizSettings(
                    targetBand = TargetBand.BAND_8_0,
                    quizGeneratorModelId = "  gemini-custom-gen  ",
                    translationEvaluatorModelId = "  gemini-custom-eval  ",
                ),
            )

            val expected =
                QuizSettings(
                    targetBand = TargetBand.BAND_8_0,
                    quizGeneratorModelId = "gemini-custom-gen",
                    translationEvaluatorModelId = "gemini-custom-eval",
                )
            val reloaded = SharedPrefsQuizSettingsRepository(prefs, logger)
            assertEquals(expected, repository.observeQuizSettings().first())
            assertEquals(expected, reloaded.getQuizSettings())
            assertTrue(warnings.isEmpty())
        }

    @Test
    fun saveRejectsInvalidModelIdsWithoutMutatingExistingSettings() {
        val initial =
            QuizSettings(
                targetBand = TargetBand.BAND_6_5,
                quizGeneratorModelId = "gemini-custom-gen",
                translationEvaluatorModelId = "gemini-custom-eval",
            )
        repository.saveQuizSettings(initial)

        assertThrows(IllegalArgumentException::class.java) {
            repository.saveQuizSettings(initial.copy(quizGeneratorModelId = "bad/model"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            repository.saveQuizSettings(initial.copy(translationEvaluatorModelId = "   "))
        }
        assertThrows(IllegalArgumentException::class.java) {
            repository.saveQuizSettings(initial.copy(quizGeneratorModelId = "bad?key=1"))
        }
        assertEquals(initial, repository.getQuizSettings())
    }

    @Test
    fun fallsBackToDefaultsAndLogsNonSecretDegradedEventForInvalidPersistedValues() =
        runTest {
            val leakedSecret = "AIzaSySecretInPrefs123"
            prefs
                .edit()
                .putString(SharedPrefsQuizSettingsRepository.KEY_TARGET_BAND, "BAND_99_$leakedSecret")
                .putString(SharedPrefsQuizSettingsRepository.KEY_QUIZ_GENERATOR_MODEL_ID, "bad/$leakedSecret")
                .putString(
                    SharedPrefsQuizSettingsRepository.KEY_TRANSLATION_EVALUATOR_MODEL_ID,
                    "has space $leakedSecret",
                ).commit()

            val reloaded = SharedPrefsQuizSettingsRepository(prefs, logger)
            val settings = reloaded.getQuizSettings()
            assertEquals(QuizSettings(), settings)
            assertEquals(QuizSettings(), reloaded.observeQuizSettings().first())

            assertTrue("Expected DEGRADED warning logs", warnings.isNotEmpty())
            warnings.forEach { (_, message) ->
                assertTrue("Expected status=\"DEGRADED\" in: $message", message.contains("status=\"DEGRADED\""))
                assertFalse("Log message must not leak raw pref value: $message", message.contains(leakedSecret))
            }
            val joined = warnings.joinToString("\n") { it.second }
            assertTrue(joined.contains("target_band"))
            assertTrue(joined.contains("quiz_generator_model_id"))
            assertTrue(joined.contains("translation_evaluator_model_id"))
        }

    @Test
    fun fallsBackToDefaultsAndLogsDegradedEventOnCorruptedPrefTypes() {
        prefs
            .edit()
            .putInt(SharedPrefsQuizSettingsRepository.KEY_TARGET_BAND, 75)
            .putBoolean(SharedPrefsQuizSettingsRepository.KEY_QUIZ_GENERATOR_MODEL_ID, true)
            .putLong(SharedPrefsQuizSettingsRepository.KEY_TRANSLATION_EVALUATOR_MODEL_ID, 42L)
            .commit()

        val reloaded = SharedPrefsQuizSettingsRepository(prefs, logger)
        assertEquals(QuizSettings(), reloaded.getQuizSettings())
        assertTrue(warnings.size >= 3)
        warnings.forEach { (_, message) ->
            assertTrue(message.contains("status=\"DEGRADED\""))
        }
    }
}
