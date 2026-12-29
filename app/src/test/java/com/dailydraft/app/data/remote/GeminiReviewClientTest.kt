package com.dailydraft.app.data.remote

import com.dailydraft.app.domain.model.ConnectionTestResult
import com.dailydraft.app.domain.model.ReviewAiError
import com.dailydraft.app.domain.model.ReviewAiResult
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewSettings
import com.dailydraft.app.domain.repository.ApiKeyStore
import com.dailydraft.app.domain.repository.ModelSettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class GeminiReviewClientTest {
    private lateinit var server: MockWebServer
    private lateinit var apiKeyStore: FakeApiKeyStore
    private lateinit var settingsRepository: FakeModelSettingsRepository
    private lateinit var client: GeminiReviewClient
    private val testKey = "AIzaSyMockServerSecretKey999"

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        apiKeyStore = FakeApiKeyStore(testKey)
        settingsRepository = FakeModelSettingsRepository(ReviewSettings())
        val okHttp =
            OkHttpClient
                .Builder()
                .connectTimeout(2, TimeUnit.SECONDS)
                .readTimeout(1, TimeUnit.SECONDS)
                .writeTimeout(2, TimeUnit.SECONDS)
                .build()
        client =
            GeminiReviewClient(
                transport =
                    GeminiRestTransport(
                        okHttpClient = okHttp,
                        baseUrl = server.url("/").toString().trimEnd('/'),
                    ),
                apiKeyStore = apiKeyStore,
                modelSettingsRepository = settingsRepository,
            )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun standardReviewSendsHeaderWithoutQueryParamModelPathLowThinkingAndSchema() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(200).setBody(validGeminiResponse()))

            val result = client.reviewEntry("Today I go to the library.", ReviewDepth.STANDARD)

            assertTrue(result is ReviewAiResult.Success)
            val payload = (result as ReviewAiResult.Success).payload
            assertEquals("gemini-3.5-flash-lite", payload.modelId)
            assertEquals(6.5, payload.grammarBand, 0.0)
            assertEquals(7.0, payload.lexicalBand, 0.0)

            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/v1beta/models/gemini-3.5-flash-lite:generateContent", request.requestUrl?.encodedPath)
            assertNull("API key must never be sent in query string", request.requestUrl?.queryParameter("key"))
            assertNull(request.requestUrl?.query)
            assertEquals(testKey, request.getHeader("x-goog-api-key"))

            val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
            val generationConfig = body["generationConfig"]!!.jsonObject
            assertEquals("application/json", generationConfig["responseMimeType"]!!.jsonPrimitive.content)
            val thinkingConfig = generationConfig["thinkingConfig"]!!.jsonObject
            assertEquals("LOW", thinkingConfig["thinkingLevel"]!!.jsonPrimitive.content)

            val schema = generationConfig["responseSchema"]!!.jsonObject
            assertEquals("OBJECT", schema["type"]!!.jsonPrimitive.content)
            val props = schema["properties"]!!.jsonObject
            assertNotNull(props["grammarBand"])
            assertNotNull(props["lexicalBand"])
            assertNotNull(props["corrections"])
            assertNotNull(props["vocabularyUpgrades"])
            assertNotNull(props["naturalRewrite"])
            assertNotNull(props["dailyFocus"])

            val correctionProps = props["corrections"]!!.jsonObject["items"]!!.jsonObject["properties"]!!.jsonObject
            assertNotNull(correctionProps["originalExcerpt"])
            assertNotNull(correctionProps["suggestedCorrection"])
            assertNotNull(correctionProps["category"])
            assertNotNull(correctionProps["explanation"])
            assertNotNull(correctionProps["startOffset"])
            assertNotNull(correctionProps["endOffset"])

            val upgradeProps = props["vocabularyUpgrades"]!!.jsonObject["items"]!!.jsonObject["properties"]!!.jsonObject
            assertNotNull(upgradeProps["expression"])
            assertNotNull(upgradeProps["explanation"])
            assertNotNull(upgradeProps["exampleSentence"])
        }

    @Test
    fun deeperReviewUsesConfiguredDeeperModelAndHighThinkingLevel() =
        runTest {
            settingsRepository.saveSettings("custom-lite", "gemini-3-flash-preview")
            server.enqueue(MockResponse().setResponseCode(200).setBody(validGeminiResponse()))

            val result = client.reviewEntry("Today I study very hard.", ReviewDepth.DEEPER)

            assertTrue(result is ReviewAiResult.Success)
            val request = server.takeRequest()
            assertEquals("/v1beta/models/gemini-3-flash-preview:generateContent", request.requestUrl?.encodedPath)
            val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
            val thinkingLevel =
                body["generationConfig"]!!
                    .jsonObject["thinkingConfig"]!!
                    .jsonObject["thinkingLevel"]!!
                    .jsonPrimitive.content
            assertEquals("HIGH", thinkingLevel)
        }

    @Test
    fun missingApiKeyReturnsMissingApiKeyWithoutNetworkCall() =
        runTest {
            apiKeyStore.clearApiKey()

            val result = client.reviewEntry("Some entry text.", ReviewDepth.STANDARD)

            assertEquals(ReviewAiResult.Failure(ReviewAiError.MissingApiKey), result)
            assertEquals(0, server.requestCount)
        }

    @Test
    fun mapsHttpErrorsAndNeverLeaksApiKeyInErrorMessage() =
        runTest {
            val cases =
                listOf(
                    Triple(401, """{"error":{"message":"Invalid key $testKey"}}""", ReviewAiError.InvalidApiKey::class),
                    Triple(403, """{"error":{"message":"Forbidden $testKey"}}""", ReviewAiError.InvalidApiKey::class),
                    Triple(
                        404,
                        """{"error":{"message":"Model missing $testKey"}}""",
                        ReviewAiError.InvalidModel::class,
                    ),
                    Triple(
                        429,
                        """{"error":{"message":"Quota exceeded $testKey"}}""",
                        ReviewAiError.QuotaExceeded::class,
                    ),
                    Triple(
                        503,
                        """{"error":{"message":"Unavailable $testKey"}}""",
                        ReviewAiError.ServiceUnavailable::class,
                    ),
                    Triple(
                        500,
                        """{"error":{"message":"Internal boom $testKey"}}""",
                        ReviewAiError.UnknownError::class,
                    ),
                    Triple(
                        400,
                        """{"error":{"message":"Bad request reflecting $testKey"}}""",
                        ReviewAiError.UnknownError::class,
                    ),
                )

            cases.forEach { (code, body, expectedClass) ->
                server.enqueue(MockResponse().setResponseCode(code).setBody(body))
                val result = client.reviewEntry("Sample diary text.", ReviewDepth.STANDARD)
                assertTrue("Expected failure for HTTP $code", result is ReviewAiResult.Failure)
                val error = (result as ReviewAiResult.Failure).error
                assertEquals("Unexpected error type for HTTP $code", expectedClass, error::class)
                assertFalse(
                    "API key leaked in error message for HTTP $code: ${error.userMessage}",
                    error.userMessage.contains(testKey),
                )
                when (code) {
                    429, 503, 500 -> assertTrue("HTTP $code should be transient", error.isTransient)
                    401, 403, 404, 400 -> assertFalse("HTTP $code should be non-transient", error.isTransient)
                }
            }
        }

    @Test
    fun mapsHttp400WithApiKeyInvalidReasonToInvalidApiKey() =
        runTest {
            server.enqueue(
                MockResponse().setResponseCode(400).setBody(
                    """{"error":{"status":"INVALID_ARGUMENT","message":"API key not valid. $testKey","details":[{"reason":"API_KEY_INVALID"}]}}""",
                ),
            )
            val result = client.reviewEntry("Sample text.", ReviewDepth.STANDARD)
            assertEquals(ReviewAiResult.Failure(ReviewAiError.InvalidApiKey), result)
        }

    @Test
    fun mapsSocketTimeoutToTransientNetworkTimeout() =
        runTest {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(validGeminiResponse())
                    .setBodyDelay(2, TimeUnit.SECONDS),
            )

            val result = client.reviewEntry("Slow network test.", ReviewDepth.STANDARD)
            assertTrue(result is ReviewAiResult.Failure)
            val error = (result as ReviewAiResult.Failure).error
            assertEquals(ReviewAiError.NetworkTimeout, error)
            assertTrue(error.isTransient)
        }

    @Test
    fun testConnectionSendsTinyStructuredProbeWithHeaderAndReturnsLatency() =
        runTest {
            val probeBody =
                buildJsonObject {
                    put(
                        "candidates",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put(
                                        "content",
                                        buildJsonObject {
                                            put(
                                                "parts",
                                                buildJsonArray {
                                                    add(buildJsonObject { put("text", """{"status":"ok"}""") })
                                                },
                                            )
                                        },
                                    )
                                },
                            )
                        },
                    )
                }.toString()
            server.enqueue(MockResponse().setResponseCode(200).setBody(probeBody))

            val result = client.testConnection(testKey, "gemini-3.5-flash-lite")

            assertTrue(result is ConnectionTestResult.Success)
            val success = result as ConnectionTestResult.Success
            assertEquals("gemini-3.5-flash-lite", success.modelId)
            assertTrue(success.latencyMs >= 0L)

            val request = server.takeRequest()
            assertEquals("/v1beta/models/gemini-3.5-flash-lite:generateContent", request.requestUrl?.encodedPath)
            assertNull(request.requestUrl?.query)
            assertEquals(testKey, request.getHeader("x-goog-api-key"))
        }

    @Test
    fun testConnectionRejectsBlankKeyOrInvalidModelWithoutNetworkCall() =
        runTest {
            val missingKey = client.testConnection("   ", "gemini-3.5-flash-lite")
            val badModel = client.testConnection(testKey, "bad model/id")

            assertEquals(ConnectionTestResult.Failure(ReviewAiError.MissingApiKey), missingKey)
            assertTrue(badModel is ConnectionTestResult.Failure)
            assertTrue((badModel as ConnectionTestResult.Failure).error is ReviewAiError.InvalidModel)
            assertEquals(0, server.requestCount)
        }

    @Test
    fun testConnectionMaps403WithoutLeakingKey() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":{"message":"Denied $testKey"}}"""))

            val result = client.testConnection(testKey, "gemini-3.5-flash-lite")
            assertTrue(result is ConnectionTestResult.Failure)
            val error = (result as ConnectionTestResult.Failure).error
            assertEquals(ReviewAiError.InvalidApiKey, error)
            assertFalse(error.userMessage.contains(testKey))
        }

    @Test
    fun testConnectionRejectsMalformedOrEmptyCandidateBodies() =
        runTest {
            val invalidBodies =
                listOf(
                    "not-json",
                    """{}""",
                    """{"candidates":[]}""",
                    """{"candidates":["unexpected"]}""",
                    """{"candidates":[{"content":"unexpected"}]}""",
                    """{"candidates":[{"content":{"parts":[]}}]}""",
                    """{"candidates":[{"content":{"parts":[{"text":"not-json-object"}]}}]}""",
                    """{"candidates":[{"content":{"parts":[{"text":"[]"}]}}]}""",
                )

            invalidBodies.forEach { body ->
                server.enqueue(MockResponse().setResponseCode(200).setBody(body))
                val result = client.testConnection(testKey, "gemini-3.5-flash-lite")
                assertTrue("Expected failure for body=$body", result is ConnectionTestResult.Failure)
                val error = (result as ConnectionTestResult.Failure).error
                assertTrue(
                    "Expected MalformedResponse for body=$body but got $error",
                    error is ReviewAiError.MalformedResponse,
                )
            }
        }

    private fun validGeminiResponse(): String {
        val inner =
            """
            {
              "grammarBand": 6.5,
              "lexicalBand": 7.0,
              "corrections": [
                {
                  "originalExcerpt": "I go",
                  "suggestedCorrection": "I went",
                  "category": "Verb Tense",
                  "explanation": "Use past simple.",
                  "startOffset": 6,
                  "endOffset": 10
                }
              ],
              "vocabularyUpgrades": [
                {
                  "expression": "quiet corner",
                  "explanation": "Natural collocation.",
                  "exampleSentence": "I found a quiet corner in the library."
                }
              ],
              "naturalRewrite": "Today I went to the library and found a quiet corner.",
              "dailyFocus": "Check past tense verbs."
            }
            """.trimIndent()
        return JsonObject(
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
                                            JsonArray(listOf(buildJsonObject { put("text", JsonPrimitive(inner)) })),
                                        )
                                    },
                                )
                            },
                        ),
                    ),
            ),
        ).toString()
    }

    private class FakeApiKeyStore(
        initialKey: String?,
    ) : ApiKeyStore {
        private var key: String? = initialKey
        private val flow = MutableStateFlow(initialKey != null)

        override fun observeHasApiKey(): Flow<Boolean> = flow

        override fun hasApiKey(): Boolean = key != null

        override fun getApiKey(): String? = key

        override fun saveApiKey(rawKey: String): Result<Unit> {
            val trimmed = rawKey.trim()
            if (trimmed.isEmpty()) return Result.failure(IllegalArgumentException("Blank"))
            key = trimmed
            flow.value = true
            return Result.success(Unit)
        }

        override fun clearApiKey() {
            key = null
            flow.value = false
        }
    }

    private class FakeModelSettingsRepository(
        initial: ReviewSettings,
    ) : ModelSettingsRepository {
        private val flow = MutableStateFlow(initial)

        override fun observeSettings(): Flow<ReviewSettings> = flow

        override fun getSettings(): ReviewSettings = flow.value

        override fun saveSettings(
            standardModelId: String,
            deeperModelId: String,
        ): Result<ReviewSettings> {
            val updated = ReviewSettings(standardModelId.trim(), deeperModelId.trim())
            flow.value = updated
            return Result.success(updated)
        }

        override fun resetToDefaults(): ReviewSettings {
            val defaults = ReviewSettings()
            flow.value = defaults
            return defaults
        }
    }
}
