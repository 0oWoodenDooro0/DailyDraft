package com.dailydraft.app.domain.backup

import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.QuizSettings
import com.dailydraft.app.domain.model.ReminderSettings
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.model.TranslationEvaluation
import com.dailydraft.app.domain.model.TranslationPrompt
import com.dailydraft.app.domain.quiz.QuizGenerationResponseParser
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.format.DateTimeParseException

object LocalBackupValidator {
    private val json =
        Json {
            encodeDefaults = true
            prettyPrint = true
            ignoreUnknownKeys = true
            isLenient = false
            allowSpecialFloatingPointValues = false
        }

    private val validTargetBands = TargetBand.entries.map { it.name }.toSet()
    private val supportedSchemaVersions =
        setOf(
            LocalBackupDocument.LEGACY_V2_SCHEMA_VERSION,
            LocalBackupDocument.CURRENT_SCHEMA_VERSION,
        )
    private val dateKeyRegex = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    fun encode(document: LocalBackupDocument): String = json.encodeToString(document)

    fun parseAndValidate(jsonText: String): BackupParseResult {
        if (jsonText.isBlank()) {
            return BackupParseResult.Invalid("Backup file is empty.")
        }

        val document =
            try {
                json.decodeFromString<LocalBackupDocument>(jsonText)
            } catch (_: SerializationException) {
                return BackupParseResult.Invalid("Backup file is not valid DailyDraft JSON.")
            } catch (_: IllegalArgumentException) {
                return BackupParseResult.Invalid("Backup file is malformed or has an unsupported structure.")
            }

        return when (val validation = validate(document)) {
            is BackupValidationResult.Valid -> BackupParseResult.Valid(document, validation.summary)
            is BackupValidationResult.Invalid -> BackupParseResult.Invalid(validation.reason)
        }
    }

    fun validate(document: LocalBackupDocument): BackupValidationResult {
        val validationError =
            if (document.schemaVersion !in supportedSchemaVersions) {
                "Unsupported backup schema version: ${document.schemaVersion}. " +
                    "Expected ${LocalBackupDocument.LEGACY_V2_SCHEMA_VERSION} or " +
                    "${LocalBackupDocument.CURRENT_SCHEMA_VERSION}."
            } else {
                validateQuizSettings(document.quizSettings)
                    ?: validateReminderSettings(document.reminderSettings)
                    ?: validateDailyQuizzes(document.dailyQuizzes)
                    ?: LocalBackupEntryValidators.validateVocabularyEntries(
                        entries = document.vocabularyEntries,
                        isValidDateKey = ::isValidDateKey,
                    )
                    ?: LocalBackupEntryValidators.validateCategoryDifficulties(document.categoryDifficulties)
            }
        if (validationError != null) {
            return BackupValidationResult.Invalid(validationError)
        }
        val vocabularyEntryCount =
            if (document.schemaVersion == LocalBackupDocument.LEGACY_V2_SCHEMA_VERSION) {
                0
            } else {
                document.vocabularyEntries.size
            }
        return BackupValidationResult.Valid(
            BackupSummary(
                dailyQuizCount = document.dailyQuizzes.size,
                completedQuizCount = document.dailyQuizzes.count { it.completedAt != null },
                exportedAtMillis = document.exportedAtMillis,
                vocabularyEntryCount = vocabularyEntryCount,
            ),
        )
    }

    private fun validateQuizSettings(settings: BackupQuizSettings): String? {
        if (settings.targetBand !in validTargetBands) {
            return "Invalid targetBand in backup quiz settings: '${settings.targetBand}'."
        }
        if (!QuizSettings.isValidModelId(settings.quizGeneratorModelId)) {
            return "Invalid quizGeneratorModelId in backup quiz settings."
        }
        if (!QuizSettings.isValidModelId(settings.translationEvaluatorModelId)) {
            return "Invalid translationEvaluatorModelId in backup quiz settings."
        }
        return null
    }

    private fun validateReminderSettings(settings: BackupReminderSettings): String? {
        if (!ReminderSettings.isValidTime(settings.hour, settings.minute)) {
            return "Invalid reminder time in backup settings."
        }
        return null
    }

    private fun validateDailyQuizzes(quizzes: List<BackupDailyQuiz>): String? {
        val seenDateKeys = HashSet<String>(quizzes.size)
        return quizzes.firstNotNullOfOrNull { quiz ->
            when {
                !isValidDateKey(quiz.dateKey) -> "Daily quiz has invalid dateKey: '${quiz.dateKey}'."
                !seenDateKeys.add(quiz.dateKey) -> "Duplicate daily quiz dateKey: '${quiz.dateKey}'."
                else -> validateSingleQuiz(quiz)
            }
        }
    }

    private fun validateSingleQuiz(quiz: BackupDailyQuiz): String? =
        when {
            quiz.targetBand !in validTargetBands -> {
                "Daily quiz ${quiz.dateKey} has invalid targetBand: '${quiz.targetBand}'."
            }

            !QuizSettings.isValidModelId(quiz.generationModelId) -> {
                "Daily quiz ${quiz.dateKey} has invalid generationModelId."
            }

            !isValidQuestionsJson(quiz.questionsJson) -> {
                "Daily quiz ${quiz.dateKey} has invalid questionsJson."
            }

            !isValidTranslationPromptJson(quiz.translationPromptJson) -> {
                "Daily quiz ${quiz.dateKey} has invalid translationPromptJson."
            }

            quiz.translationEvaluationJson != null &&
                !isValidTranslationEvaluationJson(quiz.translationEvaluationJson) -> {
                "Daily quiz ${quiz.dateKey} has invalid translationEvaluationJson."
            }

            else -> {
                LocalBackupEntryValidators.validateCategoryBandsJson(quiz.categoryBandsJson, quiz.dateKey, json)
                    ?: LocalBackupEntryValidators.validateTargetVocabularyWordsJson(
                        quiz.targetVocabularyWordsJson,
                        quiz.dateKey,
                        json,
                    )
            }
        }

    private fun isValidDateKey(dateKey: String): Boolean {
        if (!dateKeyRegex.matches(dateKey)) return false
        return try {
            LocalDate.parse(dateKey).toString() == dateKey
        } catch (_: DateTimeParseException) {
            false
        }
    }

    private fun isValidQuestionsJson(raw: String): Boolean {
        val questions =
            try {
                json.decodeFromString<List<McqQuestion>>(raw)
            } catch (_: SerializationException) {
                return false
            } catch (_: IllegalArgumentException) {
                return false
            }
        if (questions.size != QuizGenerationResponseParser.EXPECTED_QUESTION_COUNT) return false
        val validIndexRange = 0 until QuizGenerationResponseParser.EXPECTED_QUESTION_COUNT
        val seenIndices = HashSet<Int>(questions.size)
        val validOptionRange = 0 until QuizGenerationResponseParser.EXPECTED_OPTION_COUNT
        return questions.all { question ->
            val hasValidIndex = question.index in validIndexRange && seenIndices.add(question.index)
            val hasValidOptions =
                question.options.size == QuizGenerationResponseParser.EXPECTED_OPTION_COUNT &&
                    question.options.all { it.isNotBlank() }
            val hasValidSelected =
                question.selectedOptionIndex == null || question.selectedOptionIndex in validOptionRange
            val hasValidText = question.stem.isNotBlank() && question.explanationZh.isNotBlank()
            hasValidIndex &&
                hasValidOptions &&
                hasValidSelected &&
                hasValidText &&
                question.correctOptionIndex in validOptionRange
        }
    }

    private fun isValidTranslationPromptJson(raw: String): Boolean {
        val prompt =
            try {
                json.decodeFromString<TranslationPrompt>(raw)
            } catch (_: SerializationException) {
                return false
            } catch (_: IllegalArgumentException) {
                return false
            }
        return prompt.chinesePrompt.isNotBlank() &&
            prompt.referenceTranslations.isNotEmpty() &&
            prompt.referenceTranslations.all { it.isNotBlank() }
    }

    private fun isValidTranslationEvaluationJson(raw: String): Boolean {
        val evaluation =
            try {
                json.decodeFromString<TranslationEvaluation>(raw)
            } catch (_: SerializationException) {
                return false
            } catch (_: IllegalArgumentException) {
                return false
            }
        val validRefs =
            evaluation.referenceTranslations.isNotEmpty() &&
                evaluation.referenceTranslations.all { it.isNotBlank() }
        return evaluation.feedbackZh.isNotBlank() &&
            validRefs &&
            QuizSettings.isValidModelId(evaluation.modelId)
    }
}
