package com.dailydraft.app.domain.digest

import com.dailydraft.app.domain.model.ReviewAiError
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DigestResponseParserTest {
    @Test
    fun parsesValidStructuredDigestResponse() {
        val inner =
            """
            {
              "patterns": [
                {
                  "title": "Past simple for finished events",
                  "category": "Verb Tense",
                  "occurrenceCount": 4,
                  "summary": "You often switch to present tense when recounting yesterday's events.",
                  "examples": ["I go to school -> I went to school", "She eat lunch -> She ate lunch"],
                  "practiceSentences": [
                    {
                      "prompt": "Yesterday I walk to the park and meet my friend.",
                      "suggestedCorrection": "Yesterday I walked to the park and met my friend.",
                      "focusNote": "Keep both verbs in past simple."
                    }
                  ]
                }
              ]
            }
            """.trimIndent()

        val result = DigestResponseParser.parse(wrapCandidate(inner), "gemini-3.5-flash-lite")

        assertTrue(result is DigestAiResult.Success)
        val payload = (result as DigestAiResult.Success).payload
        assertEquals("gemini-3.5-flash-lite", payload.modelId)
        assertEquals(1, payload.patterns.size)
        val pattern = payload.patterns.first()
        assertEquals("Past simple for finished events", pattern.title)
        assertEquals("Verb Tense", pattern.category)
        assertEquals(4, pattern.occurrenceCount)
        assertEquals(2, pattern.examples.size)
        assertEquals(1, pattern.practiceSentences.size)
        assertEquals(
            "Yesterday I walked to the park and met my friend.",
            pattern.practiceSentences.first().suggestedCorrection,
        )
    }

    @Test
    fun clampsPatternsToThreeExamplesToThreeAndPracticeSentencesToTwo() {
        val inner =
            """
            {
              "patterns": [
                {
                  "title": "Pattern 1",
                  "category": "Articles",
                  "occurrenceCount": 5,
                  "summary": "Missing articles.",
                  "examples": ["e1", "e2", "e3", "e4"],
                  "practiceSentences": [
                    {"prompt": "p1", "suggestedCorrection": "c1", "focusNote": "n1"},
                    {"prompt": "p2", "suggestedCorrection": "c2", "focusNote": "n2"},
                    {"prompt": "p3", "suggestedCorrection": "c3", "focusNote": "n3"}
                  ]
                },
                {"title": "Pattern 2", "category": "Prepositions", "occurrenceCount": 3, "summary": "Wrong preposition.", "examples": ["x"], "practiceSentences": []},
                {"title": "Pattern 3", "category": "Plurals", "occurrenceCount": 2, "summary": "Missing plural -s.", "examples": ["y"], "practiceSentences": []},
                {"title": "Pattern 4", "category": "Spelling", "occurrenceCount": 1, "summary": "Should be clamped.", "examples": ["z"], "practiceSentences": []}
              ]
            }
            """.trimIndent()

        val result = DigestResponseParser.parse(wrapCandidate(inner), "gemini-3.5-flash-lite")

        assertTrue(result is DigestAiResult.Success)
        val patterns = (result as DigestAiResult.Success).payload.patterns
        assertEquals(3, patterns.size)
        assertEquals(listOf("Pattern 1", "Pattern 2", "Pattern 3"), patterns.map { it.title })
        assertEquals(3, patterns.first().examples.size)
        assertEquals(2, patterns.first().practiceSentences.size)
    }

    @Test
    fun clampsNonPositiveOccurrenceCountToOne() {
        val inner =
            """
            {
              "patterns": [
                {
                  "title": "Article omission",
                  "category": "Articles",
                  "occurrenceCount": 0,
                  "summary": "Drop articles before singular nouns.",
                  "examples": ["buy book -> buy a book"],
                  "practiceSentences": []
                },
                {
                  "title": "Negative count test",
                  "category": "Tense",
                  "occurrenceCount": -5,
                  "summary": "Negative count clamped.",
                  "examples": [],
                  "practiceSentences": []
                }
              ]
            }
            """.trimIndent()

        val result = DigestResponseParser.parse(wrapCandidate(inner), "gemini-3.5-flash-lite")

        assertTrue(result is DigestAiResult.Success)
        val patterns = (result as DigestAiResult.Success).payload.patterns
        assertEquals(listOf(1, 1), patterns.map { it.occurrenceCount })
    }

    @Test
    fun rejectsBlankPatternTitle() {
        val inner =
            """
            {
              "patterns": [
                {
                  "title": "   ",
                  "category": "Articles",
                  "occurrenceCount": 2,
                  "summary": "Missing title.",
                  "examples": [],
                  "practiceSentences": []
                }
              ]
            }
            """.trimIndent()

        val result = DigestResponseParser.parse(wrapCandidate(inner), "gemini-3.5-flash-lite")

        assertTrue(result is DigestAiResult.Failure)
        assertTrue((result as DigestAiResult.Failure).error is ReviewAiError.MalformedResponse)
    }

    @Test
    fun rejectsEmptyMalformedAndMissingPatternsJson() {
        val invalidBodies =
            listOf(
                "",
                "   ",
                "not json at all",
                """{"candidates":[]}""",
                wrapCandidate("not valid inner json"),
                wrapCandidate("""{"patterns":[]}"""),
                wrapCandidate("""{"wrongField":123}"""),
            )

        invalidBodies.forEach { body ->
            val result = DigestResponseParser.parse(body, "gemini-3.5-flash-lite")
            assertTrue("Expected failure for body: $body", result is DigestAiResult.Failure)
            assertTrue((result as DigestAiResult.Failure).error is ReviewAiError.MalformedResponse)
        }
    }

    private fun wrapCandidate(innerText: String): String =
        buildJsonObject {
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
                                        JsonArray(listOf(buildJsonObject { put("text", JsonPrimitive(innerText)) })),
                                    )
                                },
                            )
                        },
                    ),
                ),
            )
        }.toString()
}
