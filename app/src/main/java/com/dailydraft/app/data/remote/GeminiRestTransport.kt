package com.dailydraft.app.data.remote

import com.dailydraft.app.domain.model.ReviewAiError
import com.dailydraft.app.domain.review.ApiKeyRedactor
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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

sealed interface GeminiHttpOutcome {
    data class Success(
        val body: String,
    ) : GeminiHttpOutcome

    data class Error(
        val error: ReviewAiError,
    ) : GeminiHttpOutcome
}

class GeminiRestTransport(
    private val okHttpClient: OkHttpClient,
    private val baseUrl: String = DEFAULT_BASE_URL,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun buildGenerateContentUrl(modelId: String): HttpUrl? =
        baseUrl
            .trimEnd('/')
            .toHttpUrlOrNull()
            ?.newBuilder()
            ?.addPathSegment("v1beta")
            ?.addPathSegment("models")
            ?.addPathSegment("$modelId:generateContent")
            ?.build()

    fun executeGenerateContent(
        modelId: String,
        apiKey: String,
        jsonBody: String,
    ): GeminiHttpOutcome {
        val url =
            buildGenerateContentUrl(modelId)
                ?: return GeminiHttpOutcome.Error(ReviewAiError.InvalidModel(modelId))

        val request =
            Request
                .Builder()
                .url(url)
                .addHeader(API_KEY_HEADER, apiKey)
                .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
                .build()

        return try {
            okHttpClient.newCall(request).execute().use { response ->
                val responseBody = response.body.string()
                if (response.isSuccessful) {
                    GeminiHttpOutcome.Success(responseBody)
                } else {
                    GeminiHttpOutcome.Error(mapHttpError(response.code, responseBody, modelId, apiKey))
                }
            }
        } catch (_: SocketTimeoutException) {
            GeminiHttpOutcome.Error(ReviewAiError.NetworkTimeout)
        } catch (_: UnknownHostException) {
            GeminiHttpOutcome.Error(ReviewAiError.Offline)
        } catch (_: ConnectException) {
            GeminiHttpOutcome.Error(ReviewAiError.Offline)
        } catch (_: NoRouteToHostException) {
            GeminiHttpOutcome.Error(ReviewAiError.Offline)
        } catch (ioe: IOException) {
            GeminiHttpOutcome.Error(
                ReviewAiError.UnknownError(
                    detail = sanitizeErrorText(ioe.message ?: "Network I/O error", apiKey),
                    transient = true,
                ),
            )
        }
    }

    fun mapHttpError(
        code: Int,
        responseBody: String,
        modelId: String,
        apiKey: String,
    ): ReviewAiError {
        val extractedMessage = extractApiErrorMessage(responseBody)
        val sanitized = sanitizeErrorText(extractedMessage ?: "Request failed", apiKey)

        return when (code) {
            401, 403 -> {
                ReviewAiError.InvalidApiKey
            }

            404 -> {
                ReviewAiError.InvalidModel(modelId)
            }

            429 -> {
                ReviewAiError.QuotaExceeded
            }

            503 -> {
                ReviewAiError.ServiceUnavailable
            }

            400 -> {
                if (isInvalidApiKeyError(responseBody)) {
                    ReviewAiError.InvalidApiKey
                } else {
                    ReviewAiError.UnknownError(httpCode = code, detail = sanitized, transient = false)
                }
            }

            in 500..599 -> {
                ReviewAiError.UnknownError(
                    httpCode = code,
                    detail = sanitized,
                    transient = true,
                )
            }

            else -> {
                ReviewAiError.UnknownError(
                    httpCode = code,
                    detail = sanitized,
                    transient = false,
                )
            }
        }
    }

    private fun extractApiErrorMessage(body: String): String? =
        try {
            val root = json.parseToJsonElement(body).jsonObject
            root["error"]
                ?.jsonObject
                ?.get("message")
                ?.jsonPrimitive
                ?.content
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun isInvalidApiKeyError(body: String): Boolean {
        if (body.contains("API_KEY_INVALID", ignoreCase = true)) return true
        return try {
            val details =
                json
                    .parseToJsonElement(body)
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

    private fun sanitizeErrorText(
        text: String,
        apiKey: String,
    ): String =
        ApiKeyRedactor
            .redact(text, apiKey)
            .trim()
            .take(MAX_ERROR_DETAIL_LENGTH)
            .ifEmpty { "Unexpected error" }

    companion object {
        const val DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com"
        const val API_KEY_HEADER = "x-goog-api-key"
        private const val MAX_ERROR_DETAIL_LENGTH = 200
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
