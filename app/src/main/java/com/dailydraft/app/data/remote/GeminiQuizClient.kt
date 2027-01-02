package com.dailydraft.app.data.remote

import com.dailydraft.app.data.remote.GeminiQuizPromptsAndSchemas.CONNECTION_PROBE_PROMPT
import com.dailydraft.app.data.remote.GeminiQuizPromptsAndSchemas.CONNECTION_PROBE_SCHEMA
import com.dailydraft.app.data.remote.GeminiQuizPromptsAndSchemas.QUIZ_GENERATION_SCHEMA
import com.dailydraft.app.data.remote.GeminiQuizPromptsAndSchemas.QUIZ_GENERATION_SYSTEM_INSTRUCTION
import com.dailydraft.app.data.remote.GeminiQuizPromptsAndSchemas.THINKING_LEVEL_LOW
import com.dailydraft.app.data.remote.GeminiQuizPromptsAndSchemas.THINKING_LEVEL_MEDIUM
import com.dailydraft.app.data.remote.GeminiQuizPromptsAndSchemas.TRANSLATION_EVAL_SCHEMA
import com.dailydraft.app.data.remote.GeminiQuizPromptsAndSchemas.TRANSLATION_EVAL_SYSTEM_INSTRUCTION
import com.dailydraft.app.data.remote.GeminiQuizPromptsAndSchemas.VOCABULARY_LOOKUP_SCHEMA
import com.dailydraft.app.data.remote.GeminiQuizPromptsAndSchemas.VOCABULARY_LOOKUP_SYSTEM_INSTRUCTION
import com.dailydraft.app.data.remote.GeminiQuizPromptsAndSchemas.buildQuizGenerationUserPrompt
import com.dailydraft.app.data.remote.GeminiQuizPromptsAndSchemas.buildRequestBody
import com.dailydraft.app.data.remote.GeminiQuizPromptsAndSchemas.buildTranslationEvalUserPrompt
import com.dailydraft.app.data.remote.GeminiQuizPromptsAndSchemas.buildVocabularyLookupUserPrompt
import com.dailydraft.app.di.IoDispatcher
import com.dailydraft.app.domain.model.QuizAiError
import com.dailydraft.app.domain.model.QuizSettings
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.quiz.GeminiJsonEnvelope
import com.dailydraft.app.domain.quiz.GeneratedDailyQuiz
import com.dailydraft.app.domain.quiz.QuizAiClient
import com.dailydraft.app.domain.quiz.QuizAiResult
import com.dailydraft.app.domain.quiz.QuizGenerationContext
import com.dailydraft.app.domain.quiz.QuizGenerationResponseParser
import com.dailydraft.app.domain.quiz.TranslationEvalResponseParser
import com.dailydraft.app.domain.quiz.TranslationEvaluationResult
import com.dailydraft.app.domain.quiz.VocabularyLookupItem
import com.dailydraft.app.domain.quiz.VocabularyLookupResponseParser
import com.dailydraft.app.domain.review.ApiKeyRedactor
import com.dailydraft.app.domain.review.DegradedEventLogger
import com.dailydraft.app.domain.vocab.VocabularyWordNormalizer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject

class GeminiQuizClient
    @Inject
    constructor(
        private val transport: GeminiRestTransport,
        @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
        private val degradedEventLogger: DegradedEventLogger,
    ) : QuizAiClient {
        override suspend fun generateDailyQuiz(
            context: QuizGenerationContext,
            modelId: String,
            apiKey: String,
        ): QuizAiResult<GeneratedDailyQuiz> =
            withContext(ioDispatcher) {
                val (trimmedModel, trimmedKey) =
                    validateCredentials(modelId, apiKey) ?: return@withContext credentialError(modelId, apiKey)

                val body =
                    buildRequestBody(
                        systemInstruction = QUIZ_GENERATION_SYSTEM_INSTRUCTION,
                        userPrompt = buildQuizGenerationUserPrompt(context),
                        responseSchema = QUIZ_GENERATION_SCHEMA,
                        thinkingLevel = THINKING_LEVEL_MEDIUM,
                    ).toString()

                when (val httpResult = transport.executeGenerateContent(trimmedModel, trimmedKey, body)) {
                    is GeminiHttpOutcome.Success -> {
                        val parsed = QuizGenerationResponseParser.parse(httpResult.body, degradedEventLogger)
                        redactResult(parsed, trimmedKey)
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

        override suspend fun lookupVocabularyWords(
            words: List<String>,
            targetBand: TargetBand,
            modelId: String,
            apiKey: String,
        ): QuizAiResult<List<VocabularyLookupItem>> =
            withContext(ioDispatcher) {
                val (trimmedModel, trimmedKey) =
                    validateCredentials(modelId, apiKey) ?: return@withContext credentialError(modelId, apiKey)

                val sanitizedWords = deduplicateWords(words)
                if (sanitizedWords.isEmpty()) {
                    return@withContext QuizAiResult.Success(emptyList())
                }

                val chunks = sanitizedWords.chunked(VocabularyLookupResponseParser.MAX_BATCH_SIZE)
                val combined = LinkedHashMap<String, VocabularyLookupItem>()
                var anyChunkSucceeded = false
                var firstFailure: QuizAiError? = null

                for ((index, chunk) in chunks.withIndex()) {
                    val outcome = executeLookupChunk(chunk, targetBand, trimmedModel, trimmedKey)
                    when (outcome) {
                        is QuizAiResult.Success -> {
                            anyChunkSucceeded = true
                            outcome.value.forEach { item ->
                                val key = VocabularyWordNormalizer.normalizeKey(item.word) ?: return@forEach
                                combined.putIfAbsent(key, item)
                            }
                        }

                        is QuizAiResult.Failure -> {
                            if (firstFailure == null) firstFailure = outcome.error
                            if (anyChunkSucceeded) {
                                degradedEventLogger.warn(
                                    LOG_TAG,
                                    "status=\"DEGRADED\" component=\"$LOG_TAG\" event=\"vocab_lookup_chunk_failed\" " +
                                        "chunkIndex=\"$index\" cause=\"${outcome.error::class.simpleName}\"",
                                )
                            } else {
                                return@withContext QuizAiResult.Failure(outcome.error)
                            }
                        }
                    }
                }

                if (!anyChunkSucceeded && firstFailure != null) {
                    QuizAiResult.Failure(firstFailure)
                } else {
                    QuizAiResult.Success(combined.values.toList())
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

        private fun executeLookupChunk(
            chunk: List<String>,
            targetBand: TargetBand,
            modelId: String,
            apiKey: String,
        ): QuizAiResult<List<VocabularyLookupItem>> {
            val body =
                buildRequestBody(
                    systemInstruction = VOCABULARY_LOOKUP_SYSTEM_INSTRUCTION,
                    userPrompt = buildVocabularyLookupUserPrompt(chunk, targetBand),
                    responseSchema = VOCABULARY_LOOKUP_SCHEMA,
                    thinkingLevel = THINKING_LEVEL_LOW,
                ).toString()
            return when (val httpResult = transport.executeGenerateContent(modelId, apiKey, body)) {
                is GeminiHttpOutcome.Success -> {
                    redactResult(
                        VocabularyLookupResponseParser.parse(httpResult.body, degradedEventLogger),
                        apiKey,
                    )
                }

                is GeminiHttpOutcome.Error -> {
                    QuizAiResult.Failure(redactError(httpResult.error, apiKey))
                }
            }
        }

        private fun deduplicateWords(words: List<String>): List<String> {
            val seenKeys = HashSet<String>()
            val result = ArrayList<String>()
            for (raw in words) {
                val normalized = VocabularyWordNormalizer.normalize(raw) ?: continue
                if (seenKeys.add(normalized.normalizedKey)) {
                    result.add(normalized.displayWord)
                }
            }
            return result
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

        private companion object {
            const val LOG_TAG = "GeminiQuizClient"
        }
    }
