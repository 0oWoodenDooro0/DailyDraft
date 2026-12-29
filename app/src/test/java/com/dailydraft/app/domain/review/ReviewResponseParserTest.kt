package com.dailydraft.app.domain.review

import com.dailydraft.app.domain.model.ReviewAiError
import com.dailydraft.app.domain.model.ReviewAiResult
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewResponseParserTest {
    private val modelId = "gemini-3.5-flash-lite"

    @Test
    fun parsesValidStructuredGeminiResponse() {
        val innerJson =
            """
            {
              "grammarBand": 6.5,
              "lexicalBand": 7.0,
              "corrections": [
                {
                  "originalExcerpt": "I go yesterday",
                  "suggestedCorrection": "I went yesterday",
                  "category": "Verb Tense",
                  "explanation": "Use past simple for a finished time in the past.",
                  "startOffset": 0,
                  "endOffset": 14
                }
              ],
              "vocabularyUpgrades": [
                {
                  "expression": "unwind after a hectic day",
                  "explanation": "A natural Band 7+ collocation for relaxing after busy work.",
                  "exampleSentence": "I like to unwind after a hectic day with a short walk."
                }
              ],
              "naturalRewrite": "I went to the park yesterday to unwind after a hectic day.",
              "dailyFocus": "Watch past simple verb endings when describing yesterday's events."
            }
            """.trimIndent()

        val result = ReviewResponseParser.parse(wrapInGeminiEnvelope(innerJson), modelId)

        assertTrue(result is ReviewAiResult.Success)
        val payload = (result as ReviewAiResult.Success).payload
        assertEquals(modelId, payload.modelId)
        assertEquals(6.5, payload.grammarBand, 0.0)
        assertEquals(7.0, payload.lexicalBand, 0.0)
        assertEquals(1, payload.corrections.size)
        val correction = payload.corrections.single()
        assertEquals("I go yesterday", correction.originalExcerpt)
        assertEquals("I went yesterday", correction.correctedText)
        assertEquals("Verb Tense", correction.category)
        assertEquals(0, correction.startOffset)
        assertEquals(14, correction.endOffset)
        assertEquals(1, payload.vocabularyUpgrades.size)
        assertEquals("unwind after a hectic day", payload.vocabularyUpgrades.single().expression)
        assertEquals("I went to the park yesterday to unwind after a hectic day.", payload.naturalRewrite)
        assertEquals("Watch past simple verb endings when describing yesterday's events.", payload.dailyFocus)
    }

    @Test
    fun ignoresGeminiThoughtPartsAndParsesFinalTextPart() {
        val innerJson = validInnerJson()
        val envelope =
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
                                                add(
                                                    buildJsonObject {
                                                        put("thought", true)
                                                        put("text", "Thinking about grammar band...")
                                                    },
                                                )
                                                add(
                                                    buildJsonObject {
                                                        put("text", innerJson)
                                                    },
                                                )
                                            },
                                        )
                                    },
                                )
                            },
                        )
                    },
                )
            }.toString()

        val result = ReviewResponseParser.parse(envelope, modelId)
        assertTrue(result is ReviewAiResult.Success)
        assertEquals(6.5, (result as ReviewAiResult.Success).payload.grammarBand, 0.0)
    }

    @Test
    fun allowsEmptyCorrectionsAndVocabularyUpgradesArrays() {
        val innerJson = validInnerJson(corrections = "[]", upgrades = "[]")
        val result = ReviewResponseParser.parse(wrapInGeminiEnvelope(innerJson), modelId)

        assertTrue(result is ReviewAiResult.Success)
        val payload = (result as ReviewAiResult.Success).payload
        assertTrue(payload.corrections.isEmpty())
        assertTrue(payload.vocabularyUpgrades.isEmpty())
    }

    @Test
    fun acceptsValidHalfStepBandBoundariesOneAndNine() {
        val innerJson = validInnerJson(grammarBand = "1.0", lexicalBand = "9.0")
        val result = ReviewResponseParser.parse(wrapInGeminiEnvelope(innerJson), modelId)

        assertTrue(result is ReviewAiResult.Success)
        val payload = (result as ReviewAiResult.Success).payload
        assertEquals(1.0, payload.grammarBand, 0.0)
        assertEquals(9.0, payload.lexicalBand, 0.0)
    }

    @Test
    fun normalizesInvalidOrNegativeOffsetsToNullWithoutFailingReview() {
        val innerJson =
            validInnerJson(
                corrections =
                    """
                    [
                      {
                        "originalExcerpt": "bad offset",
                        "suggestedCorrection": "valid offset",
                        "category": "Usage",
                        "explanation": "Offsets are invalid.",
                        "startOffset": 12,
                        "endOffset": 4
                      }
                    ]
                    """.trimIndent(),
            )

        val result = ReviewResponseParser.parse(wrapInGeminiEnvelope(innerJson), modelId)
        assertTrue(result is ReviewAiResult.Success)
        val correction = (result as ReviewAiResult.Success).payload.corrections.single()
        assertNull(correction.startOffset)
        assertNull(correction.endOffset)
    }

    @Test
    fun rejectsMalformedOrTruncatedEnvelopeAndInnerJson() {
        val truncatedEnvelope = """{"candidates":[{"content":{"parts":[{"text":"{"""
        val truncatedInner = wrapInGeminiEnvelope("""{"grammarBand": 6.5, "lexicalBand": 7.0""")
        val emptyCandidates = """{"candidates":[]}"""
        val blankBody = "   "

        listOf(truncatedEnvelope, truncatedInner, emptyCandidates, blankBody).forEach { raw ->
            val result = ReviewResponseParser.parse(raw, modelId)
            assertTrue("Expected failure for: $raw", result is ReviewAiResult.Failure)
            val error = (result as ReviewAiResult.Failure).error
            assertTrue(error is ReviewAiError.MalformedResponse)
            assertEquals(false, error.isTransient)
        }
    }

    @Test
    fun rejectsOutOfRangeNegativeAndNonHalfStepBandScores() {
        val invalidBands = listOf("0.5", "0.0", "-3.0", "9.5", "10.0", "6.3", "7.25", "\"6.5\"", "null")
        invalidBands.forEach { bad ->
            val badGrammar = wrapInGeminiEnvelope(validInnerJson(grammarBand = bad))
            val grammarResult = ReviewResponseParser.parse(badGrammar, modelId)
            assertTrue("Expected rejection for grammarBand=$bad", grammarResult is ReviewAiResult.Failure)
            assertTrue((grammarResult as ReviewAiResult.Failure).error is ReviewAiError.MalformedResponse)

            val badLexical = wrapInGeminiEnvelope(validInnerJson(lexicalBand = bad))
            val lexicalResult = ReviewResponseParser.parse(badLexical, modelId)
            assertTrue("Expected rejection for lexicalBand=$bad", lexicalResult is ReviewAiResult.Failure)
            assertTrue((lexicalResult as ReviewAiResult.Failure).error is ReviewAiError.MalformedResponse)
        }
    }

    @Test
    fun rejectsMissingOrBlankRequiredSections() {
        val blankRewrite = wrapInGeminiEnvelope(validInnerJson(naturalRewrite = "   "))
        val blankFocus = wrapInGeminiEnvelope(validInnerJson(dailyFocus = ""))
        val missingFocus =
            wrapInGeminiEnvelope(
                """
                {
                  "grammarBand": 6.5,
                  "lexicalBand": 6.5,
                  "corrections": [],
                  "vocabularyUpgrades": [],
                  "naturalRewrite": "A clean rewrite."
                }
                """.trimIndent(),
            )
        val missingCorrections =
            wrapInGeminiEnvelope(
                """
                {
                  "grammarBand": 6.5,
                  "lexicalBand": 6.5,
                  "vocabularyUpgrades": [],
                  "naturalRewrite": "A clean rewrite.",
                  "dailyFocus": "Check articles."
                }
                """.trimIndent(),
            )

        listOf(blankRewrite, blankFocus, missingFocus, missingCorrections).forEach { raw ->
            val result = ReviewResponseParser.parse(raw, modelId)
            assertTrue("Expected failure for: $raw", result is ReviewAiResult.Failure)
            assertTrue((result as ReviewAiResult.Failure).error is ReviewAiError.MalformedResponse)
        }
    }

    @Test
    fun rejectsBlankFieldsInsideCorrectionOrVocabularyUpgrade() {
        val badCorrection =
            wrapInGeminiEnvelope(
                validInnerJson(
                    corrections =
                        """
                        [{"originalExcerpt":" ", "suggestedCorrection":"went", "category":"Tense", "explanation":"Fix"}]
                        """.trimIndent(),
                ),
            )
        val badUpgrade =
            wrapInGeminiEnvelope(
                validInnerJson(
                    upgrades =
                        """
                        [{"expression":"great", "explanation":"", "exampleSentence":"Example."}]
                        """.trimIndent(),
                ),
            )

        assertTrue(ReviewResponseParser.parse(badCorrection, modelId) is ReviewAiResult.Failure)
        assertTrue(ReviewResponseParser.parse(badUpgrade, modelId) is ReviewAiResult.Failure)
    }

    @Test
    fun rejectsBlockedResponseWithoutCandidates() {
        val blocked = """{"promptFeedback":{"blockReason":"SAFETY"}}"""
        val result = ReviewResponseParser.parse(blocked, modelId)
        assertTrue(result is ReviewAiResult.Failure)
        val error = (result as ReviewAiResult.Failure).error
        assertTrue(error is ReviewAiError.MalformedResponse)
        assertTrue(error.userMessage.contains("SAFETY"))
    }

    private fun validInnerJson(
        grammarBand: String = "6.5",
        lexicalBand: String = "7.0",
        corrections: String = "[]",
        upgrades: String = "[]",
        naturalRewrite: String = "Yesterday I walked home through the rain.",
        dailyFocus: String = "Use consistent past tense throughout your entry.",
    ): String =
        """
        {
          "grammarBand": $grammarBand,
          "lexicalBand": $lexicalBand,
          "corrections": $corrections,
          "vocabularyUpgrades": $upgrades,
          "naturalRewrite": ${Json.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(naturalRewrite))},
          "dailyFocus": ${Json.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(dailyFocus))}
        }
        """.trimIndent()

    private fun wrapInGeminiEnvelope(innerText: String): String =
        JsonObject(
            mapOf(
                "candidates" to
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put(
                                    "content",
                                    buildJsonObject {
                                        put(
                                            "parts",
                                            buildJsonArray {
                                                add(buildJsonObject { put("text", innerText) })
                                            },
                                        )
                                    },
                                )
                            },
                        )
                    },
            ),
        ).toString()
}
