package com.dailydraft.app.domain.quiz

import com.dailydraft.app.domain.model.FocusArea
import com.dailydraft.app.domain.model.TranslationVerdict
import com.dailydraft.app.domain.quiz.GeminiJsonEnvelope.invalidResponse
import com.dailydraft.app.domain.quiz.GeminiJsonEnvelope.requiredNonBlankString
import com.dailydraft.app.domain.quiz.GeminiJsonEnvelope.requiredStringArrayFilteringBlank
import com.dailydraft.app.domain.quiz.GeminiJsonEnvelope.stringOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

object TranslationEvalResponseParser {
    fun parse(rawResponseBody: String): QuizAiResult<TranslationEvaluationResult> {
        val payloadObject =
            when (val envelope = GeminiJsonEnvelope.extractInnerJsonObject(rawResponseBody)) {
                is QuizAiResult.Success -> envelope.value
                is QuizAiResult.Failure -> return envelope
            }

        val verdictRaw =
            payloadObject.requiredNonBlankString("verdict")
                ?: return invalidResponse("Missing required 'verdict' field.")
        val verdict =
            TranslationVerdict.entries.firstOrNull { it.name == verdictRaw }
                ?: return invalidResponse("Unknown translation verdict '$verdictRaw'.")

        val feedbackZh =
            payloadObject.requiredNonBlankString("feedbackZh")
                ?: return invalidResponse("Missing or blank 'feedbackZh' field.")

        val tipsZh =
            payloadObject.requiredStringArrayFilteringBlank("tipsZh")
                ?: return invalidResponse("Invalid 'tipsZh' array.")

        val referenceTranslations =
            payloadObject
                .requiredStringArrayFilteringBlank("referenceTranslations")
                ?.takeIf { it.isNotEmpty() }
                ?: return invalidResponse("Missing or empty 'referenceTranslations' array.")

        val weakFocusAreas = parseWeakFocusAreas(payloadObject)

        return QuizAiResult.Success(
            TranslationEvaluationResult(
                verdict = verdict,
                feedbackZh = feedbackZh,
                tipsZh = tipsZh,
                referenceTranslations = referenceTranslations,
                weakFocusAreas = weakFocusAreas,
            ),
        )
    }

    private fun parseWeakFocusAreas(payloadObject: JsonObject): List<FocusArea> {
        val array = payloadObject["weakFocusAreas"] as? JsonArray ?: return emptyList()
        return array
            .mapNotNull { element -> FocusArea.fromNameForTranslationOrNull(element.stringOrNull()) }
            .distinct()
    }
}
