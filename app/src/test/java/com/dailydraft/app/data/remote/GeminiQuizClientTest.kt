package com.dailydraft.app.data.remote

import com.dailydraft.app.domain.model.AdaptiveBand
import com.dailydraft.app.domain.model.FocusArea
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.QuizAiError
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.model.TranslationVerdict
import com.dailydraft.app.domain.quiz.QuizAiResult
import com.dailydraft.app.domain.quiz.QuizGenerationContext
import com.dailydraft.app.domain.quiz.VocabularyLookupItem
import com.dailydraft.app.domain.review.DegradedEventLogger
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.ConnectException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

class GeminiQuizClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: GeminiQuizClient
    private val degradedLogs = mutableListOf<String>()
    private val testDispatcher = StandardTestDispatcher()
    private val testKey = "AIzaSyQuizMockSecretKey987"
    private val generatorModel = "gemini-3-flash-preview"
    private val evaluatorModel = "gemini-3.5-flash-lite"

    @Before
    fun setUp() {
        degradedLogs.clear()
        server = MockWebServer()
        server.start()
        val okHttp =
            OkHttpClient
                .Builder()
                .connectTimeout(2, TimeUnit.SECONDS)
                .readTimeout(1, TimeUnit.SECONDS)
                .writeTimeout(2, TimeUnit.SECONDS)
                .build()
        client =
            GeminiQuizClient(
                transport =
                    GeminiRestTransport(
                        okHttpClient = okHttp,
                        baseUrl = server.url("/").toString().trimEnd('/'),
                    ),
                ioDispatcher = testDispatcher,
                degradedEventLogger = DegradedEventLogger { _, message -> degradedLogs.add(message) },
            )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun generateDailyQuizSendsAdaptiveContextVocabCapKeyVocabSchemaAndParsesResult() =
        runTest(testDispatcher) {
            server.enqueue(MockResponse().setResponseCode(200).setBody(validQuizEnvelope(includeKeyVocabulary = true)))

            val context =
                QuizGenerationContext(
                    targetBand = TargetBand.BAND_7_5,
                    categoryBands =
                        mapOf(
                            QuestionCategory.VOCABULARY to AdaptiveBand.BAND_5_5,
                            QuestionCategory.GRAMMAR to AdaptiveBand.BAND_7_0,
                            QuestionCategory.PARAPHRASING to AdaptiveBand.BAND_6_5,
                            QuestionCategory.READING to AdaptiveBand.BAND_7_5,
                        ),
                    translationBand = AdaptiveBand.BAND_6_0,
                    weakFocusAreas = listOf(FocusArea.ACADEMIC_COLLOCATIONS, FocusArea.COMPLEX_CLAUSES),
                    targetVocabularyWords =
                        listOf(
                            "mitigate",
                            "MITIGATE!",
                            "pragmatic",
                            "ubiquitous",
                            "resilient",
                            "ephemeral",
                            "extraWord",
                        ),
                )
            val result = client.generateDailyQuiz(context, generatorModel, testKey)

            assertTrue(result is QuizAiResult.Success)
            val generated = (result as QuizAiResult.Success).value
            assertEquals(10, generated.questions.size)
            assertEquals(3, generated.questions[0].keyVocabulary.size)
            assertEquals(2, generated.translationPrompt.referenceTranslations.size)
            assertTrue(degradedLogs.isEmpty())

            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/v1beta/models/$generatorModel:generateContent", request.requestUrl?.encodedPath)
            assertNull(request.requestUrl?.queryParameter("key"))
            assertEquals(testKey, request.getHeader("x-goog-api-key"))

            val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
            val genConfig = body["generationConfig"]!!.jsonObject
            assertEquals("application/json", genConfig["responseMimeType"]!!.jsonPrimitive.content)
            assertEquals("MEDIUM", genConfig["thinkingConfig"]!!.jsonObject["thinkingLevel"]!!.jsonPrimitive.content)
            val schema = genConfig["responseSchema"]!!.jsonObject
            assertEquals("OBJECT", schema["type"]!!.jsonPrimitive.content)
            val questionsSchema = schema["properties"]!!.jsonObject["questions"]!!.jsonObject
            assertNull(questionsSchema["minItems"])
            assertNull(questionsSchema["maxItems"])
            val questionProps =
                questionsSchema["items"]!!
                    .jsonObject["properties"]!!
                    .jsonObject
            assertNotNull(questionProps["focusArea"])
            val keyVocabSchema = questionProps["keyVocabulary"]!!.jsonObject
            assertNull(keyVocabSchema["minItems"])
            assertNull(keyVocabSchema["maxItems"])
            val keyVocabProps =
                keyVocabSchema["items"]!!
                    .jsonObject["properties"]!!
                    .jsonObject
            assertNotNull(keyVocabProps["word"])
            assertNotNull(keyVocabProps["partOfSpeech"])
            assertNotNull(keyVocabProps["meaningZh"])
            assertNotNull(keyVocabProps["collocationOrExample"])
            assertNotNull(schema["properties"]!!.jsonObject["translationPrompt"])

            val userText =
                body["contents"]!!
                    .jsonArray[0]
                    .jsonObject["parts"]!!
                    .jsonArray[0]
                    .jsonObject["text"]!!
                    .jsonPrimitive.content
            assertTrue(userText.contains("Band 7.5"))
            assertTrue(userText.contains("VOCABULARY: Band 5.5"))
            assertTrue(userText.contains("GRAMMAR: Band 7.0"))
            assertTrue(userText.contains("PARAPHRASING: Band 6.5"))
            assertTrue(userText.contains("READING: Band 7.5"))
            assertTrue(userText.contains("Band 6.0"))
            assertTrue(userText.contains("ACADEMIC_COLLOCATIONS"))
            assertTrue(userText.contains("COMPLEX_CLAUSES"))
            assertTrue(userText.contains("mitigate"))
            assertTrue(userText.contains("pragmatic"))
            assertTrue(userText.contains("ubiquitous"))
            assertTrue(userText.contains("resilient"))
            assertTrue(userText.contains("ephemeral"))
            assertFalse("Target vocabulary should be capped at 5", userText.contains("extraWord"))
        }

    @Test
    fun generateDailyQuizLogsDegradedOnMalformedKeyVocabularyWithoutFailing() =
        runTest(testDispatcher) {
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(validQuizEnvelope(includeMalformedKeyVocab = true)),
            )

            val result = client.generateDailyQuiz(QuizGenerationContext(TargetBand.BAND_7_5), generatorModel, testKey)

            assertTrue(result is QuizAiResult.Success)
            assertTrue(
                (result as QuizAiResult.Success)
                    .value.questions[0]
                    .keyVocabulary
                    .isEmpty(),
            )
            assertTrue(degradedLogs.any { it.contains("status=\"DEGRADED\"") })
        }

    @Test
    fun lookupVocabularyWordsChunksDeduplicatesAndRedactsKeys() =
        runTest(testDispatcher) {
            val words = (1..25).map { "word$it" } + listOf("WORD1!", "   ", "!!!")
            val firstBatchEntries =
                (1..20).map { i -> lookupEntryJson("word$i", "n.", "意思$i", "example $i") }
            val secondBatchEntries =
                (21..25).map { i -> lookupEntryJson("word$i", "v.", "意思$i", "example $i") }
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(wrapInEnvelope(lookupPayload(firstBatchEntries))),
            )
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(wrapInEnvelope(lookupPayload(secondBatchEntries))),
            )

            val result = client.lookupVocabularyWords(words, TargetBand.BAND_7_5, evaluatorModel, testKey)

            assertTrue(result is QuizAiResult.Success)
            val items = (result as QuizAiResult.Success).value
            assertEquals(25, items.size)
            assertEquals(VocabularyLookupItem("word1", "n.", "意思1", "example 1"), items.first())
            assertEquals(VocabularyLookupItem("word25", "v.", "意思25", "example 25"), items.last())
            assertEquals(2, server.requestCount)

            val req1 = server.takeRequest()
            assertEquals("/v1beta/models/$evaluatorModel:generateContent", req1.requestUrl?.encodedPath)
            assertEquals(testKey, req1.getHeader("x-goog-api-key"))
            val body1 = Json.parseToJsonElement(req1.body.readUtf8()).jsonObject
            assertEquals(
                "LOW",
                body1["generationConfig"]!!
                    .jsonObject["thinkingConfig"]!!
                    .jsonObject["thinkingLevel"]!!
                    .jsonPrimitive.content,
            )
            val entryProps =
                body1["generationConfig"]!!
                    .jsonObject["responseSchema"]!!
                    .jsonObject["properties"]!!
                    .jsonObject["entries"]!!
                    .jsonObject["items"]!!
                    .jsonObject["properties"]!!
                    .jsonObject
            assertNotNull(entryProps["word"])
            assertNotNull(entryProps["partOfSpeech"])
            assertNotNull(entryProps["meaningZh"])
            assertNotNull(entryProps["collocationOrExample"])
        }

    @Test
    fun lookupVocabularyWordsSkipsNetworkForBlankInputAndKeepsPartialResultsOnSecondChunkFailure() =
        runTest(testDispatcher) {
            val emptyResult =
                client.lookupVocabularyWords(
                    listOf("  ", "!!!"),
                    TargetBand.BAND_7_5,
                    evaluatorModel,
                    testKey,
                )
            assertEquals(QuizAiResult.Success(emptyList<VocabularyLookupItem>()), emptyResult)
            assertEquals(0, server.requestCount)

            val words = (1..22).map { "term$it" }
            val firstBatchEntries = (1..20).map { i -> lookupEntryJson("term$i", "n.", "詞義$i", "") }
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(wrapInEnvelope(lookupPayload(firstBatchEntries))),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(500)
                    .setBody("""{"error":{"message":"Boom with $testKey"}}"""),
            )

            val partial = client.lookupVocabularyWords(words, TargetBand.BAND_7_5, evaluatorModel, testKey)
            assertTrue(partial is QuizAiResult.Success)
            assertEquals(20, (partial as QuizAiResult.Success).value.size)
            assertTrue(degradedLogs.any { it.contains("status=\"DEGRADED\"") && !it.contains(testKey) })
        }

    @Test
    fun lookupVocabularyWordsRedactsApiKeyOnFailure() =
        runTest(testDispatcher) {
            server.enqueue(
                MockResponse()
                    .setResponseCode(500)
                    .setBody("""{"error":{"message":"Failed for key $testKey"}}"""),
            )

            val result = client.lookupVocabularyWords(listOf("mitigate"), TargetBand.BAND_7_5, evaluatorModel, testKey)
            assertTrue(result is QuizAiResult.Failure)
            val error = (result as QuizAiResult.Failure).error
            assertFalse(error.userMessage.contains(testKey))
        }

    @Test
    fun evaluateTranslationSendsLowThinkingStrictSchemaAndParsesResult() =
        runTest(testDispatcher) {
            server.enqueue(MockResponse().setResponseCode(200).setBody(validEvaluationEnvelope()))

            val result =
                client.evaluateTranslation(
                    chinesePrompt = "政府應該投資更多大眾運輸。",
                    userTranslation = "The government should invest more in public transport.",
                    referenceTranslations = listOf("Governments ought to invest more heavily in public transit."),
                    targetBand = TargetBand.BAND_8_0,
                    modelId = evaluatorModel,
                    apiKey = testKey,
                )

            assertTrue(result is QuizAiResult.Success)
            val eval = (result as QuizAiResult.Success).value
            assertEquals(TranslationVerdict.PASS, eval.verdict)
            assertEquals("意思表達準確！", eval.feedbackZh)

            val request = server.takeRequest()
            assertEquals("/v1beta/models/$evaluatorModel:generateContent", request.requestUrl?.encodedPath)
            assertEquals(testKey, request.getHeader("x-goog-api-key"))

            val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
            val genConfig = body["generationConfig"]!!.jsonObject
            assertEquals("application/json", genConfig["responseMimeType"]!!.jsonPrimitive.content)
            assertEquals("LOW", genConfig["thinkingConfig"]!!.jsonObject["thinkingLevel"]!!.jsonPrimitive.content)
            val props = genConfig["responseSchema"]!!.jsonObject["properties"]!!.jsonObject
            assertNotNull(props["verdict"])
            assertNotNull(props["feedbackZh"])
            assertNotNull(props["tipsZh"])
            assertNotNull(props["referenceTranslations"])
            assertNotNull(props["weakFocusAreas"])

            val systemText =
                body["systemInstruction"]!!
                    .jsonObject["parts"]!!
                    .jsonArray[0]
                    .jsonObject["text"]!!
                    .jsonPrimitive.content
            assertTrue(systemText.contains("PASS"))
            assertTrue(systemText.contains("CLOSE"))
            assertTrue(systemText.contains("NEEDS_WORK"))
        }

    @Test
    fun testConnectionSendsLowThinkingAndHandlesSuccessAndFailure() =
        runTest(testDispatcher) {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(wrapInEnvelope("""{"status":"ok"}""")),
            )

            val success = client.testConnection(evaluatorModel, testKey)
            assertTrue(success is QuizAiResult.Success)

            val request = server.takeRequest()
            assertEquals("/v1beta/models/$evaluatorModel:generateContent", request.requestUrl?.encodedPath)
            assertEquals(testKey, request.getHeader("x-goog-api-key"))
            val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
            assertEquals(
                "LOW",
                body["generationConfig"]!!
                    .jsonObject["thinkingConfig"]!!
                    .jsonObject["thinkingLevel"]!!
                    .jsonPrimitive.content,
            )

            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"candidates":[]}"""))
            val malformed = client.testConnection(evaluatorModel, testKey)
            assertTrue(malformed is QuizAiResult.Failure)
            assertTrue((malformed as QuizAiResult.Failure).error is QuizAiError.InvalidResponse)
        }

    @Test
    fun validatesMissingApiKeyAndInvalidModelBeforeNetworkCall() =
        runTest(testDispatcher) {
            val missing = client.generateDailyQuiz(QuizGenerationContext(TargetBand.BAND_7_5), generatorModel, "   ")
            assertEquals(QuizAiResult.Failure(QuizAiError.MissingApiKey), missing)

            val badModel = client.testConnection("bad/model?x=1", testKey)
            assertTrue(badModel is QuizAiResult.Failure)
            assertTrue((badModel as QuizAiResult.Failure).error is QuizAiError.InvalidModel)

            assertEquals(0, server.requestCount)
        }

    @Test
    fun mapsHttpErrorsAndRedactsApiKeyFromAllMessages() =
        runTest(testDispatcher) {
            val cases =
                listOf(
                    401 to QuizAiError.InvalidApiKey::class,
                    403 to QuizAiError.InvalidApiKey::class,
                    404 to QuizAiError.InvalidModel::class,
                    429 to QuizAiError.QuotaExceeded::class,
                    503 to QuizAiError.ServiceUnavailable::class,
                    500 to QuizAiError.UnknownError::class,
                )

            cases.forEach { (status, expectedClass) ->
                server.enqueue(
                    MockResponse()
                        .setResponseCode(status)
                        .setBody("""{"error":{"message":"Rejected key $testKey on server"}}"""),
                )
                val result =
                    client.generateDailyQuiz(
                        QuizGenerationContext(TargetBand.BAND_7_5),
                        generatorModel,
                        testKey,
                    )
                assertTrue("Expected failure for HTTP $status", result is QuizAiResult.Failure)
                val error = (result as QuizAiResult.Failure).error
                assertEquals("Wrong error type for HTTP $status", expectedClass, error::class)
                assertFalse(
                    "API key leaked for HTTP $status: ${error.userMessage}",
                    error.userMessage.contains(testKey),
                )
            }
        }

    @Test
    fun redactsApiKeyFromMalformedResponseErrorDetail() =
        runTest(testDispatcher) {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"promptFeedback":{"blockReason":"KEY_ECHO_$testKey"}}"""),
            )

            val result =
                client.evaluateTranslation(
                    "中",
                    "en",
                    listOf("ref"),
                    TargetBand.BAND_7_5,
                    evaluatorModel,
                    testKey,
                )

            assertTrue(result is QuizAiResult.Failure)
            val error = (result as QuizAiResult.Failure).error
            assertTrue(error is QuizAiError.InvalidResponse)
            assertFalse(error.userMessage.contains(testKey))
        }

    @Test
    fun mapsTimeoutToNetworkTimeout() =
        runTest(testDispatcher) {
            server.enqueue(
                MockResponse()
                    .setBody(validQuizEnvelope())
                    .setSocketPolicy(SocketPolicy.NO_RESPONSE),
            )

            val result = client.generateDailyQuiz(QuizGenerationContext(TargetBand.BAND_7_5), generatorModel, testKey)

            assertEquals(QuizAiResult.Failure(QuizAiError.NetworkTimeout), result)
        }

    @Test
    fun mapsTransportConnectivityFailuresToOffline() =
        runTest(testDispatcher) {
            val exceptions =
                listOf(
                    UnknownHostException("Unable to resolve host"),
                    ConnectException("Failed to connect"),
                )

            exceptions.forEach { failure ->
                val offlineOkHttp =
                    OkHttpClient
                        .Builder()
                        .addInterceptor { throw failure }
                        .build()
                val offlineClient =
                    GeminiQuizClient(
                        transport =
                            GeminiRestTransport(
                                okHttpClient = offlineOkHttp,
                                baseUrl = server.url("/").toString().trimEnd('/'),
                            ),
                        ioDispatcher = testDispatcher,
                        degradedEventLogger = DegradedEventLogger { _, message -> degradedLogs.add(message) },
                    )

                val result =
                    offlineClient.generateDailyQuiz(
                        QuizGenerationContext(TargetBand.BAND_7_5),
                        generatorModel,
                        testKey,
                    )

                assertEquals(
                    "Expected Offline for ${failure::class.simpleName}",
                    QuizAiResult.Failure(QuizAiError.Offline),
                    result,
                )
            }
        }

    @Test
    fun rejectsMalformedQuizPayloadFromHttp200() =
        runTest(testDispatcher) {
            server.enqueue(MockResponse().setResponseCode(200).setBody(wrapInEnvelope("""{"questions":[]}""")))

            val result = client.generateDailyQuiz(QuizGenerationContext(TargetBand.BAND_7_5), generatorModel, testKey)

            assertTrue(result is QuizAiResult.Failure)
            assertTrue((result as QuizAiResult.Failure).error is QuizAiError.InvalidResponse)
        }

    private fun validQuizEnvelope(
        includeKeyVocabulary: Boolean = false,
        includeMalformedKeyVocab: Boolean = false,
    ): String {
        val questions =
            (0 until 10).map { i ->
                buildJsonObject {
                    put("category", if (i >= 8) "READING" else "VOCABULARY")
                    if (i >= 8) put("passage", "Short passage $i.") else put("passage", JsonNull)
                    put("stem", "Question stem $i?")
                    put(
                        "options",
                        buildJsonArray {
                            add(JsonPrimitive("A"))
                            add(JsonPrimitive("B"))
                            add(JsonPrimitive("C"))
                            add(JsonPrimitive("D"))
                        },
                    )
                    put("correctOptionIndex", i % 4)
                    put("explanationZh", "簡短解析 $i")
                    if (includeKeyVocabulary && i == 0) {
                        put(
                            "keyVocabulary",
                            buildJsonArray {
                                add(lookupEntryJson("mitigate", "v.", "減輕", "mitigate risks"))
                                add(lookupEntryJson("pragmatic", "adj.", "務實的", "pragmatic approach"))
                                add(lookupEntryJson("ubiquitous", "adj.", "無所不在的", "ubiquitous access"))
                            },
                        )
                    } else if (includeMalformedKeyVocab && i == 0) {
                        put("keyVocabulary", JsonPrimitive("invalid"))
                    }
                }
            }
        val payload =
            buildJsonObject {
                put("questions", JsonArray(questions))
                put(
                    "translationPrompt",
                    buildJsonObject {
                        put("chinesePrompt", "政府應該投資大眾運輸以減少空氣污染。")
                        put(
                            "referenceTranslations",
                            buildJsonArray {
                                add(
                                    JsonPrimitive(
                                        "Governments should invest in public transport to reduce air pollution.",
                                    ),
                                )
                                add(JsonPrimitive("To curb air pollution, authorities ought to fund public transit."))
                            },
                        )
                        put(
                            "keyHints",
                            buildJsonArray {
                                add(JsonPrimitive("public transport"))
                                add(JsonPrimitive("air pollution"))
                            },
                        )
                    },
                )
            }
        return wrapInEnvelope(payload.toString())
    }

    private fun validEvaluationEnvelope(): String =
        wrapInEnvelope(
            buildJsonObject {
                put("verdict", "PASS")
                put("feedbackZh", "意思表達準確！")
                put("tipsZh", buildJsonArray { add(JsonPrimitive("可用 \"public transit\" 換字。")) })
                put(
                    "referenceTranslations",
                    buildJsonArray { add(JsonPrimitive("Governments should invest more in public transit.")) },
                )
            }.toString(),
        )

    @Test
    fun allGeminiResponseSchemasAvoidBoundedObjectArrays() {
        val schemas =
            mapOf(
                "QUIZ_GENERATION_SCHEMA" to GeminiQuizPromptsAndSchemas.QUIZ_GENERATION_SCHEMA,
                "TRANSLATION_EVAL_SCHEMA" to GeminiQuizPromptsAndSchemas.TRANSLATION_EVAL_SCHEMA,
                "VOCABULARY_LOOKUP_SCHEMA" to GeminiQuizPromptsAndSchemas.VOCABULARY_LOOKUP_SCHEMA,
                "CONNECTION_PROBE_SCHEMA" to GeminiQuizPromptsAndSchemas.CONNECTION_PROBE_SCHEMA,
            )

        schemas.forEach { (name, schema) ->
            assertNoBoundedObjectArrays(path = name, node = schema)
        }
    }

    private fun assertNoBoundedObjectArrays(
        path: String,
        node: JsonObject,
    ) {
        val type = node["type"]?.jsonPrimitive?.content
        if (type == "ARRAY") {
            val itemNode = node["items"]?.jsonObject
            if (itemNode?.get("type")?.jsonPrimitive?.content == "OBJECT") {
                assertNull("$path must not set minItems on an OBJECT array (Gemini FSM limit)", node["minItems"])
                assertNull("$path must not set maxItems on an OBJECT array (Gemini FSM limit)", node["maxItems"])
            }
            if (itemNode != null) {
                assertNoBoundedObjectArrays("$path[]", itemNode)
            }
        }
        node["properties"]?.jsonObject?.forEach { (key, child) ->
            assertNoBoundedObjectArrays("$path.$key", child.jsonObject)
        }
    }

    private fun lookupEntryJson(
        word: String,
        partOfSpeech: String,
        meaningZh: String,
        collocationOrExample: String,
    ): JsonObject =
        buildJsonObject {
            put("word", word)
            put("partOfSpeech", partOfSpeech)
            put("meaningZh", meaningZh)
            put("collocationOrExample", collocationOrExample)
        }

    private fun lookupPayload(entries: List<JsonObject>): String =
        buildJsonObject {
            put("entries", JsonArray(entries))
        }.toString()

    private fun wrapInEnvelope(text: String): String =
        JsonObject(
            mapOf(
                "candidates" to
                    JsonArray(
                        listOf(
                            buildJsonObject {
                                put(
                                    "content",
                                    buildJsonObject {
                                        put(
                                            "parts",
                                            JsonArray(listOf(buildJsonObject { put("text", JsonPrimitive(text)) })),
                                        )
                                    },
                                )
                            },
                        ),
                    ),
            ),
        ).toString()
}
