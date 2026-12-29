package com.dailydraft.app.domain.review

import com.dailydraft.app.domain.model.GrammarCorrection
import com.dailydraft.app.domain.model.ReviewAiError
import com.dailydraft.app.domain.model.ReviewAiPayload
import com.dailydraft.app.domain.model.ReviewAiResult
import com.dailydraft.app.domain.model.VocabularyUpgrade
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

object ReviewResponseParser {
    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = false
        }

    fun parse(
        rawResponseBody: String,
        modelId: String,
    ): ReviewAiResult {
        if (rawResponseBody.isBlank()) {
            return failure("Empty response body.")
        }

        val root =
            parseObject(rawResponseBody)
                ?: return failure("Response body is not valid JSON.")

        val candidates = root["candidates"] as? JsonArray
        if (candidates.isNullOrEmpty()) {
            return noCandidatesFailure(root)
        }

        val candidate =
            candidates.firstOrNull() as? JsonObject
                ?: return failure("Candidate entry is malformed.")

        val parts =
            (candidate["content"] as? JsonObject)
                ?.get("parts") as? JsonArray
                ?: return failure("Candidate content contained no parts.")

        val responseText =
            extractResponseText(parts)
                ?: return failure("Candidate content contained no structured JSON text.")

        val payloadObject =
            parseObject(responseText)
                ?: return failure("Structured review JSON is malformed or truncated.")

        return parsePayload(payloadObject, modelId)
    }

    private fun noCandidatesFailure(root: JsonObject): ReviewAiResult {
        val blockReason =
            (root["promptFeedback"] as? JsonObject)
                ?.get("blockReason")
                ?.stringOrNull()
        return if (!blockReason.isNullOrBlank()) {
            failure("Response was blocked ($blockReason).")
        } else {
            failure("Response contained no candidates.")
        }
    }

    private fun parsePayload(
        payloadObject: JsonObject,
        modelId: String,
    ): ReviewAiResult {
        val grammarBand =
            parseBandScore(payloadObject, "grammarBand")
                ?: return failure("grammarBand must be a number between 1.0 and 9.0 in 0.5 increments.")
        val lexicalBand =
            parseBandScore(payloadObject, "lexicalBand")
                ?: return failure("lexicalBand must be a number between 1.0 and 9.0 in 0.5 increments.")

        val correctionsArray =
            payloadObject["corrections"] as? JsonArray
                ?: return failure("Missing required 'corrections' array.")
        val corrections =
            parseCorrections(correctionsArray)
                ?: return failure("One or more items in 'corrections' are invalid.")

        val upgradesArray =
            payloadObject["vocabularyUpgrades"] as? JsonArray
                ?: return failure("Missing required 'vocabularyUpgrades' array.")
        val upgrades =
            parseVocabularyUpgrades(upgradesArray)
                ?: return failure("One or more items in 'vocabularyUpgrades' are invalid.")

        val naturalRewrite =
            payloadObject.requiredNonBlankString("naturalRewrite")
                ?: return failure("Missing or blank 'naturalRewrite'.")
        val dailyFocus =
            payloadObject.requiredNonBlankString("dailyFocus")
                ?: return failure("Missing or blank 'dailyFocus'.")

        return ReviewAiResult.Success(
            ReviewAiPayload(
                modelId = modelId,
                grammarBand = grammarBand,
                lexicalBand = lexicalBand,
                corrections = corrections,
                vocabularyUpgrades = upgrades,
                naturalRewrite = naturalRewrite,
                dailyFocus = dailyFocus,
            ),
        )
    }

    internal fun extractResponseText(parts: JsonArray): String? {
        val textParts =
            parts.mapNotNull { part ->
                val obj = part as? JsonObject ?: return@mapNotNull null
                val isThought = (obj["thought"] as? JsonPrimitive)?.booleanOrNull == true
                if (isThought) return@mapNotNull null
                obj["text"]?.stringOrNull()?.takeIf { it.isNotBlank() }
            }
        return if (textParts.isEmpty()) null else textParts.joinToString(separator = "")
    }

    private fun parseBandScore(
        obj: JsonObject,
        key: String,
    ): Double? {
        val primitive = obj[key] as? JsonPrimitive ?: return null
        if (primitive is JsonNull || primitive.isString) return null
        val value = primitive.doubleOrNull ?: return null
        if (!value.isFinite() || value < 1.0 || value > 9.0) return null
        val doubled = value * 2.0
        if (doubled % 1.0 != 0.0) return null
        return value
    }

    private fun parseCorrections(array: JsonArray): List<GrammarCorrection>? {
        val results = ArrayList<GrammarCorrection>(array.size)
        for (item in array) {
            val obj = item as? JsonObject ?: return null
            val originalExcerpt = obj.requiredNonBlankString("originalExcerpt") ?: return null
            val suggestedCorrection = obj.requiredNonBlankString("suggestedCorrection") ?: return null
            val category = obj.requiredNonBlankString("category") ?: return null
            val explanation = obj.requiredNonBlankString("explanation") ?: return null

            val rawStart = obj["startOffset"].intOrNullStrict()
            val rawEnd = obj["endOffset"].intOrNullStrict()
            val (startOffset, endOffset) =
                if (
                    rawStart != null &&
                    rawEnd != null &&
                    rawStart >= 0 &&
                    rawEnd >= rawStart
                ) {
                    rawStart to rawEnd
                } else {
                    null to null
                }

            results.add(
                GrammarCorrection(
                    startOffset = startOffset,
                    endOffset = endOffset,
                    originalExcerpt = originalExcerpt,
                    correctedText = suggestedCorrection,
                    category = category,
                    explanation = explanation,
                ),
            )
        }
        return results
    }

    private fun parseVocabularyUpgrades(array: JsonArray): List<VocabularyUpgrade>? {
        val results = ArrayList<VocabularyUpgrade>(array.size)
        for (item in array) {
            val obj = item as? JsonObject ?: return null
            val expression = obj.requiredNonBlankString("expression") ?: return null
            val explanation = obj.requiredNonBlankString("explanation") ?: return null
            val exampleSentence = obj.requiredNonBlankString("exampleSentence") ?: return null
            results.add(
                VocabularyUpgrade(
                    expression = expression,
                    explanation = explanation,
                    exampleSentence = exampleSentence,
                ),
            )
        }
        return results
    }

    private fun parseObject(raw: String): JsonObject? =
        try {
            json.parseToJsonElement(raw) as? JsonObject
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun JsonObject.requiredNonBlankString(key: String): String? =
        this[key]?.stringOrNull()?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonElement.stringOrNull(): String? {
        val primitive = this as? JsonPrimitive ?: return null
        return if (primitive.isString) primitive.content else null
    }

    private fun JsonElement?.intOrNullStrict(): Int? {
        val primitive = this as? JsonPrimitive ?: return null
        if (primitive is JsonNull || primitive.isString) return null
        return primitive.intOrNull
    }

    private fun failure(reason: String): ReviewAiResult.Failure =
        ReviewAiResult.Failure(ReviewAiError.MalformedResponse(reason))
}
