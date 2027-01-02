package com.dailydraft.app.domain.quiz

import com.dailydraft.app.domain.model.FocusArea
import com.dailydraft.app.domain.model.QuizAiError
import com.dailydraft.app.domain.model.TranslationVerdict
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationEvalResponseParserTest {
    @Test
    fun parsesValidEvaluationAndFiltersBlankTipsAndReferences() {
        val payload =
            buildJsonObject {
                put("verdict", "PASS")
                put("feedbackZh", "  意思完全正確，表達自然。  ")
                put(
                    "tipsZh",
                    buildJsonArray {
                        add(JsonPrimitive("  "))
                        add(JsonPrimitive("可用 \"public transit\" 讓語氣更學術。"))
                    },
                )
                put(
                    "referenceTranslations",
                    buildJsonArray {
                        add(JsonPrimitive(""))
                        add(JsonPrimitive("  Governments should promote public transport.  "))
                    },
                )
            }

        val result = TranslationEvalResponseParser.parse(wrapInEnvelope(payload.toString()))

        assertTrue(result is QuizAiResult.Success)
        val evaluation = (result as QuizAiResult.Success).value
        assertEquals(TranslationVerdict.PASS, evaluation.verdict)
        assertEquals("意思完全正確，表達自然。", evaluation.feedbackZh)
        assertEquals(listOf("可用 \"public transit\" 讓語氣更學術。"), evaluation.tipsZh)
        assertEquals(listOf("Governments should promote public transport."), evaluation.referenceTranslations)
    }

    @Test
    fun parsesCloseAndNeedsWorkVerdicts() {
        listOf(
            "CLOSE" to TranslationVerdict.CLOSE,
            "NEEDS_WORK" to TranslationVerdict.NEEDS_WORK,
        ).forEach { (raw, expected) ->
            val payload =
                buildJsonObject {
                    put("verdict", raw)
                    put("feedbackZh", "回饋內容")
                    put("tipsZh", buildJsonArray { add(JsonPrimitive("建議")) })
                    put("referenceTranslations", buildJsonArray { add(JsonPrimitive("Reference sentence.")) })
                }

            val result = TranslationEvalResponseParser.parse(wrapInEnvelope(payload.toString()))

            assertTrue(result is QuizAiResult.Success)
            assertEquals(expected, (result as QuizAiResult.Success).value.verdict)
        }
    }

    @Test
    fun parsesDeduplicatedTranslationWeakFocusAreasAndFiltersInvalidTokens() {
        val payload =
            buildJsonObject {
                put("verdict", "CLOSE")
                put("feedbackZh", "意思大致正確，但措辭可更自然。")
                put("tipsZh", buildJsonArray { add(JsonPrimitive("可用 urban congestion")) })
                put("referenceTranslations", buildJsonArray { add(JsonPrimitive("Reference sentence.")) })
                put(
                    "weakFocusAreas",
                    buildJsonArray {
                        add(JsonPrimitive("NATURAL_ACADEMIC_PHRASING"))
                        add(JsonPrimitive("COMPLEX_CLAUSES"))
                        add(JsonPrimitive("UNKNOWN_TOKEN"))
                        add(JsonPrimitive(123))
                        add(JsonPrimitive("NATURAL_ACADEMIC_PHRASING"))
                        add(JsonPrimitive("TRANSLATION_GRAMMAR_STRUCTURE"))
                    },
                )
            }

        val result = TranslationEvalResponseParser.parse(wrapInEnvelope(payload.toString()))

        assertTrue(result is QuizAiResult.Success)
        val evaluation = (result as QuizAiResult.Success).value
        assertEquals(
            listOf(FocusArea.NATURAL_ACADEMIC_PHRASING, FocusArea.TRANSLATION_GRAMMAR_STRUCTURE),
            evaluation.weakFocusAreas,
        )
    }

    @Test
    fun defaultsWeakFocusAreasToEmptyWhenMissingNullOrMalformed() {
        val payloads =
            listOf(
                """{"verdict":"PASS","feedbackZh":"ok","tipsZh":[],"referenceTranslations":["Ref."]}""",
                """{"verdict":"PASS","feedbackZh":"ok","tipsZh":[],"referenceTranslations":["Ref."],"weakFocusAreas":null}""",
                """{"verdict":"PASS","feedbackZh":"ok","tipsZh":[],"referenceTranslations":["Ref."],"weakFocusAreas":"bad"}""",
            )

        payloads.forEach { inner ->
            val result = TranslationEvalResponseParser.parse(wrapInEnvelope(inner))
            assertTrue("Expected success for $inner", result is QuizAiResult.Success)
            assertEquals(emptyList<FocusArea>(), (result as QuizAiResult.Success).value.weakFocusAreas)
        }
    }

    @Test
    fun rejectsMalformedOrInvalidEvaluationPayloads() {
        val invalidInnerPayloads =
            listOf(
                "not-json",
                "[]",
                """{"verdict":"GREAT","feedbackZh":"ok","tipsZh":[],"referenceTranslations":["Ref."]}""",
                """{"verdict":"pass","feedbackZh":"ok","tipsZh":[],"referenceTranslations":["Ref."]}""",
                """{"verdict":"PASS","feedbackZh":"   ","tipsZh":[],"referenceTranslations":["Ref."]}""",
                """{"verdict":"PASS","feedbackZh":"ok","tipsZh":[],"referenceTranslations":[]}""",
                """{"verdict":"PASS","feedbackZh":"ok","tipsZh":[],"referenceTranslations":["   "]}""",
                """{"verdict":"PASS","feedbackZh":"ok","tipsZh":"not-array","referenceTranslations":["Ref."]}""",
                """{"verdict":"PASS","feedbackZh":"ok","tipsZh":[123],"referenceTranslations":["Ref."]}""",
                """{"verdict":"PASS","feedbackZh":"ok","tipsZh":[],"referenceTranslations":[456]}""",
            )

        invalidInnerPayloads.forEach { inner ->
            val result = TranslationEvalResponseParser.parse(wrapInEnvelope(inner))
            assertTrue("Expected failure for inner=$inner", result is QuizAiResult.Failure)
            assertTrue((result as QuizAiResult.Failure).error is QuizAiError.InvalidResponse)
        }
    }

    @Test
    fun rejectsEmptyEnvelopeAndBlockedResponse() {
        assertTrue(TranslationEvalResponseParser.parse("") is QuizAiResult.Failure)
        assertTrue(
            TranslationEvalResponseParser.parse(
                """{"promptFeedback":{"blockReason":"OTHER"}}""",
            ) is QuizAiResult.Failure,
        )
    }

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
