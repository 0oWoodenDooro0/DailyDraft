package com.dailydraft.app.domain.quiz

import com.dailydraft.app.domain.model.FocusArea
import com.dailydraft.app.domain.model.McqKeyVocabulary
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.TranslationPrompt
import com.dailydraft.app.domain.quiz.GeminiJsonEnvelope.INVALID_OPTIONAL_STRING_SENTINEL
import com.dailydraft.app.domain.quiz.GeminiJsonEnvelope.intOrNullStrict
import com.dailydraft.app.domain.quiz.GeminiJsonEnvelope.invalidResponse
import com.dailydraft.app.domain.quiz.GeminiJsonEnvelope.optionalNormalizedString
import com.dailydraft.app.domain.quiz.GeminiJsonEnvelope.optionalStringArrayFilteringBlank
import com.dailydraft.app.domain.quiz.GeminiJsonEnvelope.requiredNonBlankString
import com.dailydraft.app.domain.quiz.GeminiJsonEnvelope.requiredStringArrayFilteringBlank
import com.dailydraft.app.domain.quiz.GeminiJsonEnvelope.stringOrNull
import com.dailydraft.app.domain.review.DegradedEventLogger
import com.dailydraft.app.domain.vocab.VocabularyWordNormalizer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

object QuizGenerationResponseParser {
    const val EXPECTED_QUESTION_COUNT = 10
    const val EXPECTED_OPTION_COUNT = 4
    const val MAX_KEY_VOCABULARY_COUNT = 5
    private const val LOG_TAG = "QuizGenerationResponseParser"

    fun parse(
        rawResponseBody: String,
        degradedEventLogger: DegradedEventLogger? = null,
    ): QuizAiResult<GeneratedDailyQuiz> {
        val payloadObject =
            when (val envelope = GeminiJsonEnvelope.extractInnerJsonObject(rawResponseBody)) {
                is QuizAiResult.Success -> envelope.value
                is QuizAiResult.Failure -> return envelope
            }

        val questionsArray =
            payloadObject["questions"] as? JsonArray
                ?: return invalidResponse("Missing required 'questions' array.")
        if (questionsArray.size != EXPECTED_QUESTION_COUNT) {
            return invalidResponse("Expected $EXPECTED_QUESTION_COUNT questions but got ${questionsArray.size}.")
        }

        val questions = parseQuestions(questionsArray, degradedEventLogger)
        if (questions == null) {
            return invalidResponse("One or more items in 'questions' are invalid.")
        }

        val promptObject =
            payloadObject["translationPrompt"] as? JsonObject
                ?: return invalidResponse("Missing required 'translationPrompt' object.")
        val translationPrompt =
            parseTranslationPrompt(promptObject)
                ?: return invalidResponse("Invalid 'translationPrompt' payload.")

        return QuizAiResult.Success(
            GeneratedDailyQuiz(
                questions = questions,
                translationPrompt = translationPrompt,
            ),
        )
    }

    private fun parseQuestions(
        array: JsonArray,
        degradedEventLogger: DegradedEventLogger?,
    ): List<McqQuestion>? {
        val results = ArrayList<McqQuestion>(array.size)
        array.forEachIndexed { index, element ->
            val obj = element as? JsonObject ?: return null
            val question = parseQuestion(obj, index, degradedEventLogger) ?: return null
            results.add(question)
        }
        return results
    }

    private fun parseQuestion(
        obj: JsonObject,
        index: Int,
        degradedEventLogger: DegradedEventLogger?,
    ): McqQuestion? {
        val categoryRaw = obj.requiredNonBlankString("category") ?: return null
        val category = QuestionCategory.entries.firstOrNull { it.name == categoryRaw } ?: return null
        val focusArea = FocusArea.fromNameForCategoryOrNull(obj["focusArea"]?.stringOrNull(), category)

        val passage = obj.optionalNormalizedString("passage")
        if (passage == INVALID_OPTIONAL_STRING_SENTINEL) return null

        val stem = obj.requiredNonBlankString("stem") ?: return null
        val options = parseOptions(obj["options"] as? JsonArray) ?: return null

        val correctOptionIndex = obj["correctOptionIndex"].intOrNullStrict() ?: return null
        if (correctOptionIndex !in 0 until EXPECTED_OPTION_COUNT) return null

        val explanationZh = obj.requiredNonBlankString("explanationZh") ?: return null
        val keyVocabulary = parseKeyVocabulary(obj["keyVocabulary"], index, degradedEventLogger)

        return McqQuestion(
            index = index,
            category = category,
            focusArea = focusArea,
            passage = passage,
            stem = stem,
            options = options,
            correctOptionIndex = correctOptionIndex,
            explanationZh = explanationZh,
            selectedOptionIndex = null,
            keyVocabulary = keyVocabulary,
        )
    }

    private fun parseKeyVocabulary(
        element: JsonElement?,
        questionIndex: Int,
        degradedEventLogger: DegradedEventLogger?,
    ): List<McqKeyVocabulary> {
        if (element == null || element is JsonNull) return emptyList()
        val array = element as? JsonArray
        if (array == null) {
            logDegraded(
                degradedEventLogger,
                "status=\"DEGRADED\" component=\"$LOG_TAG\" event=\"invalid_key_vocabulary\" " +
                    "questionIndex=\"$questionIndex\" reason=\"not_an_array\"",
            )
            return emptyList()
        }

        val seenKeys = HashSet<String>()
        val results = ArrayList<McqKeyVocabulary>()
        var droppedCount = 0
        var malformedOptionalCount = 0
        var clampedCount = 0

        for (item in array) {
            val parsed = parseSingleKeyVocabulary(item)
            if (parsed == null) {
                droppedCount++
            } else {
                val (normalizedKey, vocabItem, hadMalformedOptional) = parsed
                if (hadMalformedOptional) malformedOptionalCount++
                when {
                    !seenKeys.add(normalizedKey) -> droppedCount++
                    results.size >= MAX_KEY_VOCABULARY_COUNT -> clampedCount++
                    else -> results.add(vocabItem)
                }
            }
        }

        if (droppedCount > 0 || malformedOptionalCount > 0 || clampedCount > 0) {
            logDegraded(
                degradedEventLogger,
                "status=\"DEGRADED\" component=\"$LOG_TAG\" event=\"key_vocabulary_degraded\" " +
                    "questionIndex=\"$questionIndex\" dropped=\"$droppedCount\" " +
                    "malformedOptional=\"$malformedOptionalCount\" clamped=\"$clampedCount\"",
            )
        }
        return results
    }

    private fun parseSingleKeyVocabulary(element: JsonElement): Triple<String, McqKeyVocabulary, Boolean>? {
        val obj = element as? JsonObject ?: return null
        val rawWord = obj.requiredNonBlankString("word") ?: return null
        val normalized = VocabularyWordNormalizer.normalize(rawWord) ?: return null
        val meaningZh = obj.requiredNonBlankString("meaningZh") ?: return null
        val (partOfSpeech, badPos) = optionalTrimmedField(obj, "partOfSpeech")
        val (collocation, badCollocation) = optionalTrimmedField(obj, "collocationOrExample")
        val vocabItem =
            McqKeyVocabulary(
                word = normalized.displayWord,
                partOfSpeech = partOfSpeech,
                meaningZh = meaningZh,
                collocationOrExample = collocation,
            )
        return Triple(normalized.normalizedKey, vocabItem, badPos || badCollocation)
    }

    private fun optionalTrimmedField(
        obj: JsonObject,
        key: String,
    ): Pair<String, Boolean> {
        val raw = obj.optionalNormalizedString(key)
        return if (raw == INVALID_OPTIONAL_STRING_SENTINEL) {
            "" to true
        } else {
            raw.orEmpty() to false
        }
    }

    private fun logDegraded(
        logger: DegradedEventLogger?,
        message: String,
    ) {
        logger?.warn(LOG_TAG, message)
    }

    private fun parseOptions(array: JsonArray?): List<String>? {
        if (array == null || array.size != EXPECTED_OPTION_COUNT) return null
        val results = ArrayList<String>(EXPECTED_OPTION_COUNT)
        for (item in array) {
            val trimmed = item.stringOrNull()?.trim()
            if (trimmed.isNullOrEmpty()) return null
            results.add(trimmed)
        }
        return results
    }

    private fun parseTranslationPrompt(obj: JsonObject): TranslationPrompt? {
        val chinesePrompt = obj.requiredNonBlankString("chinesePrompt") ?: return null
        val referenceTranslations =
            obj
                .requiredStringArrayFilteringBlank("referenceTranslations")
                ?.takeIf { it.isNotEmpty() }
                ?: return null
        val keyHints = obj.optionalStringArrayFilteringBlank("keyHints") ?: return null

        return TranslationPrompt(
            chinesePrompt = chinesePrompt,
            referenceTranslations = referenceTranslations,
            keyHints = keyHints,
        )
    }
}
