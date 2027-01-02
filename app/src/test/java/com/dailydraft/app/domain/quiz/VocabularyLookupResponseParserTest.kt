package com.dailydraft.app.domain.quiz

import com.dailydraft.app.domain.model.QuizAiError
import com.dailydraft.app.domain.review.DegradedEventLogger
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VocabularyLookupResponseParserTest {
    @Test
    fun parsesValidSingleAndBatchEntriesWithoutDegradedLog() {
        val warnings = mutableListOf<String>()
        val logger = DegradedEventLogger { _, message -> warnings.add(message) }
        val payload =
            buildJsonObject {
                put(
                    "entries",
                    buildJsonArray {
                        add(entryJson("  Mitigate! ", " v. ", " 減輕 ", " mitigate climate risks "))
                        add(entryJson("pragmatic", "adj.", "務實的", ""))
                    },
                )
            }

        val result = VocabularyLookupResponseParser.parse(wrapInEnvelope(payload.toString()), logger)

        assertTrue(result is QuizAiResult.Success)
        val entries = (result as QuizAiResult.Success).value
        assertEquals(
            listOf(
                VocabularyLookupItem("Mitigate", "v.", "減輕", "mitigate climate risks"),
                VocabularyLookupItem("pragmatic", "adj.", "務實的", ""),
            ),
            entries,
        )
        assertTrue("Expected no DEGRADED logs: $warnings", warnings.isEmpty())
    }

    @Test
    fun rejectsMalformedEnvelopeAndMissingOrNonArrayEntries() {
        val badCases =
            listOf(
                "",
                "not json",
                """{"candidates":[]}""",
                wrapInEnvelope("{}"),
                wrapInEnvelope("""{"entries":"not-an-array"}"""),
                wrapInEnvelope("""{"entries":null}"""),
            )
        badCases.forEach { raw ->
            val result = VocabularyLookupResponseParser.parse(raw)
            assertTrue("Expected Failure for $raw", result is QuizAiResult.Failure)
            assertTrue((result as QuizAiResult.Failure).error is QuizAiError.InvalidResponse)
        }
    }

    @Test
    fun dropsMalformedAndDuplicateEntriesLogsDegradedAndReturnsValidOnes() {
        val warnings = mutableListOf<String>()
        val logger = DegradedEventLogger { _, message -> warnings.add(message) }
        val payload =
            buildJsonObject {
                put(
                    "entries",
                    buildJsonArray {
                        add(entryJson("ubiquitous", "adj.", "無所不在的", "ubiquitous technology"))
                        add(entryJson("UBIQUITOUS!", "adj.", "重複", "dup"))
                        add(entryJson("   ", "n.", "空白", ""))
                        add(entryJson("!!!", "n.", "標點", ""))
                        add(entryJson("missingMeaning", "n.", "   ", ""))
                        add(JsonPrimitive("bad-item"))
                        add(
                            buildJsonObject {
                                put("word", "coherent")
                                put("partOfSpeech", JsonPrimitive(99))
                                put("meaningZh", "連貫的")
                                put("collocationOrExample", JsonNull)
                            },
                        )
                    },
                )
            }

        val result = VocabularyLookupResponseParser.parse(wrapInEnvelope(payload.toString()), logger)

        assertTrue(result is QuizAiResult.Success)
        assertEquals(
            listOf(
                VocabularyLookupItem("ubiquitous", "adj.", "無所不在的", "ubiquitous technology"),
                VocabularyLookupItem("coherent", "", "連貫的", ""),
            ),
            (result as QuizAiResult.Success).value,
        )
        assertEquals(1, warnings.size)
        assertTrue(warnings.single().contains("status=\"DEGRADED\""))
    }

    @Test
    fun clampsEntriesAboveMaxBatchSizeAndLogsDegraded() {
        val warnings = mutableListOf<String>()
        val logger = DegradedEventLogger { _, message -> warnings.add(message) }
        val payload =
            buildJsonObject {
                put(
                    "entries",
                    JsonArray(
                        (1..23).map { i -> entryJson("word$i", "n.", "意思$i", "example $i") },
                    ),
                )
            }

        val result = VocabularyLookupResponseParser.parse(wrapInEnvelope(payload.toString()), logger)

        assertTrue(result is QuizAiResult.Success)
        val entries = (result as QuizAiResult.Success).value
        assertEquals(VocabularyLookupResponseParser.MAX_BATCH_SIZE, entries.size)
        assertEquals("word1", entries.first().word)
        assertEquals("word20", entries.last().word)
        assertEquals(1, warnings.size)
        assertTrue(warnings.single().contains("status=\"DEGRADED\""))
    }

    @Test
    fun returnsEmptySuccessAndLogsDegradedWhenAllNonEmptyEntriesAreMalformed() {
        val warnings = mutableListOf<String>()
        val logger = DegradedEventLogger { _, message -> warnings.add(message) }
        val payload =
            buildJsonObject {
                put(
                    "entries",
                    buildJsonArray {
                        add(entryJson("!!!", "n.", "無效", ""))
                        add(JsonPrimitive(42))
                    },
                )
            }

        val result = VocabularyLookupResponseParser.parse(wrapInEnvelope(payload.toString()), logger)

        assertTrue(result is QuizAiResult.Success)
        assertTrue((result as QuizAiResult.Success).value.isEmpty())
        assertEquals(1, warnings.size)
        assertTrue(warnings.single().contains("status=\"DEGRADED\""))
    }

    private fun entryJson(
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

    private fun wrapInEnvelope(text: String): String =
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
                                            add(buildJsonObject { put("text", text) })
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
        }.toString()
}
