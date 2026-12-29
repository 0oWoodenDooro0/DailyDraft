package com.dailydraft.app.data.remote

import com.dailydraft.app.domain.digest.DigestAiResult
import com.dailydraft.app.domain.model.GrammarCorrection
import com.dailydraft.app.domain.model.ReviewAiError
import com.dailydraft.app.domain.model.ReviewSettings
import com.dailydraft.app.domain.repository.ApiKeyStore
import com.dailydraft.app.domain.repository.ModelSettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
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

class GeminiDigestClientTest {
    private lateinit var server: MockWebServer
    private lateinit var apiKeyStore: FakeApiKeyStore
    private lateinit var settingsRepository: FakeModelSettingsRepository
    private lateinit var client: GeminiDigestClient
    private val testKey = "AIzaSyDigestSecretKey42"

    private val sampleCorrections =
        listOf(
            GrammarCorrection(
                originalExcerpt = "I go",
                correctedText = "I went",
                category = "Verb Tense",
                explanation = "Use past simple.",
            ),
            GrammarCorrection(
                originalExcerpt = "buy book",
                correctedText = "buy a book",
                category = "Articles",
                explanation = "Add indefinite article.",
            ),
        )

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        apiKeyStore = FakeApiKeyStore(testKey)
        settingsRepository =
            FakeModelSettingsRepository(
                ReviewSettings(standardModelId = "gemini-3.5-flash-lite", deeperModelId = "gemini-3-flash-preview"),
            )
        val okHttp =
            OkHttpClient
                .Builder()
                .connectTimeout(2, TimeUnit.SECONDS)
                .readTimeout(1, TimeUnit.SECONDS)
                .writeTimeout(2, TimeUnit.SECONDS)
                .build()
        client =
            GeminiDigestClient(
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
    fun sendsHeaderNeverInUrlUsesStandardModelLowThinkingAndStrictSchema() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(200).setBody(validDigestResponse()))

            val result =
                client.generateDigest(
                    corrections = sampleCorrections,
                    windowStartMillis = 1_000L,
                    windowEndMillis = 8_000L,
                )

            assertTrue(result is DigestAiResult.Success)
            val payload = (result as DigestAiResult.Success).payload
            assertEquals("gemini-3.5-flash-lite", payload.modelId)
            assertEquals(1, payload.patterns.size)
            assertEquals("Past simple consistency", payload.patterns.first().title)

            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/v1beta/models/gemini-3.5-flash-lite:generateContent", request.requestUrl?.encodedPath)
            assertNull("API key must never be sent in query string", request.requestUrl?.queryParameter("key"))
            assertNull(request.requestUrl?.query)
            assertEquals(testKey, request.getHeader("x-goog-api-key"))

            val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
            val generationConfig = body["generationConfig"]!!.jsonObject
            assertEquals("application/json", generationConfig["responseMimeType"]!!.jsonPrimitive.content)
            assertEquals(
                "LOW",
                generationConfig["thinkingConfig"]!!.jsonObject["thinkingLevel"]!!.jsonPrimitive.content,
            )

            val schema = generationConfig["responseSchema"]!!.jsonObject
            val patternsSchema = schema["properties"]!!.jsonObject["patterns"]!!.jsonObject
            val itemProps = patternsSchema["items"]!!.jsonObject["properties"]!!.jsonObject
            assertNotNull(itemProps["title"])
            assertNotNull(itemProps["category"])
            assertNotNull(itemProps["occurrenceCount"])
            assertNotNull(itemProps["summary"])
            assertNotNull(itemProps["examples"])
            assertNotNull(itemProps["practiceSentences"])
        }

    @Test
    fun missingApiKeyAndInvalidModelShortCircuitWithoutNetworkCall() =
        runTest {
            apiKeyStore.clearApiKey()
            val missing = client.generateDigest(sampleCorrections, 1_000L, 2_000L)
            assertEquals(DigestAiResult.Failure(ReviewAiError.MissingApiKey), missing)

            apiKeyStore.saveApiKey(testKey)
            settingsRepository.saveSettings("bad/model name", "gemini-3-flash-preview")
            val invalid = client.generateDigest(sampleCorrections, 1_000L, 2_000L)
            assertTrue(invalid is DigestAiResult.Failure)
            assertTrue((invalid as DigestAiResult.Failure).error is ReviewAiError.InvalidModel)

            assertEquals(0, server.requestCount)
        }

    @Test
    fun mapsHttpErrorsAndTimeoutWithoutLeakingApiKey() =
        runTest {
            val cases =
                listOf(
                    401 to ReviewAiError.InvalidApiKey::class,
                    404 to ReviewAiError.InvalidModel::class,
                    429 to ReviewAiError.QuotaExceeded::class,
                    500 to ReviewAiError.UnknownError::class,
                )

            cases.forEach { (code, expectedClass) ->
                server.enqueue(
                    MockResponse()
                        .setResponseCode(code)
                        .setBody("""{"error":{"message":"Failed with $testKey"}}"""),
                )
                val result = client.generateDigest(sampleCorrections, 1_000L, 2_000L)
                assertTrue("Expected failure for HTTP $code", result is DigestAiResult.Failure)
                val error = (result as DigestAiResult.Failure).error
                assertEquals(expectedClass, error::class)
                assertFalse("API key leaked for HTTP $code", error.userMessage.contains(testKey))
            }

            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(validDigestResponse())
                    .setBodyDelay(2, TimeUnit.SECONDS),
            )
            val timeoutResult = client.generateDigest(sampleCorrections, 1_000L, 2_000L)
            assertEquals(DigestAiResult.Failure(ReviewAiError.NetworkTimeout), timeoutResult)
        }

    private fun validDigestResponse(): String {
        val inner =
            """
            {
              "patterns": [
                {
                  "title": "Past simple consistency",
                  "category": "Verb Tense",
                  "occurrenceCount": 2,
                  "summary": "Check past simple verbs when describing finished events.",
                  "examples": ["I go -> I went"],
                  "practiceSentences": [
                    {
                      "prompt": "Last night I eat dinner late.",
                      "suggestedCorrection": "Last night I ate dinner late.",
                      "focusNote": "Use ate for past simple."
                    }
                  ]
                }
              ]
            }
            """.trimIndent()
        return buildJsonObject {
            put(
                "candidates",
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
            )
        }.toString()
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
            key = rawKey.trim()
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

        override fun resetToDefaults(): ReviewSettings = ReviewSettings().also { flow.value = it }
    }
}
