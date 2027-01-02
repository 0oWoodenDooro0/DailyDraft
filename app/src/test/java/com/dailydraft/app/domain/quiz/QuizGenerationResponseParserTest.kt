package com.dailydraft.app.domain.quiz

import com.dailydraft.app.domain.model.FocusArea
import com.dailydraft.app.domain.model.McqKeyVocabulary
import com.dailydraft.app.domain.model.QuestionCategory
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

    @Test
    fun parsesValidFocusAreaAndDegradesGracefullyOnUnknownMismatchedOrMalformedFocusArea() {
        val questions =
            (0 until 10).map { i ->
                when (i) {
                    0 -> {
                        validQuestionJson(category = "VOCABULARY", focusArea = "ACADEMIC_COLLOCATIONS", stem = "Q0")
                    }

                    1 -> {
                        validQuestionJson(category = "GRAMMAR", focusArea = "COMPLEX_CLAUSES", stem = "Q1")
                    }

                    2 -> {
                        validQuestionJson(category = "PARAPHRASING", focusArea = "SYNONYM_PRECISION", stem = "Q2")
                    }

                    3 -> {
                        validQuestionJson(
                            category = "READING",
                            passage = "Short text.",
                            focusArea = "INFERENCE_AND_ATTITUDE",
                            stem = "Q3",
                        )
                    }

                    4 -> {
                        validQuestionJson(category = "VOCABULARY", focusArea = "COMPLEX_CLAUSES", stem = "Q4")
                    }

                    5 -> {
                        validQuestionJson(category = "GRAMMAR", focusArea = "UNKNOWN_SKILL", stem = "Q5")
                    }

                    6 -> {
                        validQuestionJson(category = "READING", passage = "Short text.", focusArea = null, stem = "Q6")
                    }

                    7 -> {
                        val base = validQuestionJson(category = "PARAPHRASING", stem = "Q7").toMutableMap()
                        base["focusArea"] = JsonPrimitive(42)
                        JsonObject(base)
                    }

                    else -> {
                        validQuestionJson(category = "VOCABULARY", stem = "Q$i")
                    }
                }
            }

        val result = QuizGenerationResponseParser.parse(wrapInGeminiEnvelope(validQuizPayloadJson(questions)))

        assertTrue(result is QuizAiResult.Success)
        val parsed = (result as QuizAiResult.Success).value.questions
        assertEquals(FocusArea.ACADEMIC_COLLOCATIONS, parsed[0].focusArea)
        assertEquals(FocusArea.COMPLEX_CLAUSES, parsed[1].focusArea)
        assertEquals(FocusArea.SYNONYM_PRECISION, parsed[2].focusArea)
        assertEquals(FocusArea.INFERENCE_AND_ATTITUDE, parsed[3].focusArea)
        assertNull(parsed[4].focusArea)
        assertNull(parsed[5].focusArea)
        assertNull(parsed[6].focusArea)
        assertNull(parsed[7].focusArea)
        assertNull(parsed[8].focusArea)
    }

    @Test
    fun parsesValidKeyVocabularyAndToleratesLegacyOmissionWithoutDegradedLog() {
        val warnings = mutableListOf<String>()
        val logger = DegradedEventLogger { _, message -> warnings.add(message) }
        val vocabArray =
            buildJsonArray {
                add(vocabItemJson("  Mitigate! ", " v. ", " 減輕 ", " mitigate the impact "))
                add(vocabItemJson("pragmatic", "adj.", "務實的", "a pragmatic approach"))
                add(vocabItemJson("ubiquitous", "adj.", "無所不在的", ""))
            }
        val questions =
            (0 until 10).map { i ->
                if (i == 0) {
                    val base = validQuestionJson(stem = "Q0").toMutableMap()
                    base["keyVocabulary"] = vocabArray
                    JsonObject(base)
                } else {
                    validQuestionJson(stem = "Q$i")
                }
            }

        val result = QuizGenerationResponseParser.parse(wrapInGeminiEnvelope(validQuizPayloadJson(questions)), logger)

        assertTrue(result is QuizAiResult.Success)
        val parsed = (result as QuizAiResult.Success).value.questions
        assertEquals(
            listOf(
                McqKeyVocabulary("Mitigate", "v.", "減輕", "mitigate the impact"),
                McqKeyVocabulary("pragmatic", "adj.", "務實的", "a pragmatic approach"),
                McqKeyVocabulary("ubiquitous", "adj.", "無所不在的", ""),
            ),
            parsed[0].keyVocabulary,
        )
        assertTrue(parsed[1].keyVocabulary.isEmpty())
        assertTrue("Expected no DEGRADED logs on valid or omitted keyVocabulary: $warnings", warnings.isEmpty())
    }

    @Test
    fun clampsDropsMalformedDuplicatesAndLogsDegradedForKeyVocabularyWithoutFailingQuiz() {
        val warnings = mutableListOf<String>()
        val logger = DegradedEventLogger { _, message -> warnings.add(message) }
        val noisyVocab =
            buildJsonArray {
                add(vocabItemJson("mitigate", "v.", "減輕", "mitigate risks"))
                add(vocabItemJson("MITIGATE!", "v.", "重複詞", "duplicate"))
                add(vocabItemJson("   ", "n.", "空白詞", ""))
                add(vocabItemJson("!!!", "n.", "標點詞", ""))
                add(vocabItemJson("missingMeaning", "n.", "   ", ""))
                add(JsonPrimitive("not-an-object"))
                add(vocabItemJson("resilient", "adj.", "有韌性的", "resilient economy"))
                add(vocabItemJson("alleviate", "v.", "緩解", "alleviate poverty"))
                add(vocabItemJson("exacerbate", "v.", "加劇", "exacerbate tensions"))
                add(vocabItemJson("sustainable", "adj.", "永續的", "sustainable growth"))
                add(vocabItemJson("extraOverflow", "n.", "超出上限", "should be clamped"))
            }
        val questions =
            (0 until 10).map { i ->
                when (i) {
                    0 -> {
                        val base = validQuestionJson(stem = "Q0").toMutableMap()
                        base["keyVocabulary"] = noisyVocab
                        JsonObject(base)
                    }

                    1 -> {
                        val base = validQuestionJson(stem = "Q1").toMutableMap()
                        base["keyVocabulary"] = JsonPrimitive("not-an-array")
                        JsonObject(base)
                    }

                    2 -> {
                        val base = validQuestionJson(stem = "Q2").toMutableMap()
                        base["keyVocabulary"] =
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put("word", "coherent")
                                        put("partOfSpeech", JsonPrimitive(123))
                                        put("meaningZh", "連貫的")
                                        put("collocationOrExample", JsonNull)
                                    },
                                )
                            }
                        JsonObject(base)
                    }

                    3 -> {
                        val base = validQuestionJson(stem = "Q3").toMutableMap()
                        base["keyVocabulary"] = JsonNull
                        JsonObject(base)
                    }

                    else -> {
                        validQuestionJson(stem = "Q$i")
                    }
                }
            }

        val result = QuizGenerationResponseParser.parse(wrapInGeminiEnvelope(validQuizPayloadJson(questions)), logger)

        assertTrue(result is QuizAiResult.Success)
        val parsed = (result as QuizAiResult.Success).value.questions
        assertEquals(
            listOf("mitigate", "resilient", "alleviate", "exacerbate", "sustainable"),
            parsed[0].keyVocabulary.map { it.word },
        )
        assertTrue(parsed[1].keyVocabulary.isEmpty())
        assertEquals(
            listOf(McqKeyVocabulary("coherent", "", "連貫的", "")),
            parsed[2].keyVocabulary,
        )
        assertTrue(parsed[3].keyVocabulary.isEmpty())
        assertTrue(warnings.size >= 3)
        assertTrue(warnings.all { it.contains("status=\"DEGRADED\"") })
    }

    private fun vocabItemJson(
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
        focusArea: String? = null,
        passage: String? = null,
        stem: String = "Which option best completes the sentence?",
        options: List<String> = listOf("Option A", "Option B", "Option C", "Option D"),
        correctOptionIndex: Int = 1,
        explanationZh: String = "這是一個簡潔的繁體中文解析。",
    ): JsonObject =
        buildJsonObject {
            put("category", category)
            if (focusArea != null) {
                put("focusArea", focusArea)
            }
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
