package com.dailydraft.app.data.remote

import com.dailydraft.app.domain.digest.DigestAiClient
import com.dailydraft.app.domain.digest.DigestAiResult
import com.dailydraft.app.domain.digest.DigestResponseParser
import com.dailydraft.app.domain.model.GrammarCorrection
import com.dailydraft.app.domain.model.ReviewAiError
import com.dailydraft.app.domain.model.ReviewSettings
import com.dailydraft.app.domain.repository.ApiKeyStore
import com.dailydraft.app.domain.repository.ModelSettingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class GeminiDigestClient(
    private val transport: GeminiRestTransport,
    private val apiKeyStore: ApiKeyStore,
    private val modelSettingsRepository: ModelSettingsRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : DigestAiClient {
    override suspend fun generateDigest(
        corrections: List<GrammarCorrection>,
        windowStartMillis: Long,
        windowEndMillis: Long,
    ): DigestAiResult =
        withContext(ioDispatcher) {
            val apiKey = apiKeyStore.getApiKey()?.trim()
            if (apiKey.isNullOrEmpty()) {
                return@withContext DigestAiResult.Failure(ReviewAiError.MissingApiKey)
            }
            val modelId = modelSettingsRepository.getSettings().standardModelId.trim()
            if (!ReviewSettings.isValidModelId(modelId)) {
                return@withContext DigestAiResult.Failure(ReviewAiError.InvalidModel(modelId))
            }

            val payload = buildDigestRequestBody(corrections).toString()
            when (val httpResult = transport.executeGenerateContent(modelId, apiKey, payload)) {
                is GeminiHttpOutcome.Success -> DigestResponseParser.parse(httpResult.body, modelId)
                is GeminiHttpOutcome.Error -> DigestAiResult.Failure(httpResult.error)
            }
        }

    private fun buildDigestRequestBody(corrections: List<GrammarCorrection>): JsonObject {
        val correctionsJson =
            buildJsonArray {
                corrections.forEach { correction ->
                    add(
                        buildJsonObject {
                            put("category", correction.category)
                            put("originalExcerpt", correction.originalExcerpt)
                            put("correctedText", correction.correctedText)
                            put("explanation", correction.explanation)
                        },
                    )
                }
            }
        return buildJsonObject {
            put(
                "systemInstruction",
                buildJsonObject {
                    put(
                        "parts",
                        buildJsonArray {
                            add(buildJsonObject { put("text", DIGEST_SYSTEM_INSTRUCTION) })
                        },
                    )
                },
            )
            put(
                "contents",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put(
                                "parts",
                                buildJsonArray {
                                    add(
                                        buildJsonObject {
                                            put(
                                                "text",
                                                "Analyze these grammar corrections from the past 7 days:\n$correctionsJson",
                                            )
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
            put(
                "generationConfig",
                buildJsonObject {
                    put("responseMimeType", "application/json")
                    put("responseSchema", DIGEST_RESPONSE_SCHEMA)
                    put(
                        "thinkingConfig",
                        buildJsonObject {
                            put("thinkingLevel", "LOW")
                        },
                    )
                },
            )
        }
    }

    companion object {
        private val DIGEST_SYSTEM_INSTRUCTION =
            """
            You are an encouraging IELTS Writing coach creating a Weekly Mistake Digest.
            Return strictly valid JSON matching the provided schema.
            Group the learner's grammar corrections into at most 3 recurring mistake patterns ordered by frequency.
            For each pattern:
            - Provide a clear concise title, category label, accurate occurrenceCount (>= 1), and brief coaching summary.
            - Include up to 3 short examples copied from the learner's actual corrections.
            - Write 1 to 2 short targeted practice sentences containing a similar mistake in prompt, with the fix in suggestedCorrection and a brief focusNote.
            """.trimIndent()

        private val DIGEST_RESPONSE_SCHEMA: JsonObject =
            buildJsonObject {
                put("type", "OBJECT")
                put(
                    "properties",
                    buildJsonObject {
                        put(
                            "patterns",
                            buildJsonObject {
                                put("type", "ARRAY")
                                put(
                                    "items",
                                    buildJsonObject {
                                        put("type", "OBJECT")
                                        put(
                                            "properties",
                                            buildJsonObject {
                                                put("title", buildJsonObject { put("type", "STRING") })
                                                put("category", buildJsonObject { put("type", "STRING") })
                                                put("occurrenceCount", buildJsonObject { put("type", "INTEGER") })
                                                put("summary", buildJsonObject { put("type", "STRING") })
                                                put(
                                                    "examples",
                                                    buildJsonObject {
                                                        put("type", "ARRAY")
                                                        put("items", buildJsonObject { put("type", "STRING") })
                                                    },
                                                )
                                                put(
                                                    "practiceSentences",
                                                    buildJsonObject {
                                                        put("type", "ARRAY")
                                                        put(
                                                            "items",
                                                            buildJsonObject {
                                                                put("type", "OBJECT")
                                                                put(
                                                                    "properties",
                                                                    buildJsonObject {
                                                                        put(
                                                                            "prompt",
                                                                            buildJsonObject { put("type", "STRING") },
                                                                        )
                                                                        put(
                                                                            "suggestedCorrection",
                                                                            buildJsonObject { put("type", "STRING") },
                                                                        )
                                                                        put(
                                                                            "focusNote",
                                                                            buildJsonObject { put("type", "STRING") },
                                                                        )
                                                                    },
                                                                )
                                                                put(
                                                                    "required",
                                                                    buildJsonArray {
                                                                        add(JsonPrimitive("prompt"))
                                                                        add(JsonPrimitive("suggestedCorrection"))
                                                                        add(JsonPrimitive("focusNote"))
                                                                    },
                                                                )
                                                            },
                                                        )
                                                    },
                                                )
                                            },
                                        )
                                        put(
                                            "required",
                                            buildJsonArray {
                                                add(JsonPrimitive("title"))
                                                add(JsonPrimitive("category"))
                                                add(JsonPrimitive("occurrenceCount"))
                                                add(JsonPrimitive("summary"))
                                                add(JsonPrimitive("examples"))
                                                add(JsonPrimitive("practiceSentences"))
                                            },
                                        )
                                    },
                                )
                            },
                        )
                    },
                )
                put(
                    "required",
                    buildJsonArray {
                        add(JsonPrimitive("patterns"))
                    },
                )
            }
    }
}
