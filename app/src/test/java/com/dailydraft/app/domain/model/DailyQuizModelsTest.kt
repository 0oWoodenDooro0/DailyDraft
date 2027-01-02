package com.dailydraft.app.domain.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DailyQuizModelsTest {
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    @Test
    fun targetBandExposesDisplayLabelsAndNumericValues() {
        assertEquals("Band 6.5", TargetBand.BAND_6_5.label)
        assertEquals(6.5, TargetBand.BAND_6_5.numericValue, 0.0)
        assertEquals("Band 7.5", TargetBand.BAND_7_5.label)
        assertEquals(7.5, TargetBand.BAND_7_5.numericValue, 0.0)
        assertEquals("Band 8.0", TargetBand.BAND_8_0.label)
        assertEquals(8.0, TargetBand.BAND_8_0.numericValue, 0.0)

        assertEquals(TargetBand.BAND_6_5, TargetBand.fromNameOrNull("BAND_6_5"))
        assertEquals(TargetBand.BAND_7_5, TargetBand.fromNameOrNull("  BAND_7_5  "))
        assertEquals(TargetBand.BAND_8_0, TargetBand.fromNameOrNull("BAND_8_0"))
        assertNull(TargetBand.fromNameOrNull("BAND_9_0"))
        assertNull(TargetBand.fromNameOrNull(""))
        assertNull(TargetBand.fromNameOrNull(null))
    }

    @Test
    fun mcqQuestionHelperPropertiesReflectAnswerState() {
        val unanswered =
            McqQuestion(
                index = 0,
                category = QuestionCategory.VOCABULARY,
                stem = "Choose the best word.",
                options = listOf("a", "b", "c", "d"),
                correctOptionIndex = 2,
                explanationZh = "解釋",
            )
        assertFalse(unanswered.isAnswered)
        assertFalse(unanswered.isCorrect)

        val correct = unanswered.copy(selectedOptionIndex = 2)
        assertTrue(correct.isAnswered)
        assertTrue(correct.isCorrect)

        val wrong = unanswered.copy(selectedOptionIndex = 1)
        assertTrue(wrong.isAnswered)
        assertFalse(wrong.isCorrect)
    }

    @Test
    fun dailyQuizHelperPropertiesTrackProgressAndCompletion() {
        val questions =
            (0 until 3).map { idx ->
                McqQuestion(
                    index = idx,
                    category = QuestionCategory.GRAMMAR,
                    stem = "Stem $idx",
                    options = listOf("A", "B", "C", "D"),
                    correctOptionIndex = 0,
                    explanationZh = "說明 $idx",
                )
            }
        val base =
            DailyQuiz(
                dateKey = "2027-01-02",
                targetBand = TargetBand.BAND_7_5,
                questions = questions,
                translationPrompt =
                    TranslationPrompt(
                        chinesePrompt = "這是一段練習。",
                        referenceTranslations = listOf("This is a practice sentence."),
                    ),
                generationModelId = "gemini-3-flash-preview",
                createdAt = 1_000L,
            )

        assertFalse(base.isCompleted)
        assertEquals(0, base.answeredMcqCount)
        assertEquals(0, base.correctMcqCount)
        assertFalse(base.allMcqsAnswered)
        assertFalse(base.isTranslationDone)

        val partial =
            base.copy(
                questions =
                    listOf(
                        questions[0].copy(selectedOptionIndex = 0),
                        questions[1].copy(selectedOptionIndex = 2),
                        questions[2],
                    ),
                selfChecked = true,
            )
        assertEquals(2, partial.answeredMcqCount)
        assertEquals(1, partial.correctMcqCount)
        assertFalse(partial.allMcqsAnswered)
        assertTrue(partial.isTranslationDone)
        assertFalse(partial.isCompleted)

        val evaluated =
            base.copy(
                questions = questions.map { it.copy(selectedOptionIndex = 0) },
                translationAnswer = "This is a practice sentence.",
                translationEvaluation =
                    TranslationEvaluation(
                        verdict = TranslationVerdict.PASS,
                        feedbackZh = "語意正確。",
                        tipsZh = listOf("很自然。"),
                        referenceTranslations = listOf("This is a practice sentence."),
                        evaluatedAt = 2_000L,
                        modelId = "gemini-3.5-flash-lite",
                    ),
                completedAt = 2_000L,
            )
        assertTrue(evaluated.allMcqsAnswered)
        assertTrue(evaluated.isTranslationDone)
        assertTrue(evaluated.isCompleted)
        assertEquals(3, evaluated.correctMcqCount)
    }

    @Test
    fun quizSettingsUsesExpectedDefaultsAndValidatesModelIds() {
        val defaults = QuizSettings()
        assertEquals(TargetBand.BAND_7_5, defaults.targetBand)
        assertEquals("gemini-3-flash-preview", defaults.quizGeneratorModelId)
        assertEquals("gemini-3.5-flash-lite", defaults.translationEvaluatorModelId)

        assertTrue(QuizSettings.isValidModelId("gemini-3-flash-preview"))
        assertTrue(QuizSettings.isValidModelId("gemini-3.5-flash-lite"))
        assertTrue(QuizSettings.isValidModelId("models-v2.1_beta"))

        assertFalse(QuizSettings.isValidModelId(""))
        assertFalse(QuizSettings.isValidModelId("   "))
        assertFalse(QuizSettings.isValidModelId("gemini 3 flash"))
        assertFalse(QuizSettings.isValidModelId("gemini\tflash"))
        assertFalse(QuizSettings.isValidModelId("gemini\nflash"))
        assertFalse(QuizSettings.isValidModelId("gemini\u0000flash"))
        assertFalse(QuizSettings.isValidModelId("models/gemini-3-flash"))
        assertFalse(QuizSettings.isValidModelId("gemini-3?key=abc"))
        assertFalse(QuizSettings.isValidModelId("gemini-3#frag"))
        assertFalse(QuizSettings.isValidModelId("gemini\\3"))
    }

    @Test
    fun quizAiErrorSealedInterfaceVariantsExposeExpectedTransientFlags() {
        val errors =
            listOf(
                QuizAiError.MissingApiKey to false,
                QuizAiError.InvalidApiKey to false,
                QuizAiError.InvalidModel("bad-model") to false,
                QuizAiError.QuotaExceeded to true,
                QuizAiError.ServiceUnavailable to true,
                QuizAiError.NetworkTimeout to true,
                QuizAiError.Offline to true,
                QuizAiError.InvalidResponse("bad json") to false,
                QuizAiError.UnknownError(httpCode = 502, detail = "Bad gateway", transient = true) to true,
                QuizAiError.UnknownError(detail = "Fatal") to false,
            )

        errors.forEach { (error, expectedTransient) ->
            assertEquals("Unexpected isTransient for $error", expectedTransient, error.isTransient)
        }
    }

    @Test
    fun dailyQuizSerializesAndDeserializesRoundTrip() {
        val quiz =
            DailyQuiz(
                dateKey = "2027-01-02",
                targetBand = TargetBand.BAND_8_0,
                questions =
                    listOf(
                        McqQuestion(
                            index = 0,
                            category = QuestionCategory.READING,
                            passage = "Short academic passage.",
                            stem = "What does the author imply?",
                            options = listOf("Option A", "Option B", "Option C", "Option D"),
                            correctOptionIndex = 3,
                            explanationZh = "選項 D 最符合段落主旨。",
                            selectedOptionIndex = 3,
                        ),
                        McqQuestion(
                            index = 1,
                            category = QuestionCategory.PARAPHRASING,
                            passage = null,
                            stem = "Select the closest paraphrase.",
                            options = listOf("P1", "P2", "P3", "P4"),
                            correctOptionIndex = 1,
                            explanationZh = "P2 為同義改寫。",
                            selectedOptionIndex = null,
                        ),
                    ),
                translationPrompt =
                    TranslationPrompt(
                        chinesePrompt = "科技進步大幅改變了人們的學習方式。",
                        referenceTranslations =
                            listOf(
                                "Technological advances have dramatically transformed the way people learn.",
                                "Advances in technology have greatly reshaped how people acquire knowledge.",
                            ),
                        keyHints = listOf("dramatically transform", "the way people learn"),
                    ),
                translationAnswer = "Technology progress greatly changed how people learn.",
                translationEvaluation =
                    TranslationEvaluation(
                        verdict = TranslationVerdict.CLOSE,
                        feedbackZh = "語意接近，但搭配詞可更自然。",
                        tipsZh = listOf("建議使用 technological advances。"),
                        referenceTranslations =
                            listOf(
                                "Technological advances have dramatically transformed the way people learn.",
                            ),
                        evaluatedAt = 1_700_000_500L,
                        modelId = "gemini-3.5-flash-lite",
                    ),
                selfChecked = false,
                generationModelId = "gemini-3-flash-preview",
                createdAt = 1_700_000_000L,
                completedAt = null,
            )

        val encoded = json.encodeToString(quiz)
        val decoded = json.decodeFromString<DailyQuiz>(encoded)
        assertEquals(quiz, decoded)
    }
}
