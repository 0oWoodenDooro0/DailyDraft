package com.dailydraft.app.data.remote

import com.dailydraft.app.di.IoDispatcher
import com.dailydraft.app.domain.model.FocusArea
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.QuizAiError
import com.dailydraft.app.domain.model.QuizSettings
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.model.TranslationVerdict
import com.dailydraft.app.domain.quiz.GeminiJsonEnvelope
import com.dailydraft.app.domain.quiz.GeneratedDailyQuiz
import com.dailydraft.app.domain.quiz.QuizAiClient
import com.dailydraft.app.domain.quiz.QuizAiResult
import com.dailydraft.app.domain.quiz.QuizGenerationResponseParser
import com.dailydraft.app.domain.quiz.TranslationEvalResponseParser
import com.dailydraft.app.domain.quiz.TranslationEvaluationResult
import com.dailydraft.app.domain.review.ApiKeyRedactor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject

class GeminiQuizClient
    @Inject
    constructor(
        private val transport: GeminiRestTransport,
        @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) : QuizAiClient {
        override suspend fun generateDailyQuiz(
            targetBand: TargetBand,
            modelId: String,
            apiKey: String,
        ): QuizAiResult<GeneratedDailyQuiz> =
            withContext(ioDispatcher) {
                val (trimmedModel, trimmedKey) =
                    validateCredentials(modelId, apiKey) ?: return@withContext credentialError(modelId, apiKey)

                val body =
                    buildRequestBody(
                        systemInstruction = QUIZ_GENERATION_SYSTEM_INSTRUCTION,
                        userPrompt = buildQuizGenerationUserPrompt(targetBand),
                        responseSchema = QUIZ_GENERATION_SCHEMA,
                        thinkingLevel = THINKING_LEVEL_MEDIUM,
                    ).toString()

                when (val httpResult = transport.executeGenerateContent(trimmedModel, trimmedKey, body)) {
                    is GeminiHttpOutcome.Success -> {
                        redactResult(QuizGenerationResponseParser.parse(httpResult.body), trimmedKey)
                    }

                    is GeminiHttpOutcome.Error -> {
                        QuizAiResult.Failure(redactError(httpResult.error, trimmedKey))
                    }
                }
            }

        override suspend fun evaluateTranslation(
            chinesePrompt: String,
            userTranslation: String,
            referenceTranslations: List<String>,
            targetBand: TargetBand,
            modelId: String,
            apiKey: String,
        ): QuizAiResult<TranslationEvaluationResult> =
            withContext(ioDispatcher) {
                val (trimmedModel, trimmedKey) =
                    validateCredentials(modelId, apiKey) ?: return@withContext credentialError(modelId, apiKey)

                if (userTranslation.isBlank()) {
                    return@withContext QuizAiResult.Failure(
                        QuizAiError.InvalidResponse("Translation cannot be blank."),
                    )
                }

                val userPrompt =
                    buildTranslationEvalUserPrompt(
                        chinesePrompt = chinesePrompt,
                        userTranslation = userTranslation,
                        referenceTranslations = referenceTranslations,
                        targetBand = targetBand,
                    )
                val body =
                    buildRequestBody(
                        systemInstruction = TRANSLATION_EVAL_SYSTEM_INSTRUCTION,
                        userPrompt = userPrompt,
                        responseSchema = TRANSLATION_EVAL_SCHEMA,
                        thinkingLevel = THINKING_LEVEL_LOW,
                    ).toString()

                when (val httpResult = transport.executeGenerateContent(trimmedModel, trimmedKey, body)) {
                    is GeminiHttpOutcome.Success -> {
                        redactResult(TranslationEvalResponseParser.parse(httpResult.body), trimmedKey)
                    }

                    is GeminiHttpOutcome.Error -> {
                        QuizAiResult.Failure(redactError(httpResult.error, trimmedKey))
                    }
                }
            }

        override suspend fun testConnection(
            modelId: String,
            apiKey: String,
        ): QuizAiResult<Unit> =
            withContext(ioDispatcher) {
                val (trimmedModel, trimmedKey) =
                    validateCredentials(modelId, apiKey) ?: return@withContext credentialError(modelId, apiKey)

                val body =
                    buildRequestBody(
                        systemInstruction = null,
                        userPrompt = CONNECTION_PROBE_PROMPT,
                        responseSchema = CONNECTION_PROBE_SCHEMA,
                        thinkingLevel = THINKING_LEVEL_LOW,
                    ).toString()

                when (val httpResult = transport.executeGenerateContent(trimmedModel, trimmedKey, body)) {
                    is GeminiHttpOutcome.Success -> {
                        when (val envelope = GeminiJsonEnvelope.extractInnerJsonObject(httpResult.body)) {
                            is QuizAiResult.Success -> QuizAiResult.Success(Unit)
                            is QuizAiResult.Failure -> QuizAiResult.Failure(redactError(envelope.error, trimmedKey))
                        }
                    }

                    is GeminiHttpOutcome.Error -> {
                        QuizAiResult.Failure(redactError(httpResult.error, trimmedKey))
                    }
                }
            }

        private fun validateCredentials(
            modelId: String,
            apiKey: String,
        ): Pair<String, String>? {
            val trimmedKey = apiKey.trim()
            val trimmedModel = modelId.trim()
            return if (trimmedKey.isEmpty() || !QuizSettings.isValidModelId(trimmedModel)) {
                null
            } else {
                trimmedModel to trimmedKey
            }
        }

        private fun credentialError(
            modelId: String,
            apiKey: String,
        ): QuizAiResult.Failure {
            val trimmedKey = apiKey.trim()
            return if (trimmedKey.isEmpty()) {
                QuizAiResult.Failure(QuizAiError.MissingApiKey)
            } else {
                QuizAiResult.Failure(QuizAiError.InvalidModel(modelId.trim()))
            }
        }

        private fun <T> redactResult(
            result: QuizAiResult<T>,
            apiKey: String,
        ): QuizAiResult<T> =
            when (result) {
                is QuizAiResult.Success -> result
                is QuizAiResult.Failure -> QuizAiResult.Failure(redactError(result.error, apiKey))
            }

        private fun redactError(
            error: QuizAiError,
            apiKey: String,
        ): QuizAiError =
            when (error) {
                is QuizAiError.InvalidResponse -> {
                    QuizAiError.InvalidResponse(ApiKeyRedactor.redact(error.detail, apiKey))
                }

                is QuizAiError.UnknownError -> {
                    QuizAiError.UnknownError(
                        httpCode = error.httpCode,
                        detail = ApiKeyRedactor.redact(error.detail, apiKey),
                        transient = error.transient,
                    )
                }

                else -> {
                    error
                }
            }

        private fun buildRequestBody(
            systemInstruction: String?,
            userPrompt: String,
            responseSchema: JsonObject,
            thinkingLevel: String,
        ): JsonObject =
            buildJsonObject {
                if (systemInstruction != null) {
                    put(
                        "systemInstruction",
                        buildJsonObject {
                            put(
                                "parts",
                                buildJsonArray {
                                    add(buildJsonObject { put("text", systemInstruction) })
                                },
                            )
                        },
                    )
                }
                put(
                    "contents",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("role", "user")
                                put(
                                    "parts",
                                    buildJsonArray {
                                        add(buildJsonObject { put("text", userPrompt) })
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
                        put("responseSchema", responseSchema)
                        put(
                            "thinkingConfig",
                            buildJsonObject {
                                put("thinkingLevel", thinkingLevel)
                            },
                        )
                    },
                )
            }

        private fun buildQuizGenerationUserPrompt(targetBand: TargetBand): String =
            """
            Generate one daily IELTS Academic practice quiz calibrated to ${targetBand.label} (band ${targetBand.numericValue}).
            Requirements:
            - Exactly 10 multiple-choice questions (A-D) balanced across VOCABULARY, GRAMMAR, PARAPHRASING, and READING.
            - Tag each question with a matching `focusArea`:
              * VOCABULARY: ACADEMIC_COLLOCATIONS, CONTEXT_NUANCE, or WORD_FORMATION
              * GRAMMAR: COMPLEX_CLAUSES, TENSE_AND_ASPECT, or AGREEMENT_AND_MODIFIERS
              * PARAPHRASING: SYNONYM_PRECISION, SENTENCE_TRANSFORMATION, or REGISTER_AND_TONE
              * READING: MAIN_IDEA_AND_PURPOSE, INFERENCE_AND_ATTITUDE, or DETAIL_AND_EVIDENCE
            - For READING questions, include a concise academic passage (2-4 sentences) in `passage`. For other categories, set `passage` to null.
            - Each question must have exactly 4 distinct options, `correctOptionIndex` in 0..3, and a concise Traditional Chinese (繁體中文) explanation in `explanationZh` (keep key English words/phrases intact).
            - Include 1 `translationPrompt` in Traditional Chinese (1-2 sentences, IELTS Writing Task 2 style, roughly 25-45 Chinese characters), 2-3 Band 7+ English `referenceTranslations`, and 2-3 concise English `keyHints`.
            """.trimIndent()

        private fun buildTranslationEvalUserPrompt(
            chinesePrompt: String,
            userTranslation: String,
            referenceTranslations: List<String>,
            targetBand: TargetBand,
        ): String {
            val references = referenceTranslations.joinToString(separator = "\n- ", prefix = "- ")
            return """
                Target Band: ${targetBand.label}
                Chinese prompt:
                $chinesePrompt

                Reference translations:
                $references

                User's English translation:
                $userTranslation
                """.trimIndent()
        }

        private companion object {
            const val THINKING_LEVEL_MEDIUM = "MEDIUM"
            const val THINKING_LEVEL_LOW = "LOW"
            const val CONNECTION_PROBE_PROMPT = "Reply with JSON {\"status\":\"ok\"}."

            val QUIZ_GENERATION_SYSTEM_INSTRUCTION =
                """
                You are an experienced IELTS Academic exam designer helping Traditional Chinese learners build a daily English habit.
                Return strictly valid JSON matching the provided schema.
                Use natural, accurate Traditional Chinese (繁體中文) for `explanationZh` and `chinesePrompt`, while keeping English expressions, collocations, and reference answers in idiomatic academic English.
                Do not repeat trivial distractors; ensure each question has exactly one unambiguous best answer.
                """.trimIndent()

            val TRANSLATION_EVAL_SYSTEM_INSTRUCTION =
                """
                You are a friendly, pragmatic IELTS coach evaluating a Chinese-to-English translation sentence with a lenient semantic standard ("意思對就好").
                Assign `verdict`:
                - `PASS`: Core meaning is accurately conveyed, even with minor phrasing, article, or grammar variations.
                - `CLOSE`: Partially accurate or understandable, but has noticeable nuance drift, awkward phrasing, or an omitted minor idea.
                - `NEEDS_WORK`: Core meaning is incorrect, severely distorted, or missing major information.
                Provide:
                - `feedbackZh`: 1-2 encouraging sentences in Traditional Chinese (繁體中文).
                - `tipsZh`: 1-2 concise, practical phrasing tips in Traditional Chinese (keeping key English words/phrases intact).
                - `referenceTranslations`: 1-2 natural Band 7+ English versions.
                - `weakFocusAreas`: 0-2 weaknesses from [CORE_MEANING_ACCURACY, NATURAL_ACADEMIC_PHRASING, TRANSLATION_GRAMMAR_STRUCTURE]. Use an empty array when `verdict` is `PASS` and no notable weakness remains.
                Return strictly valid JSON matching the provided schema.
                """.trimIndent()

            val QUESTION_ITEM_SCHEMA: JsonObject =
                buildJsonObject {
                    put("type", "OBJECT")
                    put(
                        "properties",
                        buildJsonObject {
                            put(
                                "category",
                                buildJsonObject {
                                    put("type", "STRING")
                                    put("enum", JsonArray(QuestionCategory.entries.map { JsonPrimitive(it.name) }))
                                },
                            )
                            put(
                                "focusArea",
                                buildJsonObject {
                                    put("type", "STRING")
                                    put("enum", JsonArray(FocusArea.mcqEntries.map { JsonPrimitive(it.name) }))
                                },
                            )
                            put(
                                "passage",
                                buildJsonObject {
                                    put("type", "STRING")
                                    put("nullable", true)
                                },
                            )
                            put("stem", buildJsonObject { put("type", "STRING") })
                            put(
                                "options",
                                buildJsonObject {
                                    put("type", "ARRAY")
                                    put("minItems", QuizGenerationResponseParser.EXPECTED_OPTION_COUNT)
                                    put("maxItems", QuizGenerationResponseParser.EXPECTED_OPTION_COUNT)
                                    put("items", buildJsonObject { put("type", "STRING") })
                                },
                            )
                            put("correctOptionIndex", buildJsonObject { put("type", "INTEGER") })
                            put("explanationZh", buildJsonObject { put("type", "STRING") })
                        },
                    )
                    put(
                        "required",
                        JsonArray(
                            listOf(
                                JsonPrimitive("category"),
                                JsonPrimitive("focusArea"),
                                JsonPrimitive("stem"),
                                JsonPrimitive("options"),
                                JsonPrimitive("correctOptionIndex"),
                                JsonPrimitive("explanationZh"),
                            ),
                        ),
                    )
                }

            val TRANSLATION_PROMPT_SCHEMA: JsonObject =
                buildJsonObject {
                    put("type", "OBJECT")
                    put(
                        "properties",
                        buildJsonObject {
                            put("chinesePrompt", buildJsonObject { put("type", "STRING") })
                            put("referenceTranslations", stringArraySchema(minItems = 2))
                            put("keyHints", stringArraySchema(minItems = 2))
                        },
                    )
                    put(
                        "required",
                        JsonArray(
                            listOf(
                                JsonPrimitive("chinesePrompt"),
                                JsonPrimitive("referenceTranslations"),
                                JsonPrimitive("keyHints"),
                            ),
                        ),
                    )
                }

            val QUIZ_GENERATION_SCHEMA: JsonObject =
                buildJsonObject {
                    put("type", "OBJECT")
                    put(
                        "properties",
                        buildJsonObject {
                            put(
                                "questions",
                                buildJsonObject {
                                    put("type", "ARRAY")
                                    put("minItems", QuizGenerationResponseParser.EXPECTED_QUESTION_COUNT)
                                    put("maxItems", QuizGenerationResponseParser.EXPECTED_QUESTION_COUNT)
                                    put("items", QUESTION_ITEM_SCHEMA)
                                },
                            )
                            put("translationPrompt", TRANSLATION_PROMPT_SCHEMA)
                        },
                    )
                    put("required", JsonArray(listOf(JsonPrimitive("questions"), JsonPrimitive("translationPrompt"))))
                }

            val TRANSLATION_EVAL_SCHEMA: JsonObject =
                buildJsonObject {
                    put("type", "OBJECT")
                    put(
                        "properties",
                        buildJsonObject {
                            put(
                                "verdict",
                                buildJsonObject {
                                    put("type", "STRING")
                                    put("enum", JsonArray(TranslationVerdict.entries.map { JsonPrimitive(it.name) }))
                                },
                            )
                            put("feedbackZh", buildJsonObject { put("type", "STRING") })
                            put("tipsZh", stringArraySchema(minItems = 1))
                            put("referenceTranslations", stringArraySchema(minItems = 1))
                            put(
                                "weakFocusAreas",
                                buildJsonObject {
                                    put("type", "ARRAY")
                                    put(
                                        "items",
                                        buildJsonObject {
                                            put("type", "STRING")
                                            put(
                                                "enum",
                                                JsonArray(FocusArea.translationEntries.map { JsonPrimitive(it.name) }),
                                            )
                                        },
                                    )
                                },
                            )
                        },
                    )
                    put(
                        "required",
                        JsonArray(
                            listOf(
                                JsonPrimitive("verdict"),
                                JsonPrimitive("feedbackZh"),
                                JsonPrimitive("tipsZh"),
                                JsonPrimitive("referenceTranslations"),
                                JsonPrimitive("weakFocusAreas"),
                            ),
                        ),
                    )
                }

            val CONNECTION_PROBE_SCHEMA: JsonObject =
                buildJsonObject {
                    put("type", "OBJECT")
                    put(
                        "properties",
                        buildJsonObject {
                            put("status", buildJsonObject { put("type", "STRING") })
                        },
                    )
                    put("required", JsonArray(listOf(JsonPrimitive("status"))))
                }

            fun stringArraySchema(minItems: Int): JsonObject =
                buildJsonObject {
                    put("type", "ARRAY")
                    put("minItems", minItems)
                    put("items", buildJsonObject { put("type", "STRING") })
                }
        }
    }
