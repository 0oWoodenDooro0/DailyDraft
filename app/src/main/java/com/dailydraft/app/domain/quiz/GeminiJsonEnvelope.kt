package com.dailydraft.app.domain.quiz

import com.dailydraft.app.domain.model.QuizAiError
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

internal object GeminiJsonEnvelope {
    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = false
        }

    fun extractInnerJsonObject(rawResponseBody: String): QuizAiResult<JsonObject> {
        if (rawResponseBody.isBlank()) {
            return invalidResponse("Empty response body.")
        }

        val root =
            parseObject(rawResponseBody)
                ?: return invalidResponse("Response body is not valid JSON.")

        val candidates = root["candidates"] as? JsonArray
        if (candidates.isNullOrEmpty()) {
            return noCandidatesFailure(root)
        }

        val candidate =
            candidates.firstOrNull() as? JsonObject
                ?: return invalidResponse("Candidate entry is malformed.")

        val parts =
            (candidate["content"] as? JsonObject)
                ?.get("parts") as? JsonArray
                ?: return invalidResponse("Candidate content contained no parts.")

        val responseText =
            extractResponseText(parts)
                ?: return invalidResponse("Candidate content contained no structured JSON text.")

        val payloadObject =
            parseObject(responseText)
                ?: return invalidResponse("Structured JSON response is malformed or truncated.")

        return QuizAiResult.Success(payloadObject)
    }

    fun extractResponseText(parts: JsonArray): String? {
        val textParts =
            parts.mapNotNull { part ->
                val obj = part as? JsonObject ?: return@mapNotNull null
                val isThought = (obj["thought"] as? JsonPrimitive)?.booleanOrNull == true
                if (isThought) return@mapNotNull null
                obj["text"]?.stringOrNull()?.takeIf { it.isNotBlank() }
            }
        return if (textParts.isEmpty()) null else textParts.joinToString(separator = "")
    }

    fun invalidResponse(detail: String): QuizAiResult.Failure =
        QuizAiResult.Failure(QuizAiError.InvalidResponse(detail))

    fun JsonObject.requiredNonBlankString(key: String): String? =
        this[key]?.stringOrNull()?.trim()?.takeIf { it.isNotEmpty() }

    fun JsonObject.optionalNormalizedString(key: String): String? {
        val element = this[key] ?: return null
        if (element is JsonNull) return null
        val text = element.stringOrNull() ?: return INVALID_OPTIONAL_STRING_SENTINEL
        return text.trim().ifEmpty { null }
    }

    fun JsonObject.requiredStringArrayFilteringBlank(key: String): List<String>? {
        val array = this[key] as? JsonArray ?: return null
        val results = ArrayList<String>(array.size)
        for (item in array) {
            val text = item.stringOrNull() ?: return null
            val trimmed = text.trim()
            if (trimmed.isNotEmpty()) {
                results.add(trimmed)
            }
        }
        return results
    }

    fun JsonObject.optionalStringArrayFilteringBlank(key: String): List<String>? {
        val element = this[key] ?: return emptyList()
        if (element is JsonNull) return emptyList()
        return requiredStringArrayFilteringBlank(key)
    }

    fun JsonElement?.intOrNullStrict(): Int? {
        val primitive = this as? JsonPrimitive ?: return null
        if (primitive is JsonNull || primitive.isString) return null
        return primitive.intOrNull
    }

    fun JsonElement.stringOrNull(): String? {
        val primitive = this as? JsonPrimitive ?: return null
        return if (primitive.isString) primitive.content else null
    }

    private fun parseObject(raw: String): JsonObject? =
        try {
            json.parseToJsonElement(raw) as? JsonObject
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun noCandidatesFailure(root: JsonObject): QuizAiResult.Failure {
        val blockReason =
            (root["promptFeedback"] as? JsonObject)
                ?.get("blockReason")
                ?.stringOrNull()
        return if (!blockReason.isNullOrBlank()) {
            invalidResponse("Response was blocked ($blockReason).")
        } else {
            invalidResponse("Response contained no candidates.")
        }
    }

    const val INVALID_OPTIONAL_STRING_SENTINEL = "\u0000__INVALID_OPTIONAL_STRING__"
}
