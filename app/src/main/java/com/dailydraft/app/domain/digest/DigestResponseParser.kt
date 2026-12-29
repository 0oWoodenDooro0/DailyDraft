package com.dailydraft.app.domain.digest

import com.dailydraft.app.domain.model.ReviewAiError
import com.dailydraft.app.domain.review.ReviewResponseParser
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

object DigestResponseParser {
    const val MAX_PATTERNS = 3
    const val MAX_EXAMPLES_PER_PATTERN = 3
    const val MAX_PRACTICE_SENTENCES_PER_PATTERN = 2

    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = false
        }

    fun parse(
        rawResponseBody: String,
        modelId: String,
    ): DigestAiResult {
        if (rawResponseBody.isBlank()) {
            return failure("Empty response body.")
        }

        val root =
            parseObject(rawResponseBody)
                ?: return failure("Response body is not valid JSON.")

        val candidates = root["candidates"] as? JsonArray
        if (candidates.isNullOrEmpty()) {
            val blockReason =
                (root["promptFeedback"] as? JsonObject)
                    ?.get("blockReason")
                    ?.stringOrNull()
            val reason =
                if (!blockReason.isNullOrBlank()) {
                    "Response was blocked ($blockReason)."
                } else {
                    "Response contained no candidates."
                }
            return failure(reason)
        }

        val candidate =
            candidates.firstOrNull() as? JsonObject
                ?: return failure("Candidate entry is malformed.")

        val parts =
            (candidate["content"] as? JsonObject)
                ?.get("parts") as? JsonArray
                ?: return failure("Candidate content contained no parts.")

        val responseText =
            ReviewResponseParser.extractResponseText(parts)
                ?: return failure("Candidate content contained no structured JSON text.")

        val payloadObject =
            parseObject(responseText)
                ?: return failure("Structured digest JSON is malformed or truncated.")

        val patternsArray =
            payloadObject["patterns"] as? JsonArray
                ?: return failure("Missing required 'patterns' array.")
        if (patternsArray.isEmpty()) {
            return failure("Digest response contained no mistake patterns.")
        }

        val patterns =
            parsePatterns(patternsArray)
                ?: return failure("One or more items in 'patterns' are invalid.")

        return DigestAiResult.Success(
            DigestAiPayload(
                modelId = modelId,
                patterns = patterns.take(MAX_PATTERNS),
            ),
        )
    }

    private fun parsePatterns(array: JsonArray): List<MistakePattern>? {
        val results = ArrayList<MistakePattern>(minOf(array.size, MAX_PATTERNS))
        for (item in array.take(MAX_PATTERNS)) {
            val obj = item as? JsonObject ?: return null
            val title = obj.requiredNonBlankString("title") ?: return null
            val category = obj.requiredNonBlankString("category") ?: return null
            val summary = obj.requiredNonBlankString("summary") ?: return null
            val occurrenceCount = (obj["occurrenceCount"].intOrNullStrict() ?: 1).coerceAtLeast(1)

            val examples = parseExamples(obj["examples"]) ?: return null
            val practiceSentences = parsePracticeSentences(obj["practiceSentences"]) ?: return null

            results.add(
                MistakePattern(
                    title = title,
                    category = category,
                    occurrenceCount = occurrenceCount,
                    summary = summary,
                    examples = examples,
                    practiceSentences = practiceSentences,
                ),
            )
        }
        return results
    }

    private fun parseExamples(element: JsonElement?): List<String>? {
        if (element == null || element is JsonNull) return emptyList()
        val array = element as? JsonArray ?: return null
        return array
            .mapNotNull { item ->
                item.stringOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            }.take(MAX_EXAMPLES_PER_PATTERN)
    }

    private fun parsePracticeSentences(element: JsonElement?): List<PracticeSentence>? {
        if (element == null || element is JsonNull) return emptyList()
        val array = element as? JsonArray ?: return null
        val results = ArrayList<PracticeSentence>(minOf(array.size, MAX_PRACTICE_SENTENCES_PER_PATTERN))
        for (item in array.take(MAX_PRACTICE_SENTENCES_PER_PATTERN)) {
            val obj = item as? JsonObject ?: return null
            val prompt = obj.requiredNonBlankString("prompt") ?: return null
            val suggestedCorrection = obj.requiredNonBlankString("suggestedCorrection") ?: return null
            val focusNote = obj.requiredNonBlankString("focusNote") ?: return null
            results.add(
                PracticeSentence(
                    prompt = prompt,
                    suggestedCorrection = suggestedCorrection,
                    focusNote = focusNote,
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

    private fun failure(reason: String): DigestAiResult.Failure =
        DigestAiResult.Failure(ReviewAiError.MalformedResponse(reason))
}
