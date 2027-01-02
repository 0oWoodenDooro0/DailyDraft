package com.dailydraft.app.domain.backup

import com.dailydraft.app.data.local.mapper.DailyQuizEntityMapper.toDomain
import com.dailydraft.app.data.local.mapper.DailyQuizEntityMapper.toEntity
import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.FocusArea
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.QuizSettings
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.model.TranslationEvaluation
import com.dailydraft.app.domain.model.TranslationPrompt
import com.dailydraft.app.domain.model.TranslationVerdict
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalBackupValidatorTest {
    @Test
    fun acceptsValidCompleteV2DocumentAndComputesSummary() {
        val doc = validDocument()
        val encoded = LocalBackupValidator.encode(doc)

        val parsed = LocalBackupValidator.parseAndValidate(encoded)

        assertTrue("Expected valid backup, got $parsed", parsed is BackupParseResult.Valid)
        val valid = parsed as BackupParseResult.Valid
        assertEquals(doc, valid.document)
        assertEquals(
            BackupSummary(
                dailyQuizCount = 2,
                completedQuizCount = 1,
                exportedAtMillis = 1_735_000_000_000L,
            ),
            valid.summary,
        )
    }

    @Test
    fun acceptsEmptyQuizListWithValidSettings() {
        val doc =
            LocalBackupDocument(
                schemaVersion = LocalBackupDocument.CURRENT_SCHEMA_VERSION,
                exportedAtMillis = 1_000L,
                dailyQuizzes = emptyList(),
                quizSettings =
                    BackupQuizSettings(
                        targetBand = TargetBand.BAND_7_5.name,
                        quizGeneratorModelId = QuizSettings.DEFAULT_QUIZ_GENERATOR_MODEL_ID,
                        translationEvaluatorModelId = QuizSettings.DEFAULT_TRANSLATION_EVALUATOR_MODEL_ID,
                    ),
                reminderSettings =
                    BackupReminderSettings(
                        enabled = false,
                        hour = 21,
                        minute = 0,
                    ),
            )

        val result = LocalBackupValidator.parseAndValidate(LocalBackupValidator.encode(doc))

        assertTrue(result is BackupParseResult.Valid)
        assertEquals(
            BackupSummary(dailyQuizCount = 0, completedQuizCount = 0, exportedAtMillis = 1_000L),
            (result as BackupParseResult.Valid).summary,
        )
    }

    @Test
    fun acceptsLegacyV2BackupWithoutFocusFieldsAndNewV2BackupWithFocusFields() {
        val legacyQuestionsJson =
            "[" +
                (0 until 10).joinToString(",") { idx ->
                    val cat = if (idx == 0) "VOCABULARY" else "GRAMMAR"
                    """{"index":$idx,"category":"$cat","stem":"S$idx",""" +
                        """"options":["A","B","C","D"],"correctOptionIndex":1,"explanationZh":"解$idx"}"""
                } + "]"
        val evalModel = QuizSettings.DEFAULT_TRANSLATION_EVALUATOR_MODEL_ID
        val legacyEvalJson =
            """{"verdict":"CLOSE","feedbackZh":"ok","tipsZh":["tip"],""" +
                """"referenceTranslations":["Ref."],"evaluatedAt":1000,"modelId":"$evalModel"}"""

        val legacyDoc =
            validDocument().let { base ->
                base.copy(
                    dailyQuizzes =
                        listOf(
                            base.dailyQuizzes.first().copy(
                                questionsJson = legacyQuestionsJson,
                                translationEvaluationJson = legacyEvalJson,
                            ),
                        ),
                )
            }
        val legacyParsed = LocalBackupValidator.parseAndValidate(LocalBackupValidator.encode(legacyDoc))
        assertTrue("Expected legacy backup to remain valid, got $legacyParsed", legacyParsed is BackupParseResult.Valid)

        val focusQuestions =
            sampleQuestions(selectedIndexForAll = 0).map { q ->
                q.copy(focusArea = FocusArea.entriesForCategory(q.category).first())
            }
        val focusEval =
            sampleEvaluation().copy(
                verdict = TranslationVerdict.CLOSE,
                weakFocusAreas = listOf(FocusArea.NATURAL_ACADEMIC_PHRASING),
            )
        val focusQuiz =
            DailyQuiz(
                dateKey = "2026-12-30",
                targetBand = TargetBand.BAND_7_5,
                questions = focusQuestions,
                translationPrompt = samplePrompt(),
                translationAnswer = "Draft",
                translationEvaluation = focusEval,
                selfChecked = false,
                generationModelId = QuizSettings.DEFAULT_QUIZ_GENERATOR_MODEL_ID,
                createdAt = 1_734_900_000_000L,
                completedAt = 1_734_900_600_000L,
            )
        val roundTripped = focusQuiz.toEntity().toDomain()
        assertEquals(focusQuiz, roundTripped)

        val focusDoc =
            validDocument().let { base ->
                base.copy(
                    dailyQuizzes =
                        listOf(
                            base.dailyQuizzes.first().copy(
                                questionsJson = json.encodeToString(focusQuestions),
                                translationEvaluationJson = json.encodeToString(focusEval),
                            ),
                        ),
                )
            }
        val focusParsed = LocalBackupValidator.parseAndValidate(LocalBackupValidator.encode(focusDoc))
        assertTrue("Expected focus-tagged backup to be valid, got $focusParsed", focusParsed is BackupParseResult.Valid)
    }

    @Test
    fun rejectsBlankMalformedTruncatedAndTrailingJson() {
        val encoded = LocalBackupValidator.encode(validDocument())
        val invalidPayloads =
            listOf(
                "",
                "   \n\t ",
                "{not-json",
                encoded.dropLast(5),
                "$encoded trailing",
                "[]",
                "{}",
            )
        for (payload in invalidPayloads) {
            val result = LocalBackupValidator.parseAndValidate(payload)
            assertTrue("Expected invalid for payload='$payload', got $result", result is BackupParseResult.Invalid)
        }
    }

    @Test
    fun rejectsMissingOrUnsupportedSchemaVersionIncludingV1() {
        assertInvalid(validDocument().copy(schemaVersion = 0))
        assertInvalid(validDocument().copy(schemaVersion = 1))
        assertInvalid(validDocument().copy(schemaVersion = 3))

        val missingSchemaJson =
            LocalBackupValidator
                .encode(validDocument())
                .replace(Regex(""""schemaVersion":\s*2,\s*"""), "")
        assertTrue(LocalBackupValidator.parseAndValidate(missingSchemaJson) is BackupParseResult.Invalid)
    }

    @Test
    fun rejectsInvalidOrDuplicateDateKeys() {
        val base = validDocument()
        val first = base.dailyQuizzes.first()
        val invalidDates =
            listOf(
                "",
                "2026-2-5",
                "2026/12/29",
                "2026-12-29 ",
                " 2026-12-29",
                "2026-02-29",
                "2026-02-30",
                "2026-13-01",
                "2026-00-10",
                "not-a-date",
            )
        for (badDate in invalidDates) {
            assertInvalid(base.copy(dailyQuizzes = listOf(first.copy(dateKey = badDate))))
        }

        // Duplicate dateKey
        assertInvalid(base.copy(dailyQuizzes = listOf(first, first.copy(createdAt = first.createdAt + 1_000L))))
    }

    @Test
    fun acceptsValidLeapYearDateKey() {
        val base = validDocument()
        val leapQuiz = base.dailyQuizzes.first().copy(dateKey = "2024-02-29")
        val result = LocalBackupValidator.validate(base.copy(dailyQuizzes = listOf(leapQuiz)))
        assertTrue("Expected valid leap year dateKey, got $result", result is BackupValidationResult.Valid)
    }

    @Test
    fun rejectsInvalidTargetBandNames() {
        val base = validDocument()
        val badBands = listOf("", "BAND_7", "BAND_7_5 ", " BAND_7_5", "band_7_5", "7.5")
        for (badBand in badBands) {
            assertInvalid(base.copy(quizSettings = base.quizSettings.copy(targetBand = badBand)))
            assertInvalid(base.copy(dailyQuizzes = listOf(base.dailyQuizzes.first().copy(targetBand = badBand))))
        }
    }

    @Test
    fun rejectsInvalidModelIdsAndReminderTimes() {
        val base = validDocument()
        val badModels = listOf("", "   ", "model with space", "bad/model", "bad?model", "bad#model", "bad\\model")
        for (badModel in badModels) {
            assertInvalid(base.copy(quizSettings = base.quizSettings.copy(quizGeneratorModelId = badModel)))
            assertInvalid(base.copy(quizSettings = base.quizSettings.copy(translationEvaluatorModelId = badModel)))
            assertInvalid(
                base.copy(dailyQuizzes = listOf(base.dailyQuizzes.first().copy(generationModelId = badModel))),
            )
        }

        assertInvalid(base.copy(reminderSettings = base.reminderSettings.copy(hour = -1)))
        assertInvalid(base.copy(reminderSettings = base.reminderSettings.copy(hour = 24)))
        assertInvalid(base.copy(reminderSettings = base.reminderSettings.copy(minute = -1)))
        assertInvalid(base.copy(reminderSettings = base.reminderSettings.copy(minute = 60)))
    }

    @Test
    fun rejectsInvalidQuestionsJsonBoundaries() {
        val base = validDocument()
        val quiz = base.dailyQuizzes.first()
        val validQuestions = sampleQuestions(selectedIndexForAll = 1)

        val badQuestionsPayloads =
            listOf(
                "{not-array",
                "[]",
                json.encodeToString(validQuestions.take(9)),
                json.encodeToString(validQuestions + validQuestions.first().copy(index = 10)),
                json.encodeToString(
                    validQuestions.replaceFirst { it.copy(options = it.options.take(3)) },
                ),
                json.encodeToString(
                    validQuestions.replaceFirst { it.copy(options = it.options + "Extra option") },
                ),
                json.encodeToString(
                    validQuestions.replaceFirst { it.copy(options = listOf("A", " ", "C", "D")) },
                ),
                json.encodeToString(
                    validQuestions.replaceFirst { it.copy(stem = "  ") },
                ),
                json.encodeToString(
                    validQuestions.replaceFirst { it.copy(explanationZh = "") },
                ),
                json.encodeToString(
                    validQuestions.replaceFirst { it.copy(correctOptionIndex = -1) },
                ),
                json.encodeToString(
                    validQuestions.replaceFirst { it.copy(correctOptionIndex = 4) },
                ),
                json.encodeToString(
                    validQuestions.replaceFirst { it.copy(selectedOptionIndex = -1) },
                ),
                json.encodeToString(
                    validQuestions.replaceFirst { it.copy(selectedOptionIndex = 4) },
                ),
                json.encodeToString(
                    validQuestions.replaceFirst { it.copy(index = 1) },
                ),
                json.encodeToString(
                    validQuestions.replaceFirst { it.copy(index = -1) },
                ),
                json.encodeToString(
                    validQuestions.replaceFirst { it.copy(index = 10) },
                ),
                json
                    .encodeToString(validQuestions)
                    .replace("VOCABULARY", "LISTENING"),
            )

        for (payload in badQuestionsPayloads) {
            assertInvalid(base.copy(dailyQuizzes = listOf(quiz.copy(questionsJson = payload))))
        }
    }

    @Test
    fun rejectsInvalidTranslationPromptJson() {
        val base = validDocument()
        val quiz = base.dailyQuizzes.first()
        val validPrompt = samplePrompt()

        val badPrompts =
            listOf(
                "{bad",
                "[]",
                json.encodeToString(validPrompt.copy(chinesePrompt = "  ")),
                json.encodeToString(validPrompt.copy(referenceTranslations = emptyList())),
                json.encodeToString(validPrompt.copy(referenceTranslations = listOf("  "))),
                json.encodeToString(validPrompt.copy(referenceTranslations = listOf("Valid", ""))),
            )

        for (payload in badPrompts) {
            assertInvalid(base.copy(dailyQuizzes = listOf(quiz.copy(translationPromptJson = payload))))
        }
    }

    @Test
    fun rejectsInvalidTranslationEvaluationJson() {
        val base = validDocument()
        val quiz = base.dailyQuizzes.first()
        val validEval = sampleEvaluation()

        val badEvals =
            listOf(
                "{bad",
                "[]",
                json.encodeToString(validEval.copy(feedbackZh = "  ")),
                json.encodeToString(validEval.copy(referenceTranslations = emptyList())),
                json.encodeToString(validEval.copy(referenceTranslations = listOf(" "))),
                json.encodeToString(validEval.copy(modelId = "bad model/id")),
                json.encodeToString(validEval).replace("PASS", "EXCELLENT"),
            )

        for (payload in badEvals) {
            assertInvalid(base.copy(dailyQuizzes = listOf(quiz.copy(translationEvaluationJson = payload))))
        }
    }

    private fun List<McqQuestion>.replaceFirst(transform: (McqQuestion) -> McqQuestion): List<McqQuestion> =
        listOf(transform(first())) + drop(1)

    private fun assertInvalid(document: LocalBackupDocument) {
        val result = LocalBackupValidator.validate(document)
        assertTrue("Expected invalid for $document, got $result", result is BackupValidationResult.Invalid)
    }

    companion object {
        private val json = Json { encodeDefaults = true }

        fun sampleQuestions(selectedIndexForAll: Int? = null): List<McqQuestion> =
            (0 until 10).map { idx ->
                val category = QuestionCategory.entries[idx % QuestionCategory.entries.size]
                McqQuestion(
                    index = idx,
                    category = category,
                    passage = if (category == QuestionCategory.READING) "Short reading passage $idx." else null,
                    stem = "Question stem $idx?",
                    options = listOf("Option A $idx", "Option B $idx", "Option C $idx", "Option D $idx"),
                    correctOptionIndex = idx % 4,
                    explanationZh = "繁體中文解析 $idx",
                    selectedOptionIndex = selectedIndexForAll,
                )
            }

        fun samplePrompt(): TranslationPrompt =
            TranslationPrompt(
                chinesePrompt = "儘管都市生活節奏緊湊，許多人仍重視週末與家人相處的時光。",
                referenceTranslations =
                    listOf(
                        "Despite the fast pace of urban life, many people still value spending weekends with their families.",
                        "Even though city life is hectic, lots of people cherish weekend time with family.",
                    ),
                keyHints = listOf("urban life", "despite"),
            )

        fun sampleEvaluation(): TranslationEvaluation =
            TranslationEvaluation(
                verdict = TranslationVerdict.PASS,
                feedbackZh = "語意準確，句型流暢。",
                tipsZh = listOf("可用 urban life 取代 city life 讓用詞更學術。"),
                referenceTranslations = samplePrompt().referenceTranslations,
                evaluatedAt = 1_734_999_500_000L,
                modelId = QuizSettings.DEFAULT_TRANSLATION_EVALUATOR_MODEL_ID,
            )

        fun validDocument(): LocalBackupDocument =
            LocalBackupDocument(
                schemaVersion = LocalBackupDocument.CURRENT_SCHEMA_VERSION,
                exportedAtMillis = 1_735_000_000_000L,
                dailyQuizzes =
                    listOf(
                        BackupDailyQuiz(
                            dateKey = "2026-12-28",
                            targetBand = TargetBand.BAND_7_5.name,
                            questionsJson = json.encodeToString(sampleQuestions(selectedIndexForAll = 0)),
                            translationPromptJson = json.encodeToString(samplePrompt()),
                            translationAnswer = "Despite the fast pace of city life, many people value family time.",
                            translationEvaluationJson = json.encodeToString(sampleEvaluation()),
                            selfChecked = false,
                            generationModelId = QuizSettings.DEFAULT_QUIZ_GENERATOR_MODEL_ID,
                            createdAt = 1_734_900_000_000L,
                            completedAt = 1_734_900_600_000L,
                        ),
                        BackupDailyQuiz(
                            dateKey = "2026-12-29",
                            targetBand = TargetBand.BAND_8_0.name,
                            questionsJson = json.encodeToString(sampleQuestions(selectedIndexForAll = null)),
                            translationPromptJson = json.encodeToString(samplePrompt()),
                            translationAnswer = "",
                            translationEvaluationJson = null,
                            selfChecked = false,
                            generationModelId = QuizSettings.DEFAULT_QUIZ_GENERATOR_MODEL_ID,
                            createdAt = 1_734_986_400_000L,
                            completedAt = null,
                        ),
                    ),
                quizSettings =
                    BackupQuizSettings(
                        targetBand = TargetBand.BAND_7_5.name,
                        quizGeneratorModelId = QuizSettings.DEFAULT_QUIZ_GENERATOR_MODEL_ID,
                        translationEvaluatorModelId = QuizSettings.DEFAULT_TRANSLATION_EVALUATOR_MODEL_ID,
                    ),
                reminderSettings =
                    BackupReminderSettings(
                        enabled = true,
                        hour = 21,
                        minute = 30,
                    ),
            )
    }
}
