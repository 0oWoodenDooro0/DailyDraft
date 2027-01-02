package com.dailydraft.app.data.remote

import com.dailydraft.app.domain.model.AdaptiveBand
import com.dailydraft.app.domain.model.FocusArea
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.model.TranslationVerdict
import com.dailydraft.app.domain.quiz.QuizGenerationContext
import com.dailydraft.app.domain.quiz.QuizGenerationResponseParser
import com.dailydraft.app.domain.vocab.VocabularyWordNormalizer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal object GeminiQuizPromptsAndSchemas {
    const val THINKING_LEVEL_MEDIUM = "MEDIUM"
    const val THINKING_LEVEL_LOW = "LOW"
    const val CONNECTION_PROBE_PROMPT = "Reply with JSON {\"status\":\"ok\"}."

    val QUIZ_GENERATION_SYSTEM_INSTRUCTION =
        """
        You are an experienced IELTS Academic exam designer helping Traditional Chinese learners build a daily English habit.
        Return strictly valid JSON matching the provided schema.
        Use natural, accurate Traditional Chinese (繁體中文) for `explanationZh`, `chinesePrompt`, and `keyVocabulary.meaningZh`, while keeping English expressions, collocations, and reference answers in idiomatic academic English.
        Do not repeat trivial distractors; ensure each question has exactly one unambiguous best answer.
        """.trimIndent()

    val TRANSLATION_EVAL_SYSTEM_INSTRUCTION =
        """
        You are a friendly, pragmatic IELTS coach evaluating a Chinese-to-English translation sentence with a lenient semantic standard ("意思對就好").
        Assign `verdict`:
        - `PASS`: Core meaning is accurately conveyed, even with minor phrasing, article, or grammar variations.
        - `CLOSE`: Partially accurate or understandable, but has noticeable nuance drift, awkward phrasing, or an omitted minor idea.
        - `NEEDS_WORK`: Core meaning is incorrect, severely distorted, or missing major information.
        Provide:
        - `feedbackZh`: 1-2 encouraging sentences in Traditional Chinese (繁體中文).
        - `tipsZh`: 1-2 concise, practical phrasing tips in Traditional Chinese (keeping key English words/phrases intact).
        - `referenceTranslations`: 1-2 natural Band 7+ English versions.
        - `weakFocusAreas`: 0-2 weaknesses from [CORE_MEANING_ACCURACY, NATURAL_ACADEMIC_PHRASING, TRANSLATION_GRAMMAR_STRUCTURE]. Use an empty array when `verdict` is `PASS` and no notable weakness remains.
        Return strictly valid JSON matching the provided schema.
        """.trimIndent()

    val VOCABULARY_LOOKUP_SYSTEM_INSTRUCTION =
        """
        You are an IELTS Academic vocabulary tutor helping Traditional Chinese learners build a personal lexicon.
        For each requested English word or phrase, return one concise entry with:
        - `word`: the original English word or phrase.
        - `partOfSpeech`: concise abbreviation such as `n.`, `v.`, `adj.`, `adv.`, or `phrase`.
        - `meaningZh`: accurate Traditional Chinese (繁體中文) definition relevant to IELTS Academic context.
        - `collocationOrExample`: one short natural academic collocation or example sentence in English.
        Return strictly valid JSON matching the provided schema. Do not omit valid words.
        """.trimIndent()

    private val KEY_VOCABULARY_ITEM_SCHEMA: JsonObject =
        buildJsonObject {
            put("type", "OBJECT")
            put(
                "properties",
                buildJsonObject {
                    put("word", buildJsonObject { put("type", "STRING") })
                    put("partOfSpeech", buildJsonObject { put("type", "STRING") })
                    put("meaningZh", buildJsonObject { put("type", "STRING") })
                    put("collocationOrExample", buildJsonObject { put("type", "STRING") })
                },
            )
            put(
                "required",
                JsonArray(
                    listOf(
                        JsonPrimitive("word"),
                        JsonPrimitive("partOfSpeech"),
                        JsonPrimitive("meaningZh"),
                        JsonPrimitive("collocationOrExample"),
                    ),
                ),
            )
        }

    private val QUESTION_ITEM_SCHEMA: JsonObject =
        buildJsonObject {
            put("type", "OBJECT")
            put(
                "properties",
                buildJsonObject {
                    put(
                        "category",
                        buildJsonObject {
                            put("type", "STRING")
                            put("enum", JsonArray(QuestionCategory.entries.map { JsonPrimitive(it.name) }))
                        },
                    )
                    put(
                        "focusArea",
                        buildJsonObject {
                            put("type", "STRING")
                            put("enum", JsonArray(FocusArea.mcqEntries.map { JsonPrimitive(it.name) }))
                        },
                    )
                    put(
                        "passage",
                        buildJsonObject {
                            put("type", "STRING")
                            put("nullable", true)
                        },
                    )
                    put("stem", buildJsonObject { put("type", "STRING") })
                    put(
                        "options",
                        buildJsonObject {
                            put("type", "ARRAY")
                            put("minItems", QuizGenerationResponseParser.EXPECTED_OPTION_COUNT)
                            put("maxItems", QuizGenerationResponseParser.EXPECTED_OPTION_COUNT)
                            put("items", buildJsonObject { put("type", "STRING") })
                        },
                    )
                    put("correctOptionIndex", buildJsonObject { put("type", "INTEGER") })
                    put("explanationZh", buildJsonObject { put("type", "STRING") })
                    put(
                        "keyVocabulary",
                        buildJsonObject {
                            put("type", "ARRAY")
                            put("minItems", 3)
                            put("maxItems", QuizGenerationResponseParser.MAX_KEY_VOCABULARY_COUNT)
                            put("items", KEY_VOCABULARY_ITEM_SCHEMA)
                        },
                    )
                },
            )
            put(
                "required",
                JsonArray(
                    listOf(
                        JsonPrimitive("category"),
                        JsonPrimitive("focusArea"),
                        JsonPrimitive("stem"),
                        JsonPrimitive("options"),
                        JsonPrimitive("correctOptionIndex"),
                        JsonPrimitive("explanationZh"),
                        JsonPrimitive("keyVocabulary"),
                    ),
                ),
            )
        }

    private val TRANSLATION_PROMPT_SCHEMA: JsonObject =
        buildJsonObject {
            put("type", "OBJECT")
            put(
                "properties",
                buildJsonObject {
                    put("chinesePrompt", buildJsonObject { put("type", "STRING") })
                    put("referenceTranslations", stringArraySchema(minItems = 2))
                    put("keyHints", stringArraySchema(minItems = 2))
                },
            )
            put(
                "required",
                JsonArray(
                    listOf(
                        JsonPrimitive("chinesePrompt"),
                        JsonPrimitive("referenceTranslations"),
                        JsonPrimitive("keyHints"),
                    ),
                ),
            )
        }

    val QUIZ_GENERATION_SCHEMA: JsonObject =
        buildJsonObject {
            put("type", "OBJECT")
            put(
                "properties",
                buildJsonObject {
                    put(
                        "questions",
                        buildJsonObject {
                            put("type", "ARRAY")
                            put("minItems", QuizGenerationResponseParser.EXPECTED_QUESTION_COUNT)
                            put("maxItems", QuizGenerationResponseParser.EXPECTED_QUESTION_COUNT)
                            put("items", QUESTION_ITEM_SCHEMA)
                        },
                    )
                    put("translationPrompt", TRANSLATION_PROMPT_SCHEMA)
                },
            )
            put("required", JsonArray(listOf(JsonPrimitive("questions"), JsonPrimitive("translationPrompt"))))
        }

    val TRANSLATION_EVAL_SCHEMA: JsonObject =
        buildJsonObject {
            put("type", "OBJECT")
            put(
                "properties",
                buildJsonObject {
                    put(
                        "verdict",
                        buildJsonObject {
                            put("type", "STRING")
                            put("enum", JsonArray(TranslationVerdict.entries.map { JsonPrimitive(it.name) }))
                        },
                    )
                    put("feedbackZh", buildJsonObject { put("type", "STRING") })
                    put("tipsZh", stringArraySchema(minItems = 1))
                    put("referenceTranslations", stringArraySchema(minItems = 1))
                    put(
                        "weakFocusAreas",
                        buildJsonObject {
                            put("type", "ARRAY")
                            put(
                                "items",
                                buildJsonObject {
                                    put("type", "STRING")
                                    put(
                                        "enum",
                                        JsonArray(FocusArea.translationEntries.map { JsonPrimitive(it.name) }),
                                    )
                                },
                            )
                        },
                    )
                },
            )
            put(
                "required",
                JsonArray(
                    listOf(
                        JsonPrimitive("verdict"),
                        JsonPrimitive("feedbackZh"),
                        JsonPrimitive("tipsZh"),
                        JsonPrimitive("referenceTranslations"),
                        JsonPrimitive("weakFocusAreas"),
                    ),
                ),
            )
        }

    val VOCABULARY_LOOKUP_SCHEMA: JsonObject =
        buildJsonObject {
            put("type", "OBJECT")
            put(
                "properties",
                buildJsonObject {
                    put(
                        "entries",
                        buildJsonObject {
                            put("type", "ARRAY")
                            put("items", KEY_VOCABULARY_ITEM_SCHEMA)
                        },
                    )
                },
            )
            put("required", JsonArray(listOf(JsonPrimitive("entries"))))
        }

    val CONNECTION_PROBE_SCHEMA: JsonObject =
        buildJsonObject {
            put("type", "OBJECT")
            put(
                "properties",
                buildJsonObject {
                    put("status", buildJsonObject { put("type", "STRING") })
                },
            )
            put("required", JsonArray(listOf(JsonPrimitive("status"))))
        }

    fun buildRequestBody(
        systemInstruction: String?,
        userPrompt: String,
        responseSchema: JsonObject,
        thinkingLevel: String,
    ): JsonObject =
        buildJsonObject {
            if (systemInstruction != null) {
                put(
                    "systemInstruction",
                    buildJsonObject {
                        put(
                            "parts",
                            buildJsonArray {
                                add(buildJsonObject { put("text", systemInstruction) })
                            },
                        )
                    },
                )
            }
            put(
                "contents",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put(
                                "parts",
                                buildJsonArray {
                                    add(buildJsonObject { put("text", userPrompt) })
                                },
                            )
                        },
                    )
                },
            )
            put(
                "generationConfig",
                buildJsonObject {
                    put("responseMimeType", "application/json")
                    put("responseSchema", responseSchema)
                    put(
                        "thinkingConfig",
                        buildJsonObject {
                            put("thinkingLevel", thinkingLevel)
                        },
                    )
                },
            )
        }

    fun buildQuizGenerationUserPrompt(context: QuizGenerationContext): String {
        val defaultBand = AdaptiveBand.fromTargetBand(context.targetBand)
        val bandLines =
            QuestionCategory.entries.joinToString(separator = "\n") { category ->
                val band = context.categoryBands[category] ?: defaultBand
                "  * ${category.name}: ${band.label}"
            }
        val weakSection =
            if (context.weakFocusAreas.isEmpty()) {
                ""
            } else {
                val labels = context.weakFocusAreas.distinct().joinToString(", ") { it.name }
                "\n- Recent weak focus areas to reinforce naturally: $labels."
            }
        val sanitizedVocab = sanitizeTargetVocabularyWords(context.targetVocabularyWords)
        val vocabSection =
            if (sanitizedVocab.isEmpty()) {
                ""
            } else {
                val words = sanitizedVocab.joinToString(", ")
                "\n- Naturally weave these due review vocabulary words into the MCQs " +
                    "(passages, stems, or options) while keeping 10 balanced questions: $words."
            }

        return """
            Generate one daily IELTS Academic practice quiz with user ceiling ${context.targetBand.label} (band ${context.targetBand.numericValue}).
            Adaptive per-category target bands:
            $bandLines
            - Translation prompt target difficulty: ${context.translationBand.label}.
            Requirements:
            - Exactly 10 multiple-choice questions (A-D) balanced across VOCABULARY, GRAMMAR, PARAPHRASING, and READING.
            - Calibrate each question to its category's adaptive band above.$weakSection$vocabSection
            - Tag each question with a matching `focusArea`:
              * VOCABULARY: ACADEMIC_COLLOCATIONS, CONTEXT_NUANCE, or WORD_FORMATION
              * GRAMMAR: COMPLEX_CLAUSES, TENSE_AND_ASPECT, or AGREEMENT_AND_MODIFIERS
              * PARAPHRASING: SYNONYM_PRECISION, SENTENCE_TRANSFORMATION, or REGISTER_AND_TONE
              * READING: MAIN_IDEA_AND_PURPOSE, INFERENCE_AND_ATTITUDE, or DETAIL_AND_EVIDENCE
            - For READING questions, include a concise academic passage (2-4 sentences) in `passage`. For other categories, set `passage` to null.
            - Each question must have exactly 4 distinct options, `correctOptionIndex` in 0..3, and a concise Traditional Chinese (繁體中文) explanation in `explanationZh` (keep key English words/phrases intact).
            - Include `keyVocabulary` with 3-5 key academic words or phrases per question (`word`, `partOfSpeech`, `meaningZh`, `collocationOrExample`).
            - Include 1 `translationPrompt` in Traditional Chinese (1-2 sentences, IELTS Writing Task 2 style, roughly 25-45 Chinese characters) calibrated to ${context.translationBand.label}, 2-3 English `referenceTranslations`, and 2-3 concise English `keyHints`.
            """.trimIndent()
    }

    fun buildTranslationEvalUserPrompt(
        chinesePrompt: String,
        userTranslation: String,
        referenceTranslations: List<String>,
        targetBand: TargetBand,
    ): String {
        val references = referenceTranslations.joinToString(separator = "\n- ", prefix = "- ")
        return """
            Target Band: ${targetBand.label}
            Chinese prompt:
            $chinesePrompt

            Reference translations:
            $references

            User's English translation:
            $userTranslation
            """.trimIndent()
    }

    fun buildVocabularyLookupUserPrompt(
        words: List<String>,
        targetBand: TargetBand,
    ): String {
        val listText = words.joinToString(separator = "\n- ", prefix = "- ")
        return """
            Target Band: ${targetBand.label}
            Look up each English word or phrase below for a Traditional Chinese IELTS learner:
            $listText
            """.trimIndent()
    }

    fun sanitizeTargetVocabularyWords(words: List<String>): List<String> =
        words
            .asSequence()
            .mapNotNull { VocabularyWordNormalizer.normalize(it) }
            .distinctBy { it.normalizedKey }
            .take(QuizGenerationContext.MAX_TARGET_VOCABULARY_WORDS)
            .map { it.displayWord }
            .toList()

    private fun stringArraySchema(minItems: Int): JsonObject =
        buildJsonObject {
            put("type", "ARRAY")
            put("minItems", minItems)
            put("items", buildJsonObject { put("type", "STRING") })
        }
}
