package com.dailydraft.app.domain.quiz

import com.dailydraft.app.domain.model.AdaptiveBand
import com.dailydraft.app.domain.model.CategoryDifficulty
import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.DifficultyDelta
import com.dailydraft.app.domain.model.McqKeyVocabulary
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.model.TranslationEvaluation
import com.dailydraft.app.domain.model.TranslationPrompt
import com.dailydraft.app.domain.model.TranslationVerdict
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveDifficultyCalculatorTest {
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    @Test
    fun initialStatesStartAtTargetBandWithZeroStreakAndHeldDelta() {
        val states = AdaptiveDifficultyCalculator.initialStates(TargetBand.BAND_7_5, updatedAt = 100L)

        assertEquals(QuestionCategory.entries.size, states.size)
        states.forEach { state ->
            assertEquals(AdaptiveBand.BAND_7_5, state.currentBand)
            assertEquals(0, state.consecutiveHighScoreCount)
            assertNull(state.lastScorePercent)
            assertEquals(DifficultyDelta.HELD, state.lastDelta)
            assertEquals(100L, state.updatedAt)
        }
    }

    @Test
    fun exactBoundary59StepsDownAnd60HoldsAnd79HoldsAnd80BuildsStreak() {
        val base = AdaptiveDifficultyCalculator.initialStates(TargetBand.BAND_7_5)

        val after59 =
            AdaptiveDifficultyCalculator.applyQuizCompletion(
                currentStates = base,
                completedQuiz = quizWithCategoryScore(QuestionCategory.GRAMMAR, correct = 59, total = 100),
                targetBand = TargetBand.BAND_7_5,
                updatedAt = 200L,
            )
        val grammar59 = after59.first { it.category == QuestionCategory.GRAMMAR }
        assertEquals(AdaptiveBand.BAND_7_0, grammar59.currentBand)
        assertEquals(DifficultyDelta.STEPPED_DOWN, grammar59.lastDelta)
        assertEquals(59, grammar59.lastScorePercent)
        assertEquals(0, grammar59.consecutiveHighScoreCount)

        // 60% holds and resets streak
        val streakOneState =
            after59.map {
                if (it.category == QuestionCategory.GRAMMAR) it.copy(consecutiveHighScoreCount = 1) else it
            }
        val after60 =
            AdaptiveDifficultyCalculator.applyQuizCompletion(
                currentStates = streakOneState,
                completedQuiz = quizWithCategoryScore(QuestionCategory.GRAMMAR, correct = 60, total = 100),
                targetBand = TargetBand.BAND_7_5,
                updatedAt = 300L,
            )
        val grammar60 = after60.first { it.category == QuestionCategory.GRAMMAR }
        assertEquals(AdaptiveBand.BAND_7_0, grammar60.currentBand)
        assertEquals(DifficultyDelta.HELD, grammar60.lastDelta)
        assertEquals(60, grammar60.lastScorePercent)
        assertEquals(0, grammar60.consecutiveHighScoreCount)

        // 79% holds and resets streak
        val after79 =
            AdaptiveDifficultyCalculator.applyQuizCompletion(
                currentStates = streakOneState,
                completedQuiz = quizWithCategoryScore(QuestionCategory.GRAMMAR, correct = 79, total = 100),
                targetBand = TargetBand.BAND_7_5,
                updatedAt = 400L,
            )
        val grammar79 = after79.first { it.category == QuestionCategory.GRAMMAR }
        assertEquals(AdaptiveBand.BAND_7_0, grammar79.currentBand)
        assertEquals(DifficultyDelta.HELD, grammar79.lastDelta)
        assertEquals(79, grammar79.lastScorePercent)
        assertEquals(0, grammar79.consecutiveHighScoreCount)

        // First 80% holds with streak = 1
        val afterFirst80 =
            AdaptiveDifficultyCalculator.applyQuizCompletion(
                currentStates = after79,
                completedQuiz = quizWithCategoryScore(QuestionCategory.GRAMMAR, correct = 80, total = 100),
                targetBand = TargetBand.BAND_7_5,
                updatedAt = 500L,
            )
        val grammarFirst80 = afterFirst80.first { it.category == QuestionCategory.GRAMMAR }
        assertEquals(AdaptiveBand.BAND_7_0, grammarFirst80.currentBand)
        assertEquals(DifficultyDelta.HELD, grammarFirst80.lastDelta)
        assertEquals(1, grammarFirst80.consecutiveHighScoreCount)

        // Second consecutive 80% steps up +0.5 and resets streak to 0
        val afterSecond80 =
            AdaptiveDifficultyCalculator.applyQuizCompletion(
                currentStates = afterFirst80,
                completedQuiz = quizWithCategoryScore(QuestionCategory.GRAMMAR, correct = 80, total = 100),
                targetBand = TargetBand.BAND_7_5,
                updatedAt = 600L,
            )
        val grammarSecond80 = afterSecond80.first { it.category == QuestionCategory.GRAMMAR }
        assertEquals(AdaptiveBand.BAND_7_5, grammarSecond80.currentBand)
        assertEquals(DifficultyDelta.STEPPED_UP, grammarSecond80.lastDelta)
        assertEquals(0, grammarSecond80.consecutiveHighScoreCount)
    }

    @Test
    fun clampsAtFloor50AndCeilingTargetBand() {
        val atFloor =
            listOf(
                CategoryDifficulty(
                    category = QuestionCategory.VOCABULARY,
                    currentBand = AdaptiveBand.BAND_5_0,
                    consecutiveHighScoreCount = 1,
                ),
            )
        val afterLow =
            AdaptiveDifficultyCalculator.applyQuizCompletion(
                currentStates = atFloor,
                completedQuiz = quizWithCategoryScore(QuestionCategory.VOCABULARY, correct = 0, total = 2),
                targetBand = TargetBand.BAND_7_5,
                updatedAt = 100L,
            )
        val vocabLow = afterLow.first { it.category == QuestionCategory.VOCABULARY }
        assertEquals(AdaptiveBand.BAND_5_0, vocabLow.currentBand)
        assertEquals(DifficultyDelta.HELD, vocabLow.lastDelta)
        assertEquals(0, vocabLow.consecutiveHighScoreCount)

        val atCeiling =
            listOf(
                CategoryDifficulty(
                    category = QuestionCategory.READING,
                    currentBand = AdaptiveBand.BAND_7_5,
                    consecutiveHighScoreCount = 1,
                ),
            )
        val afterHigh =
            AdaptiveDifficultyCalculator.applyQuizCompletion(
                currentStates = atCeiling,
                completedQuiz = quizWithCategoryScore(QuestionCategory.READING, correct = 2, total = 2),
                targetBand = TargetBand.BAND_7_5,
                updatedAt = 200L,
            )
        val readingHigh = afterHigh.first { it.category == QuestionCategory.READING }
        assertEquals(AdaptiveBand.BAND_7_5, readingHigh.currentBand)
        assertEquals(DifficultyDelta.HELD, readingHigh.lastDelta)
        assertEquals(0, readingHigh.consecutiveHighScoreCount)
    }

    @Test
    fun unfamiliarMarkLockBlocksVocabularyStepUpButAllowsStepDown() {
        val initial =
            AdaptiveDifficultyCalculator.initialStates(TargetBand.BAND_7_5).map {
                if (it.category == QuestionCategory.VOCABULARY) {
                    it.copy(currentBand = AdaptiveBand.BAND_6_0, consecutiveHighScoreCount = 1)
                } else {
                    it
                }
            }

        val lockedHighQuiz =
            quizWithCategoryScore(
                category = QuestionCategory.VOCABULARY,
                correct = 3,
                total = 3,
                unfamiliarWords = listOf("ubiquitous"),
            )
        val afterLockedHigh =
            AdaptiveDifficultyCalculator.applyQuizCompletion(
                currentStates = initial,
                completedQuiz = lockedHighQuiz,
                targetBand = TargetBand.BAND_7_5,
                updatedAt = 100L,
            )
        val vocabLocked = afterLockedHigh.first { it.category == QuestionCategory.VOCABULARY }
        assertEquals(AdaptiveBand.BAND_6_0, vocabLocked.currentBand)
        assertEquals(DifficultyDelta.HELD, vocabLocked.lastDelta)
        assertEquals(0, vocabLocked.consecutiveHighScoreCount)
        assertEquals(100, vocabLocked.lastScorePercent)

        val lockedLowQuiz =
            quizWithCategoryScore(
                category = QuestionCategory.VOCABULARY,
                correct = 1,
                total = 3,
                unfamiliarWords = listOf("ephemeral"),
            )
        val afterLockedLow =
            AdaptiveDifficultyCalculator.applyQuizCompletion(
                currentStates = initial,
                completedQuiz = lockedLowQuiz,
                targetBand = TargetBand.BAND_7_5,
                updatedAt = 200L,
            )
        val vocabLow = afterLockedLow.first { it.category == QuestionCategory.VOCABULARY }
        assertEquals(AdaptiveBand.BAND_5_5, vocabLow.currentBand)
        assertEquals(DifficultyDelta.STEPPED_DOWN, vocabLow.lastDelta)
        assertEquals(0, vocabLow.consecutiveHighScoreCount)

        // Unfamiliar marks on non-VOCABULARY questions do not block VOCABULARY step-up.
        val grammarMarkedQuiz =
            DailyQuiz(
                dateKey = "2027-01-05",
                targetBand = TargetBand.BAND_7_5,
                questions =
                    listOf(
                        mcq(0, QuestionCategory.VOCABULARY, isCorrect = true),
                        mcq(1, QuestionCategory.VOCABULARY, isCorrect = true),
                        mcq(2, QuestionCategory.GRAMMAR, isCorrect = true, unfamiliarWords = listOf("notwithstanding")),
                    ),
                translationPrompt = TranslationPrompt("題目", listOf("Ref.")),
                generationModelId = "gemini-3-flash-preview",
                createdAt = 1L,
                completedAt = 2L,
            )
        val afterGrammarMarked =
            AdaptiveDifficultyCalculator.applyQuizCompletion(
                currentStates = initial,
                completedQuiz = grammarMarkedQuiz,
                targetBand = TargetBand.BAND_7_5,
                updatedAt = 300L,
            )
        assertEquals(
            AdaptiveBand.BAND_6_5,
            afterGrammarMarked.first { it.category == QuestionCategory.VOCABULARY }.currentBand,
        )
    }

    @Test
    fun zeroQuestionCategoryAndIncompleteQuizAreNoOps() {
        val custom =
            AdaptiveDifficultyCalculator.initialStates(TargetBand.BAND_7_5, updatedAt = 50L).map {
                if (it.category == QuestionCategory.PARAPHRASING) {
                    it.copy(
                        currentBand = AdaptiveBand.BAND_6_0,
                        consecutiveHighScoreCount = 1,
                        lastScorePercent = 100,
                        lastDelta = DifficultyDelta.HELD,
                        updatedAt = 99L,
                    )
                } else {
                    it
                }
            }

        val onlyGrammarQuiz = quizWithCategoryScore(QuestionCategory.GRAMMAR, correct = 0, total = 2)
        val afterPartial =
            AdaptiveDifficultyCalculator.applyQuizCompletion(
                currentStates = custom,
                completedQuiz = onlyGrammarQuiz,
                targetBand = TargetBand.BAND_7_5,
                updatedAt = 500L,
            )
        val paraphrasing = afterPartial.first { it.category == QuestionCategory.PARAPHRASING }
        assertEquals(AdaptiveBand.BAND_6_0, paraphrasing.currentBand)
        assertEquals(1, paraphrasing.consecutiveHighScoreCount)
        assertEquals(100, paraphrasing.lastScorePercent)
        assertEquals(99L, paraphrasing.updatedAt)

        val incomplete = onlyGrammarQuiz.copy(completedAt = null)
        assertEquals(
            custom,
            AdaptiveDifficultyCalculator.applyQuizCompletion(
                currentStates = custom,
                completedQuiz = incomplete,
                targetBand = TargetBand.BAND_7_5,
                updatedAt = 600L,
            ),
        )
    }

    @Test
    fun replayHistoryProcessesCompletedQuizzesChronologicallyAndIgnoresIncomplete() {
        val day3 = quizWithCategoryScore(QuestionCategory.VOCABULARY, 3, 3, dateKey = "2027-01-03", completedAt = 30L)
        val day1 = quizWithCategoryScore(QuestionCategory.VOCABULARY, 1, 3, dateKey = "2027-01-01", completedAt = 10L)
        val day2 = quizWithCategoryScore(QuestionCategory.VOCABULARY, 3, 3, dateKey = "2027-01-02", completedAt = 20L)
        val incomplete =
            quizWithCategoryScore(QuestionCategory.VOCABULARY, 0, 3, dateKey = "2027-01-04", completedAt = null)

        // Feed out of order.
        val replayed =
            AdaptiveDifficultyCalculator.replayHistory(
                allQuizzes = listOf(day3, incomplete, day1, day2),
                targetBand = TargetBand.BAND_7_5,
                updatedAt = 0L,
            )
        val vocab = replayed.first { it.category == QuestionCategory.VOCABULARY }
        // 7.5 -> day1 (33%) 7.0 -> day2 (100%, streak 1) 7.0 -> day3 (100%, streak 2) 7.5
        assertEquals(AdaptiveBand.BAND_7_5, vocab.currentBand)
        assertEquals(DifficultyDelta.STEPPED_UP, vocab.lastDelta)
        assertEquals(0, vocab.consecutiveHighScoreCount)
        assertEquals(30L, vocab.updatedAt)
    }

    @Test
    fun loweringTargetBandClampsOnlyAboveCeilingAndRaisingPreservesProgress() {
        val current =
            listOf(
                CategoryDifficulty(QuestionCategory.VOCABULARY, AdaptiveBand.BAND_5_5, consecutiveHighScoreCount = 1),
                CategoryDifficulty(QuestionCategory.GRAMMAR, AdaptiveBand.BAND_7_5, consecutiveHighScoreCount = 1),
                CategoryDifficulty(QuestionCategory.PARAPHRASING, AdaptiveBand.BAND_7_0, consecutiveHighScoreCount = 0),
                CategoryDifficulty(QuestionCategory.READING, AdaptiveBand.BAND_8_0, consecutiveHighScoreCount = 1),
            )

        val lowered = AdaptiveDifficultyCalculator.clampToTargetBand(current, TargetBand.BAND_6_5, updatedAt = 900L)
        assertEquals(AdaptiveBand.BAND_5_5, lowered.first { it.category == QuestionCategory.VOCABULARY }.currentBand)
        assertEquals(1, lowered.first { it.category == QuestionCategory.VOCABULARY }.consecutiveHighScoreCount)
        assertEquals(AdaptiveBand.BAND_6_5, lowered.first { it.category == QuestionCategory.GRAMMAR }.currentBand)
        assertEquals(0, lowered.first { it.category == QuestionCategory.GRAMMAR }.consecutiveHighScoreCount)
        assertEquals(AdaptiveBand.BAND_6_5, lowered.first { it.category == QuestionCategory.PARAPHRASING }.currentBand)
        assertEquals(AdaptiveBand.BAND_6_5, lowered.first { it.category == QuestionCategory.READING }.currentBand)

        val raised = AdaptiveDifficultyCalculator.clampToTargetBand(lowered, TargetBand.BAND_8_0, updatedAt = 1_000L)
        assertEquals(AdaptiveBand.BAND_5_5, raised.first { it.category == QuestionCategory.VOCABULARY }.currentBand)
        assertEquals(AdaptiveBand.BAND_6_5, raised.first { it.category == QuestionCategory.GRAMMAR }.currentBand)
        assertEquals(AdaptiveBand.BAND_6_5, raised.first { it.category == QuestionCategory.PARAPHRASING }.currentBand)
        assertEquals(AdaptiveBand.BAND_6_5, raised.first { it.category == QuestionCategory.READING }.currentBand)

        val reset = AdaptiveDifficultyCalculator.resetToTargetBand(TargetBand.BAND_8_0, updatedAt = 1_100L)
        assertTrue(reset.all { it.currentBand == AdaptiveBand.BAND_8_0 && it.consecutiveHighScoreCount == 0 })
    }

    @Test
    fun deriveTranslationBandUsesFourCategoryMeanAndLatestEvaluatedVerdict() {
        val states =
            listOf(
                CategoryDifficulty(QuestionCategory.VOCABULARY, AdaptiveBand.BAND_6_0),
                CategoryDifficulty(QuestionCategory.GRAMMAR, AdaptiveBand.BAND_7_0),
                CategoryDifficulty(QuestionCategory.PARAPHRASING, AdaptiveBand.BAND_7_0),
                CategoryDifficulty(QuestionCategory.READING, AdaptiveBand.BAND_8_0),
            )
        // Mean = 7.0
        assertEquals(
            AdaptiveBand.BAND_7_0,
            AdaptiveDifficultyCalculator.deriveTranslationBand(states, TranslationVerdict.PASS, TargetBand.BAND_8_0),
        )
        assertEquals(
            AdaptiveBand.BAND_7_0,
            AdaptiveDifficultyCalculator.deriveTranslationBand(states, TranslationVerdict.CLOSE, TargetBand.BAND_8_0),
        )
        assertEquals(
            AdaptiveBand.BAND_6_5,
            AdaptiveDifficultyCalculator.deriveTranslationBand(
                states,
                TranslationVerdict.NEEDS_WORK,
                TargetBand.BAND_8_0,
            ),
        )
        // Clamped to TargetBand ceiling
        assertEquals(
            AdaptiveBand.BAND_6_5,
            AdaptiveDifficultyCalculator.deriveTranslationBand(states, null, TargetBand.BAND_6_5),
        )

        val evaluatedOld =
            quizWithTranslation("2027-01-01", verdict = TranslationVerdict.NEEDS_WORK, selfChecked = false)
        val selfCheckedNew = quizWithTranslation("2027-01-02", verdict = null, selfChecked = true)
        assertEquals(
            TranslationVerdict.NEEDS_WORK,
            AdaptiveDifficultyCalculator.latestEvaluatedTranslationVerdict(listOf(selfCheckedNew, evaluatedOld)),
        )
    }

    @Test
    fun adaptiveBandNearestAndExactRejectInvalidValues() {
        assertNull(AdaptiveBand.fromNumericOrNull(6.25))
        assertNull(AdaptiveBand.fromNumericOrNull(Double.NaN))
        assertNull(AdaptiveBand.fromNumericOrNull(Double.POSITIVE_INFINITY))
        assertEquals(AdaptiveBand.BAND_7_0, AdaptiveBand.fromNumericOrNull(7.0))
        assertEquals(AdaptiveBand.BAND_5_0, AdaptiveBand.nearestHalfBand(3.0, AdaptiveBand.BAND_8_0))
        assertEquals(AdaptiveBand.BAND_6_5, AdaptiveBand.nearestHalfBand(7.8, AdaptiveBand.BAND_6_5))
    }

    @Test
    fun legacyQuizJsonDeserializesWithDefaultAdaptiveAndVocabularyFields() {
        val legacyQuestionJson =
            """
            {
              "index": 0,
              "category": "VOCABULARY",
              "stem": "Choose the word.",
              "options": ["a", "b", "c", "d"],
              "correctOptionIndex": 1,
              "explanationZh": "解析"
            }
            """.trimIndent()
        val decodedQuestion = json.decodeFromString<McqQuestion>(legacyQuestionJson)
        assertTrue(decodedQuestion.keyVocabulary.isEmpty())
        assertTrue(decodedQuestion.unfamiliarWords.isEmpty())

        val enrichedQuestion =
            decodedQuestion.copy(
                keyVocabulary =
                    listOf(
                        McqKeyVocabulary(
                            word = "ubiquitous",
                            partOfSpeech = "adj.",
                            meaningZh = "無處不在的",
                            collocationOrExample = "ubiquitous technology",
                        ),
                    ),
                unfamiliarWords = listOf("ubiquitous"),
            )
        val roundTripped = json.decodeFromString<McqQuestion>(json.encodeToString(enrichedQuestion))
        assertEquals(enrichedQuestion, roundTripped)

        val legacyQuizJson =
            """
            {
              "dateKey": "2027-01-01",
              "targetBand": "BAND_7_5",
              "questions": [$legacyQuestionJson],
              "translationPrompt": {"chinesePrompt": "題目", "referenceTranslations": ["Ref."]},
              "generationModelId": "gemini-3-flash-preview",
              "createdAt": 100
            }
            """.trimIndent()
        val decodedQuiz = json.decodeFromString<DailyQuiz>(legacyQuizJson)
        assertTrue(decodedQuiz.categoryBands.isEmpty())
        assertTrue(decodedQuiz.targetVocabularyWords.isEmpty())
    }

    @Test
    fun revertVocabularyStepUpIfEligibleRevertsOnlyEligibleSteppedUpVocabularyState() {
        val steppedUp =
            QuestionCategory.entries.map { category ->
                CategoryDifficulty(
                    category = category,
                    currentBand =
                        if (category ==
                            QuestionCategory.VOCABULARY
                        ) {
                            AdaptiveBand.BAND_7_0
                        } else {
                            AdaptiveBand.BAND_7_5
                        },
                    consecutiveHighScoreCount = if (category == QuestionCategory.VOCABULARY) 0 else 1,
                    lastScorePercent = 100,
                    lastDelta = DifficultyDelta.STEPPED_UP,
                    updatedAt = 1_000L,
                )
            }

        val reverted =
            AdaptiveDifficultyCalculator.revertVocabularyStepUpIfEligible(
                currentStates = steppedUp,
                completedAtMillis = 1_000L,
                updatedAt = 1_050L,
            )!!
        val vocab = reverted.first { it.category == QuestionCategory.VOCABULARY }
        assertEquals(AdaptiveBand.BAND_6_5, vocab.currentBand)
        assertEquals(DifficultyDelta.HELD, vocab.lastDelta)
        assertEquals(0, vocab.consecutiveHighScoreCount)
        assertEquals(1_050L, vocab.updatedAt)
        val grammar = reverted.first { it.category == QuestionCategory.GRAMMAR }
        assertEquals(AdaptiveBand.BAND_7_5, grammar.currentBand)
        assertEquals(DifficultyDelta.STEPPED_UP, grammar.lastDelta)

        // Not eligible when already HELD (e.g., manual reset or already reverted)
        assertNull(
            AdaptiveDifficultyCalculator.revertVocabularyStepUpIfEligible(
                currentStates = reverted,
                completedAtMillis = 1_000L,
                updatedAt = 1_100L,
            ),
        )
        // Not eligible when updatedAt is older than completedAtMillis
        assertNull(
            AdaptiveDifficultyCalculator.revertVocabularyStepUpIfEligible(
                currentStates = steppedUp,
                completedAtMillis = 2_000L,
                updatedAt = 2_050L,
            ),
        )
        // Not eligible when already at floor 5.0
        val atFloor =
            steppedUp.map {
                if (it.category == QuestionCategory.VOCABULARY) it.copy(currentBand = AdaptiveBand.BAND_5_0) else it
            }
        assertNull(
            AdaptiveDifficultyCalculator.revertVocabularyStepUpIfEligible(
                currentStates = atFloor,
                completedAtMillis = 1_000L,
                updatedAt = 1_050L,
            ),
        )
        // Clears 1-quiz high-score streak when HELD after same-quiz completion
        val heldWithStreak =
            AdaptiveDifficultyCalculator.initialStates(TargetBand.BAND_7_5, updatedAt = 500L).map {
                if (it.category == QuestionCategory.VOCABULARY) {
                    it.copy(
                        currentBand = AdaptiveBand.BAND_6_5,
                        consecutiveHighScoreCount = 1,
                        lastScorePercent = 100,
                        lastDelta = DifficultyDelta.HELD,
                        updatedAt = 1_000L,
                    )
                } else {
                    it
                }
            }
        val clearedStreak =
            AdaptiveDifficultyCalculator.revertVocabularyStepUpIfEligible(
                currentStates = heldWithStreak,
                completedAtMillis = 1_000L,
                updatedAt = 1_050L,
            )
        assertNotNull(clearedStreak)
        val vocabCleared = clearedStreak!!.first { it.category == QuestionCategory.VOCABULARY }
        assertEquals(AdaptiveBand.BAND_6_5, vocabCleared.currentBand)
        assertEquals(DifficultyDelta.HELD, vocabCleared.lastDelta)
        assertEquals(0, vocabCleared.consecutiveHighScoreCount)
        // Idempotent once streak is already 0
        assertNull(
            AdaptiveDifficultyCalculator.revertVocabularyStepUpIfEligible(
                currentStates = clearedStreak,
                completedAtMillis = 1_000L,
                updatedAt = 1_100L,
            ),
        )
    }

    private fun quizWithCategoryScore(
        category: QuestionCategory,
        correct: Int,
        total: Int,
        dateKey: String = "2027-01-02",
        completedAt: Long? = 1_000L,
        unfamiliarWords: List<String> = emptyList(),
    ): DailyQuiz =
        DailyQuiz(
            dateKey = dateKey,
            targetBand = TargetBand.BAND_7_5,
            questions =
                (0 until total).map { index ->
                    mcq(
                        index = index,
                        category = category,
                        isCorrect = index < correct,
                        unfamiliarWords = if (index == 0) unfamiliarWords else emptyList(),
                    )
                },
            translationPrompt = TranslationPrompt("題目", listOf("Ref.")),
            selfChecked = completedAt != null,
            generationModelId = "gemini-3-flash-preview",
            createdAt = 500L,
            completedAt = completedAt,
        )

    private fun quizWithTranslation(
        dateKey: String,
        verdict: TranslationVerdict?,
        selfChecked: Boolean,
    ): DailyQuiz =
        DailyQuiz(
            dateKey = dateKey,
            targetBand = TargetBand.BAND_7_5,
            questions = listOf(mcq(0, QuestionCategory.VOCABULARY, isCorrect = true)),
            translationPrompt = TranslationPrompt("題目", listOf("Ref.")),
            translationEvaluation =
                verdict?.let {
                    TranslationEvaluation(
                        verdict = it,
                        feedbackZh = "回饋",
                        tipsZh = emptyList(),
                        referenceTranslations = listOf("Ref."),
                        evaluatedAt = 100L,
                        modelId = "gemini-3.5-flash-lite",
                    )
                },
            selfChecked = selfChecked,
            generationModelId = "gemini-3-flash-preview",
            createdAt = 10L,
            completedAt = 20L,
        )

    private fun mcq(
        index: Int,
        category: QuestionCategory,
        isCorrect: Boolean,
        unfamiliarWords: List<String> = emptyList(),
    ): McqQuestion =
        McqQuestion(
            index = index,
            category = category,
            stem = "Stem $index",
            options = listOf("A", "B", "C", "D"),
            correctOptionIndex = 0,
            explanationZh = "解析",
            selectedOptionIndex = if (isCorrect) 0 else 1,
            unfamiliarWords = unfamiliarWords,
        )
}
