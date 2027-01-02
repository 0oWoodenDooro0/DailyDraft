package com.dailydraft.app.domain.quiz

import com.dailydraft.app.domain.quiz.GeminiJsonEnvelope.INVALID_OPTIONAL_STRING_SENTINEL
import com.dailydraft.app.domain.quiz.GeminiJsonEnvelope.invalidResponse
import com.dailydraft.app.domain.quiz.GeminiJsonEnvelope.optionalNormalizedString
import com.dailydraft.app.domain.quiz.GeminiJsonEnvelope.requiredNonBlankString
import com.dailydraft.app.domain.review.DegradedEventLogger
import com.dailydraft.app.domain.vocab.VocabularyWordNormalizer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

object VocabularyLookupResponseParser {
    const val MAX_BATCH_SIZE = 20
    private const val LOG_TAG = "VocabularyLookupResponseParser"

    fun parse(
        rawResponseBody: String,
        degradedEventLogger: DegradedEventLogger? = null,
    ): QuizAiResult<List<VocabularyLookupItem>> {
        val payloadObject =
            when (val envelope = GeminiJsonEnvelope.extractInnerJsonObject(rawResponseBody)) {
                is QuizAiResult.Success -> envelope.value
                is QuizAiResult.Failure -> return envelope
            }

        val entriesArray =
            payloadObject["entries"] as? JsonArray
                ?: return invalidResponse("Missing required 'entries' array.")

        val seenKeys = HashSet<String>()
        val results = ArrayList<VocabularyLookupItem>()
        var droppedCount = 0
        var malformedOptionalCount = 0
        var clampedCount = 0

        for (element in entriesArray) {
            val parsed = parseSingleEntry(element)
            if (parsed == null) {
                droppedCount++
            } else {
                val (normalizedKey, item, hadMalformedOptional) = parsed
                if (hadMalformedOptional) malformedOptionalCount++
                when {
                    !seenKeys.add(normalizedKey) -> droppedCount++
                    results.size >= MAX_BATCH_SIZE -> clampedCount++
                    else -> results.add(item)
                }
            }
        }

        if (droppedCount > 0 || malformedOptionalCount > 0 || clampedCount > 0) {
            degradedEventLogger?.warn(
                LOG_TAG,
                "status=\"DEGRADED\" component=\"$LOG_TAG\" event=\"vocabulary_lookup_partial_degraded\" " +
                    "valid=\"${results.size}\" dropped=\"$droppedCount\" " +
                    "malformedOptional=\"$malformedOptionalCount\" clamped=\"$clampedCount\"",
            )
        }

        return QuizAiResult.Success(results)
    }

    private fun parseSingleEntry(element: JsonElement): Triple<String, VocabularyLookupItem, Boolean>? {
        val obj = element as? JsonObject ?: return null
        val rawWord = obj.requiredNonBlankString("word") ?: return null
        val normalized = VocabularyWordNormalizer.normalize(rawWord) ?: return null
        val meaningZh = obj.requiredNonBlankString("meaningZh") ?: return null
        val (partOfSpeech, badPos) = optionalTrimmedField(obj, "partOfSpeech")
        val (collocation, badCollocation) = optionalTrimmedField(obj, "collocationOrExample")
        val item =
            VocabularyLookupItem(
                word = normalized.displayWord,
                partOfSpeech = partOfSpeech,
                meaningZh = meaningZh,
                collocationOrExample = collocation,
            )
        return Triple(normalized.normalizedKey, item, badPos || badCollocation)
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
}
