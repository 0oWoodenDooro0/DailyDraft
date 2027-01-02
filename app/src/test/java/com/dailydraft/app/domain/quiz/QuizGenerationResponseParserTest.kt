package com.dailydraft.app.domain.quiz

import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.QuizAiError
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuizGenerationResponseParserTest {
    @Test
    fun parsesValidTenQuestionQuizAndNormalizesBlankPassageToNull() {
        val questions =
            (0 until 10).map { i ->
                when (i) {
                    0 -> {
                        validQuestionJson(category = "VOCABULARY", passage = "   ", stem = "  Stem $i  ")
                    }

                    8 -> {
                        validQuestionJson(
                            category = "READING",
                            passage = "  Short academic passage.  ",
                            stem = "Stem $i",
                        )
                    }

                    9 -> {
                        validQuestionJson(category = "PARAPHRASING", passage = null, stem = "Stem $i")
                    }

                    else -> {
                        validQuestionJson(category = "GRAMMAR", stem = "Stem $i")
                    }
                }
            }
        val payload = validQuizPayloadJson(questions = questions)

        val result = QuizGenerationResponseParser.parse(wrapInGeminiEnvelope(payload))

        assertTrue(result is QuizAiResult.Success)
        val quiz = (result as QuizAiResult.Success).value
        assertEquals(10, quiz.questions.size)
        assertEquals((0..9).toList(), quiz.questions.map { it.index })
        assertEquals(QuestionCategory.VOCABULARY, quiz.questions[0].category)
        assertNull(quiz.questions[0].passage)
        assertEquals("Stem 0", quiz.questions[0].stem)
        assertEquals(QuestionCategory.READING, quiz.questions[8].category)
        assertEquals("Short academic passage.", quiz.questions[8].passage)
        assertEquals(QuestionCategory.PARAPHRASING, quiz.questions[9].category)
        assertNull(quiz.questions[9].passage)
        assertTrue(quiz.questions.all { it.selectedOptionIndex == null })
        assertEquals("許多城市正面臨嚴重的交通擁堵問題，因此政府應鼓勵民眾多搭乘大眾運輸工具。", quiz.translationPrompt.chinesePrompt)
        assertEquals(2, quiz.translationPrompt.referenceTranslations.size)
        assertEquals(2, quiz.translationPrompt.keyHints.size)
    }

    @Test
    fun concatenatesNonThoughtTextPartsAndSkipsThoughtParts() {
        val inner = validQuizPayloadJson(questions = defaultTenQuestions()).toString()
        val splitIndex = inner.length / 2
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
                                                        put("text", "internal reasoning")
                                                    },
                                                )
                                                add(buildJsonObject { put("text", inner.substring(0, splitIndex)) })
                                                add(buildJsonObject { put("text", inner.substring(splitIndex)) })
                                            },
                                        )
                                    },
                                )
                            },
                        )
                    },
                )
            }.toString()

        val result = QuizGenerationResponseParser.parse(envelope)

        assertTrue(result is QuizAiResult.Success)
        assertEquals(10, (result as QuizAiResult.Success).value.questions.size)
    }

    @Test
    fun rejectsBlankAndMalformedEnvelopeOrBlockedResponse() {
        val cases =
            listOf(
                "",
                "   ",
                "not json",
                "{}",
                """{"candidates":[]}""",
                """{"promptFeedback":{"blockReason":"SAFETY"}}""",
                """{"candidates":[{"content":{"parts":[]}}]}""",
                """{"candidates":[{"content":{"parts":[{"thought":true,"text":"only thought"}]}}]}""",
                wrapRawTextInEnvelope("{truncated"),
                wrapRawTextInEnvelope("[]"),
            )

        cases.forEach { raw ->
            val result = QuizGenerationResponseParser.parse(raw)
            assertTrue("Expected failure for: $raw", result is QuizAiResult.Failure)
            assertTrue((result as QuizAiResult.Failure).error is QuizAiError.InvalidResponse)
        }
    }

    @Test
    fun rejectsQuestionCountOtherThanTen() {
        val nine = wrapInGeminiEnvelope(validQuizPayloadJson(questions = defaultTenQuestions().take(9)))
        val eleven =
            wrapInGeminiEnvelope(
                validQuizPayloadJson(questions = defaultTenQuestions() + validQuestionJson()),
            )

        assertInvalid(QuizGenerationResponseParser.parse(nine))
        assertInvalid(QuizGenerationResponseParser.parse(eleven))
    }

    @Test
    fun rejectsInvalidOptionCountsAndBlankFields() {
        val badCases =
            listOf(
                replaceFirstQuestion {
                    it.put(
                        "options",
                        buildJsonArray {
                            add(JsonPrimitive("A"))
                            add(JsonPrimitive("B"))
                            add(JsonPrimitive("C"))
                        },
                    )
                },
                replaceFirstQuestion {
                    it.put(
                        "options",
                        buildJsonArray { repeat(5) { idx -> add(JsonPrimitive("Option $idx")) } },
                    )
                },
                replaceFirstQuestion {
                    it.put(
                        "options",
                        buildJsonArray {
                            add(JsonPrimitive("A"))
                            add(JsonPrimitive("   "))
                            add(JsonPrimitive("C"))
                            add(JsonPrimitive("D"))
                        },
                    )
                },
                replaceFirstQuestion { it.put("stem", JsonPrimitive("   ")) },
                replaceFirstQuestion { it.put("explanationZh", JsonPrimitive("")) },
                replaceFirstQuestion { it.put("category", JsonPrimitive("LISTENING")) },
                replaceFirstQuestion { it.put("correctOptionIndex", JsonPrimitive(-1)) },
                replaceFirstQuestion { it.put("correctOptionIndex", JsonPrimitive(4)) },
                replaceFirstQuestion { it.put("correctOptionIndex", JsonPrimitive("1")) },
                replaceFirstQuestion { it.put("correctOptionIndex", JsonPrimitive(1.5)) },
                replaceFirstQuestion { it.put("passage", JsonPrimitive(123)) },
            )

        badCases.forEach { payload ->
            assertInvalid(QuizGenerationResponseParser.parse(wrapInGeminiEnvelope(payload)))
        }
    }

    @Test
    fun rejectsBlankTranslationPromptOrEmptyReferenceTranslations() {
        val blankPrompt =
            wrapInGeminiEnvelope(
                validQuizPayloadJson(
                    questions = defaultTenQuestions(),
                    chinesePrompt = "   ",
                ),
            )
        val emptyRefs =
            wrapInGeminiEnvelope(
                validQuizPayloadJson(
                    questions = defaultTenQuestions(),
                    referenceTranslations = emptyList(),
                ),
            )
        val blankOnlyRefs =
            wrapInGeminiEnvelope(
                validQuizPayloadJson(
                    questions = defaultTenQuestions(),
                    referenceTranslations = listOf("", "   "),
                ),
            )

        assertInvalid(QuizGenerationResponseParser.parse(blankPrompt))
        assertInvalid(QuizGenerationResponseParser.parse(emptyRefs))
        assertInvalid(QuizGenerationResponseParser.parse(blankOnlyRefs))
    }

    @Test
    fun filtersBlankReferenceTranslationsAndKeyHintsWhenValidEntriesRemain() {
        val payload =
            validQuizPayloadJson(
                questions = defaultTenQuestions(),
                referenceTranslations = listOf("  ", "Valid reference sentence."),
                keyHints = listOf("   ", "public transport"),
            )

        val result = QuizGenerationResponseParser.parse(wrapInGeminiEnvelope(payload))

        assertTrue(result is QuizAiResult.Success)
        val prompt = (result as QuizAiResult.Success).value.translationPrompt
        assertEquals(listOf("Valid reference sentence."), prompt.referenceTranslations)
        assertEquals(listOf("public transport"), prompt.keyHints)
    }

    private fun assertInvalid(result: QuizAiResult<GeneratedDailyQuiz>) {
        assertTrue("Expected Failure but got $result", result is QuizAiResult.Failure)
        assertTrue((result as QuizAiResult.Failure).error is QuizAiError.InvalidResponse)
    }

    private fun replaceFirstQuestion(
        mutate: (MutableMap<String, kotlinx.serialization.json.JsonElement>) -> Unit,
    ): JsonObject {
        val questions = defaultTenQuestions().toMutableList()
        val first = questions[0].toMutableMap()
        mutate(first)
        questions[0] = JsonObject(first)
        return validQuizPayloadJson(questions = questions)
    }

    private fun defaultTenQuestions(): List<JsonObject> =
        (0 until 10).map { i -> validQuestionJson(stem = "Question $i?") }

    private fun validQuestionJson(
        category: String = "VOCABULARY",
        passage: String? = null,
        stem: String = "Which option best completes the sentence?",
        options: List<String> = listOf("Option A", "Option B", "Option C", "Option D"),
        correctOptionIndex: Int = 1,
        explanationZh: String = "這是一個簡潔的繁體中文解析。",
    ): JsonObject =
        buildJsonObject {
            put("category", category)
            if (passage == null) {
                put("passage", JsonNull)
            } else {
                put("passage", passage)
            }
            put("stem", stem)
            put("options", JsonArray(options.map { JsonPrimitive(it) }))
            put("correctOptionIndex", correctOptionIndex)
            put("explanationZh", explanationZh)
        }

    private fun validQuizPayloadJson(
        questions: List<JsonObject>,
        chinesePrompt: String = "許多城市正面臨嚴重的交通擁堵問題，因此政府應鼓勵民眾多搭乘大眾運輸工具。",
        referenceTranslations: List<String> =
            listOf(
                "Many cities are facing severe traffic congestion, so governments should encourage residents to use public transport.",
                "Because urban traffic congestion is worsening, authorities ought to promote public transit.",
            ),
        keyHints: List<String> = listOf("traffic congestion", "public transport"),
    ): JsonObject =
        buildJsonObject {
            put("questions", JsonArray(questions))
            put(
                "translationPrompt",
                buildJsonObject {
                    put("chinesePrompt", chinesePrompt)
                    put("referenceTranslations", JsonArray(referenceTranslations.map { JsonPrimitive(it) }))
                    put("keyHints", JsonArray(keyHints.map { JsonPrimitive(it) }))
                },
            )
        }

    private fun wrapInGeminiEnvelope(payload: JsonObject): String = wrapRawTextInEnvelope(payload.toString())

    private fun wrapRawTextInEnvelope(text: String): String =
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
