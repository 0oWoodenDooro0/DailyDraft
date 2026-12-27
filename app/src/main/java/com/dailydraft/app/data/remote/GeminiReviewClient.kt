package com.dailydraft.app.data.remote

import com.dailydraft.app.domain.model.ConnectionTestResult
import com.dailydraft.app.domain.model.ReviewAiError
import com.dailydraft.app.domain.model.ReviewAiResult
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewSettings
import com.dailydraft.app.domain.repository.ApiKeyStore
import com.dailydraft.app.domain.repository.ModelSettingsRepository
import com.dailydraft.app.domain.review.ReviewAiClient
import com.dailydraft.app.domain.review.ReviewResponseParser
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

class GeminiReviewClient(
    private val okHttpClient: OkHttpClient,
    private val apiKeyStore: ApiKeyStore,
    private val modelSettingsRepository: ModelSettingsRepository,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ReviewAiClient {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun reviewEntry(textSnapshot: String, depth: ReviewDepth): ReviewAiResult =
        withContext(ioDispatcher) {
            val apiKey = apiKeyStore.getApiKey()?.trim()
            if (apiKey.isNullOrEmpty()) {
                return@withContext ReviewAiResult.Failure(ReviewAiError.MissingApiKey)
            }
            val modelId = modelSettingsRepository.getSettings().modelIdFor(depth).trim()
            if (!ReviewSettings.isValidModelId(modelId)) {
                return@withContext ReviewAiResult.Failure(ReviewAiError.InvalidModel(modelId))
            }

            val url = buildGenerateContentUrl(modelId)
                ?: return@withContext ReviewAiResult.Failure(ReviewAiError.InvalidModel(modelId))

            val payload = buildReviewRequestBody(textSnapshot, depth).toString()
            when (val httpResult = executeGenerateContent(url, apiKey, modelId, payload)) {
                is HttpOutcome.Success -> ReviewResponseParser.parse(httpResult.body, modelId)
                is HttpOutcome.Error -> ReviewAiResult.Failure(httpResult.error)
            }
        }

    override suspend fun testConnection(apiKey: String, modelId: String): ConnectionTestResult =
        withContext(ioDispatcher) {
            val trimmedKey = apiKey.trim()
            if (trimmedKey.isEmpty()) {
                return@withContext ConnectionTestResult.Failure(ReviewAiError.MissingApiKey)
            }
            val trimmedModel = modelId.trim()
            if (!ReviewSettings.isValidModelId(trimmedModel)) {
                return@withContext ConnectionTestResult.Failure(ReviewAiError.InvalidModel(trimmedModel))
            }

            val url = buildGenerateContentUrl(trimmedModel)
                ?: return@withContext ConnectionTestResult.Failure(ReviewAiError.InvalidModel(trimmedModel))

            val startedNanos = System.nanoTime()
            val payload = buildConnectionProbeBody().toString()
            when (val httpResult = executeGenerateContent(url, trimmedKey, trimmedModel, payload)) {
                is HttpOutcome.Success -> {
                    if (!hasValidCandidateJson(httpResult.body)) {
                        ConnectionTestResult.Failure(
                            ReviewAiError.MalformedResponse("Connection probe returned an unexpected response."),
                        )
                    } else {
                        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos)
                            .coerceAtLeast(0L)
                        ConnectionTestResult.Success(modelId = trimmedModel, latencyMs = elapsedMs)
                    }
                }
                is HttpOutcome.Error -> ConnectionTestResult.Failure(httpResult.error)
            }
        }

    private fun buildGenerateContentUrl(modelId: String): HttpUrl? =
        baseUrl.trimEnd('/')
            .toHttpUrlOrNull()
            ?.newBuilder()
            ?.addPathSegment("v1beta")
            ?.addPathSegment("models")
            ?.addPathSegment("$modelId:generateContent")
            ?.build()

    private fun executeGenerateContent(
        url: HttpUrl,
        apiKey: String,
        modelId: String,
        jsonBody: String,
    ): HttpOutcome {
        val request = Request.Builder()
            .url(url)
            .addHeader(API_KEY_HEADER, apiKey)
            .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return try {
            okHttpClient.newCall(request).execute().use { response ->
                val responseBody = response.body.string()
                if (response.isSuccessful) {
                    HttpOutcome.Success(responseBody)
                } else {
                    HttpOutcome.Error(mapHttpError(response.code, responseBody, modelId, apiKey))
                }
            }
        } catch (_: SocketTimeoutException) {
            HttpOutcome.Error(ReviewAiError.NetworkTimeout)
        } catch (_: UnknownHostException) {
            HttpOutcome.Error(ReviewAiError.Offline)
        } catch (_: ConnectException) {
            HttpOutcome.Error(ReviewAiError.Offline)
        } catch (_: NoRouteToHostException) {
            HttpOutcome.Error(ReviewAiError.Offline)
        } catch (ioe: IOException) {
            HttpOutcome.Error(
                ReviewAiError.UnknownError(
                    detail = sanitizeErrorText(ioe.message ?: "Network I/O error", apiKey),
                    transient = true,
                ),
            )
        }
    }

    private fun mapHttpError(
        code: Int,
        responseBody: String,
        modelId: String,
        apiKey: String,
    ): ReviewAiError {
        val extractedMessage = extractApiErrorMessage(responseBody)
        val sanitized = sanitizeErrorText(extractedMessage ?: "Request failed", apiKey)

        return when (code) {
            401, 403 -> ReviewAiError.InvalidApiKey
            404 -> ReviewAiError.InvalidModel(modelId)
            429 -> ReviewAiError.QuotaExceeded
            503 -> ReviewAiError.ServiceUnavailable
            400 -> if (isInvalidApiKeyError(responseBody)) {
                ReviewAiError.InvalidApiKey
            } else {
                ReviewAiError.UnknownError(httpCode = code, detail = sanitized, transient = false)
            }
            in 500..599 -> ReviewAiError.UnknownError(
                httpCode = code,
                detail = sanitized,
                transient = true,
            )
            else -> ReviewAiError.UnknownError(
                httpCode = code,
                detail = sanitized,
                transient = false,
            )
        }
    }

    private fun extractApiErrorMessage(body: String): String? =
        try {
            val root = json.parseToJsonElement(body).jsonObject
            root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun isInvalidApiKeyError(body: String): Boolean {
        if (body.contains("API_KEY_INVALID", ignoreCase = true)) return true
        return try {
            val details = json.parseToJsonElement(body)
                .jsonObject["error"]
                ?.jsonObject
                ?.get("details")
                ?.jsonArray
            details?.any { item ->
                (item as? JsonObject)?.get("reason")?.jsonPrimitive?.content == "API_KEY_INVALID"
            } == true
        } catch (_: SerializationException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private fun hasValidCandidateJson(rawBody: String): Boolean {
        return try {
            val root = json.parseToJsonElement(rawBody).jsonObject
            val candidates = root["candidates"] as? JsonArray ?: return false
            if (candidates.isEmpty()) return false
            val parts = (candidates.first() as? JsonObject)
                ?.get("content")?.jsonObject
                ?.get("parts") as? JsonArray ?: return false
            val text = parts.mapNotNull { part ->
                val obj = part as? JsonObject ?: return@mapNotNull null
                if ((obj["thought"] as? JsonPrimitive)?.booleanOrNull == true) return@mapNotNull null
                obj["text"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            }.joinToString(separator = "")
            if (text.isBlank()) return false
            json.parseToJsonElement(text) is JsonObject
        } catch (_: SerializationException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private fun sanitizeErrorText(text: String, apiKey: String): String {
        val redacted = if (apiKey.isNotEmpty()) {
            text.replace(apiKey, "[REDACTED]")
        } else {
            text
        }
        return redacted.trim().take(MAX_ERROR_DETAIL_LENGTH).ifEmpty { "Unexpected error" }
    }

    private fun buildReviewRequestBody(textSnapshot: String, depth: ReviewDepth): JsonObject {
        val thinkingLevel = when (depth) {
            ReviewDepth.STANDARD -> "LOW"
            ReviewDepth.DEEPER -> "HIGH"
        }
        return buildJsonObject {
            put("systemInstruction", buildJsonObject {
                put("parts", buildJsonArray {
                    add(buildJsonObject { put("text", REVIEW_SYSTEM_INSTRUCTION) })
                })
            })
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", textSnapshot) })
                    })
                })
            })
            put("generationConfig", buildJsonObject {
                put("responseMimeType", "application/json")
                put("responseSchema", REVIEW_RESPONSE_SCHEMA)
                put("thinkingConfig", buildJsonObject {
                    put("thinkingLevel", thinkingLevel)
                })
            })
        }
    }

    private fun buildConnectionProbeBody(): JsonObject = buildJsonObject {
        put("contents", buildJsonArray {
            add(buildJsonObject {
                put("role", "user")
                put("parts", buildJsonArray {
                    add(buildJsonObject { put("text", "Reply with JSON {\"status\":\"ok\"}.") })
                })
            })
        })
        put("generationConfig", buildJsonObject {
            put("responseMimeType", "application/json")
            put("responseSchema", buildJsonObject {
                put("type", "OBJECT")
                put("properties", buildJsonObject {
                    put("status", buildJsonObject { put("type", "STRING") })
                })
                put("required", JsonArray(listOf(JsonPrimitive("status"))))
            })
            put("thinkingConfig", buildJsonObject {
                put("thinkingLevel", "LOW")
            })
        })
    }

    private sealed interface HttpOutcome {
        data class Success(val body: String) : HttpOutcome
        data class Error(val error: ReviewAiError) : HttpOutcome
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com"
        const val API_KEY_HEADER = "x-goog-api-key"
        private const val MAX_ERROR_DETAIL_LENGTH = 200
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private val REVIEW_SYSTEM_INSTRUCTION = """
            You are an encouraging IELTS Writing examiner reviewing a learner's personal diary entry.
            Return strictly valid JSON matching the provided schema.
            Score grammarBand and lexicalBand from 1.0 to 9.0 in 0.5 increments only.
            For each correction, quote originalExcerpt verbatim from the user text and provide accurate 0-based startOffset and endOffset (exclusive) character indices into the user text.
            Keep naturalRewrite in the user's personal voice and casual diary tone at Band 7+ quality.
            Choose one high-leverage dailyFocus habit for the user's next entry.
        """.trimIndent()

        private val REVIEW_RESPONSE_SCHEMA: JsonObject = buildJsonObject {
            put("type", "OBJECT")
            put("properties", buildJsonObject {
                put("grammarBand", buildJsonObject {
                    put("type", "NUMBER")
                    put("description", "Estimated IELTS grammar band score from 1.0 to 9.0 in 0.5 increments.")
                })
                put("lexicalBand", buildJsonObject {
                    put("type", "NUMBER")
                    put("description", "Estimated IELTS lexical resource band score from 1.0 to 9.0 in 0.5 increments.")
                })
                put("corrections", buildJsonObject {
                    put("type", "ARRAY")
                    put("items", buildJsonObject {
                        put("type", "OBJECT")
                        put("properties", buildJsonObject {
                            put("originalExcerpt", buildJsonObject { put("type", "STRING") })
                            put("suggestedCorrection", buildJsonObject { put("type", "STRING") })
                            put("category", buildJsonObject { put("type", "STRING") })
                            put("explanation", buildJsonObject { put("type", "STRING") })
                            put("startOffset", buildJsonObject { put("type", "INTEGER") })
                            put("endOffset", buildJsonObject { put("type", "INTEGER") })
                        })
                        put(
                            "required",
                            buildJsonArray {
                                add(JsonPrimitive("originalExcerpt"))
                                add(JsonPrimitive("suggestedCorrection"))
                                add(JsonPrimitive("category"))
                                add(JsonPrimitive("explanation"))
                            },
                        )
                    })
                })
                put("vocabularyUpgrades", buildJsonObject {
                    put("type", "ARRAY")
                    put("items", buildJsonObject {
                        put("type", "OBJECT")
                        put("properties", buildJsonObject {
                            put("expression", buildJsonObject { put("type", "STRING") })
                            put("explanation", buildJsonObject { put("type", "STRING") })
                            put("exampleSentence", buildJsonObject { put("type", "STRING") })
                        })
                        put(
                            "required",
                            buildJsonArray {
                                add(JsonPrimitive("expression"))
                                add(JsonPrimitive("explanation"))
                                add(JsonPrimitive("exampleSentence"))
                            },
                        )
                    })
                })
                put("naturalRewrite", buildJsonObject { put("type", "STRING") })
                put("dailyFocus", buildJsonObject { put("type", "STRING") })
            })
            put(
                "required",
                buildJsonArray {
                    add(JsonPrimitive("grammarBand"))
                    add(JsonPrimitive("lexicalBand"))
                    add(JsonPrimitive("corrections"))
                    add(JsonPrimitive("vocabularyUpgrades"))
                    add(JsonPrimitive("naturalRewrite"))
                    add(JsonPrimitive("dailyFocus"))
                },
            )
        }
    }
}
