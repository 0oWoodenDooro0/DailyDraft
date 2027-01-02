package com.dailydraft.app.domain.vocab

import com.dailydraft.app.domain.model.FlashcardRating
import com.dailydraft.app.domain.model.LookupStatus
import com.dailydraft.app.domain.model.MasteryState
import com.dailydraft.app.domain.model.VocabularyCaptureInput
import com.dailydraft.app.domain.model.VocabularyEntry
import com.dailydraft.app.domain.model.VocabularyFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class VocabularyReviewSchedulerTest {
    private val today = LocalDate.of(2027, 1, 2)
    private val todayKey = today.toString()
    private val now = 1_700_000_000_000L

    @Test
    fun goodRatingAdvancesThroughIntervalLadderAndMasteryStates() {
        val start =
            entry(
                word = "mitigate",
                masteryState = MasteryState.UNFAMILIAR,
                intervalDays = 1,
                nextReviewDate = todayKey,
            )

        val step1 = VocabularyReviewScheduler.applyRating(start, FlashcardRating.GOOD, today, now)
        assertEquals(MasteryState.LEARNING, step1.masteryState)
        assertEquals(3, step1.intervalDays)
        assertEquals(today.plusDays(3).toString(), step1.nextReviewDate)
        assertEquals(now, step1.lastReviewedAt)

        val step2 = VocabularyReviewScheduler.applyRating(step1, FlashcardRating.GOOD, today, now + 10)
        assertEquals(MasteryState.LEARNING, step2.masteryState)
        assertEquals(7, step2.intervalDays)
        assertEquals(today.plusDays(7).toString(), step2.nextReviewDate)

        val step3 = VocabularyReviewScheduler.applyRating(step2, FlashcardRating.GOOD, today, now + 20)
        assertEquals(MasteryState.MASTERED, step3.masteryState)
        assertEquals(14, step3.intervalDays)
        assertEquals(today.plusDays(14).toString(), step3.nextReviewDate)

        val step4 = VocabularyReviewScheduler.applyRating(step3, FlashcardRating.GOOD, today, now + 30)
        assertEquals(MasteryState.MASTERED, step4.masteryState)
        assertEquals(30, step4.intervalDays)
        assertEquals(today.plusDays(30).toString(), step4.nextReviewDate)

        val step5 = VocabularyReviewScheduler.applyRating(step4, FlashcardRating.GOOD, today, now + 40)
        assertEquals(MasteryState.MASTERED, step5.masteryState)
        assertEquals(30, step5.intervalDays)
        assertEquals(today.plusDays(30).toString(), step5.nextReviewDate)
    }

    @Test
    fun againRatingAlwaysResetsToUnfamiliarWithOneDayInterval() {
        MasteryState.entries.forEach { state ->
            listOf(-10, 0, 1, 3, 7, 14, 30, 99).forEach { interval ->
                val result =
                    VocabularyReviewScheduler.applyRating(
                        entry = entry("word", masteryState = state, intervalDays = interval),
                        rating = FlashcardRating.AGAIN,
                        today = today,
                        nowMillis = now,
                    )
                assertEquals(MasteryState.UNFAMILIAR, result.masteryState)
                assertEquals(1, result.intervalDays)
                assertEquals(today.plusDays(1).toString(), result.nextReviewDate)
                assertEquals(now, result.lastReviewedAt)
                assertEquals(now, result.updatedAt)
            }
        }
    }

    @Test
    fun hardRatingDemotesMasteredToLearningAndClampsNonMasteredIntervals() {
        val mastered =
            VocabularyReviewScheduler.applyRating(
                entry = entry("resilient", masteryState = MasteryState.MASTERED, intervalDays = 30),
                rating = FlashcardRating.HARD,
                today = today,
                nowMillis = now,
            )
        assertEquals(MasteryState.LEARNING, mastered.masteryState)
        assertEquals(3, mastered.intervalDays)
        assertEquals(today.plusDays(3).toString(), mastered.nextReviewDate)

        val learningSeven =
            VocabularyReviewScheduler.applyRating(
                entry = entry("pragmatic", masteryState = MasteryState.LEARNING, intervalDays = 7),
                rating = FlashcardRating.HARD,
                today = today,
                nowMillis = now,
            )
        assertEquals(MasteryState.LEARNING, learningSeven.masteryState)
        assertEquals(3, learningSeven.intervalDays)
        assertEquals(today.plusDays(3).toString(), learningSeven.nextReviewDate)

        val unfamiliarOne =
            VocabularyReviewScheduler.applyRating(
                entry = entry("opaque", masteryState = MasteryState.UNFAMILIAR, intervalDays = 1),
                rating = FlashcardRating.HARD,
                today = today,
                nowMillis = now,
            )
        assertEquals(MasteryState.UNFAMILIAR, unfamiliarOne.masteryState)
        assertEquals(1, unfamiliarOne.intervalDays)
        assertEquals(today.plusDays(1).toString(), unfamiliarOne.nextReviewDate)
    }

    @Test
    fun clampsInvalidAndNonLadderIntervalsAcrossAllStatesAndRatings() {
        val testIntervals = listOf(Int.MIN_VALUE, -5, 0, 1, 2, 3, 5, 7, 10, 14, 20, 30, 365, Int.MAX_VALUE)
        val ladder = VocabularyReviewScheduler.INTERVAL_LADDER_DAYS.toSet()
        MasteryState.entries.forEach { state ->
            FlashcardRating.entries.forEach { rating ->
                testIntervals.forEach { interval ->
                    val result =
                        VocabularyReviewScheduler.applyRating(
                            entry = entry("clamp", masteryState = state, intervalDays = interval),
                            rating = rating,
                            today = today,
                            nowMillis = now,
                        )
                    assertTrue(
                        "Interval ${result.intervalDays} not in ladder for $state/$interval/$rating",
                        result.intervalDays in ladder,
                    )
                    assertEquals(
                        today.plusDays(result.intervalDays.toLong()).toString(),
                        result.nextReviewDate,
                    )
                }
            }
        }
    }

    @Test
    fun markUnfamiliarCreatesPendingOrReadyNewEntryAndResetsExistingWhilePreservingDefinition() {
        val normalized = VocabularyWordNormalizer.normalize("  Mitigate! ")!!

        val pending =
            VocabularyReviewScheduler.markUnfamiliar(
                existing = null,
                normalized = normalized,
                input =
                    VocabularyCaptureInput(
                        word = "Mitigate",
                        sourceDateKey = "2027-01-01",
                        sourceQuestionIndex = 2,
                    ),
                today = today,
                nowMillis = now,
            )
        assertEquals("mitigate", pending.normalizedWord)
        assertEquals("Mitigate", pending.displayWord)
        assertEquals(LookupStatus.PENDING, pending.lookupStatus)
        assertEquals(MasteryState.UNFAMILIAR, pending.masteryState)
        assertEquals(1, pending.intervalDays)
        assertEquals(todayKey, pending.nextReviewDate)
        assertEquals(1, pending.unfamiliarMarkCount)

        val mastered =
            pending.copy(
                partOfSpeech = "v.",
                meaningZh = "減輕；緩和",
                collocationOrExample = "mitigate the impact",
                lookupStatus = LookupStatus.READY,
                masteryState = MasteryState.MASTERED,
                intervalDays = 30,
                nextReviewDate = today.plusDays(30).toString(),
                contextEncounterCount = 4,
                contextCorrectCount = 3,
                lastReviewedAt = now - 500L,
            )

        val demotedWithoutNewMeaning =
            VocabularyReviewScheduler.markUnfamiliar(
                existing = mastered,
                normalized = VocabularyWordNormalizer.normalize("mitigate")!!,
                input =
                    VocabularyCaptureInput(
                        word = "mitigate",
                        sourceDateKey = "2027-01-02",
                        sourceQuestionIndex = 5,
                        sourceContextSentence = "Policies can mitigate climate risk.",
                    ),
                today = today,
                nowMillis = now + 100L,
            )
        assertEquals(MasteryState.UNFAMILIAR, demotedWithoutNewMeaning.masteryState)
        assertEquals(1, demotedWithoutNewMeaning.intervalDays)
        assertEquals(todayKey, demotedWithoutNewMeaning.nextReviewDate)
        assertEquals(2, demotedWithoutNewMeaning.unfamiliarMarkCount)
        assertEquals("減輕；緩和", demotedWithoutNewMeaning.meaningZh)
        assertEquals("v.", demotedWithoutNewMeaning.partOfSpeech)
        assertEquals("mitigate the impact", demotedWithoutNewMeaning.collocationOrExample)
        assertEquals(LookupStatus.READY, demotedWithoutNewMeaning.lookupStatus)
        assertEquals("2027-01-02", demotedWithoutNewMeaning.sourceDateKey)
        assertEquals(5, demotedWithoutNewMeaning.sourceQuestionIndex)
        assertEquals("Policies can mitigate climate risk.", demotedWithoutNewMeaning.sourceContextSentence)
        assertEquals(4, demotedWithoutNewMeaning.contextEncounterCount)
        assertEquals(3, demotedWithoutNewMeaning.contextCorrectCount)
        assertEquals(now, demotedWithoutNewMeaning.createdAt)
        assertEquals(now + 100L, demotedWithoutNewMeaning.updatedAt)

        val demotedWithNewMeaning =
            VocabularyReviewScheduler.markUnfamiliar(
                existing = pending,
                normalized = normalized,
                input =
                    VocabularyCaptureInput(
                        word = "mitigate",
                        partOfSpeech = "verb",
                        meaningZh = "緩和",
                        collocationOrExample = "mitigate damage",
                    ),
                today = today,
                nowMillis = now + 200L,
            )
        assertEquals("緩和", demotedWithNewMeaning.meaningZh)
        assertEquals("verb", demotedWithNewMeaning.partOfSpeech)
        assertEquals("mitigate damage", demotedWithNewMeaning.collocationOrExample)
        assertEquals(LookupStatus.READY, demotedWithNewMeaning.lookupStatus)
        assertEquals("2027-01-01", demotedWithNewMeaning.sourceDateKey)
        assertEquals(2, demotedWithNewMeaning.sourceQuestionIndex)
    }

    @Test
    fun recordContextEncounterNeverPromotesMasteryOrExtendsReviewDate() {
        val original =
            entry(
                word = "ambiguous",
                masteryState = MasteryState.UNFAMILIAR,
                intervalDays = 1,
                nextReviewDate = todayKey,
                contextEncounterCount = 2,
                contextCorrectCount = 1,
                lastReviewedAt = 500L,
            )

        val afterCorrect =
            VocabularyReviewScheduler.recordContextEncounter(
                entry = original,
                answeredCorrectly = true,
                nowMillis = now,
            )
        assertEquals(3, afterCorrect.contextEncounterCount)
        assertEquals(2, afterCorrect.contextCorrectCount)
        assertEquals(MasteryState.UNFAMILIAR, afterCorrect.masteryState)
        assertEquals(1, afterCorrect.intervalDays)
        assertEquals(todayKey, afterCorrect.nextReviewDate)
        assertEquals(500L, afterCorrect.lastReviewedAt)

        val afterWrong =
            VocabularyReviewScheduler.recordContextEncounter(
                entry = afterCorrect,
                answeredCorrectly = false,
                nowMillis = now + 10L,
            )
        assertEquals(4, afterWrong.contextEncounterCount)
        assertEquals(2, afterWrong.contextCorrectCount)
        assertEquals(MasteryState.UNFAMILIAR, afterWrong.masteryState)
        assertEquals(todayKey, afterWrong.nextReviewDate)
    }

    @Test
    fun selectDueWordsForQuizPrioritizesUnfamiliarThenOldestDateThenMarkCountAndLimits() {
        val entries =
            listOf(
                entry("future-unfamiliar", MasteryState.UNFAMILIAR, nextReviewDate = "2027-01-05", unfamiliarMarks = 9),
                entry("due-mastered", MasteryState.MASTERED, nextReviewDate = "2026-12-01", unfamiliarMarks = 9),
                entry("learn-old", MasteryState.LEARNING, nextReviewDate = "2026-12-20", unfamiliarMarks = 1),
                entry("learn-new", MasteryState.LEARNING, nextReviewDate = "2027-01-02", unfamiliarMarks = 5),
                entry("unfam-old-low", MasteryState.UNFAMILIAR, nextReviewDate = "2026-12-25", unfamiliarMarks = 1),
                entry("unfam-old-high", MasteryState.UNFAMILIAR, nextReviewDate = "2026-12-25", unfamiliarMarks = 4),
                entry("unfam-today", MasteryState.UNFAMILIAR, nextReviewDate = "2027-01-02", unfamiliarMarks = 2),
                entry("unfam-oldest", MasteryState.UNFAMILIAR, nextReviewDate = "2026-12-10", unfamiliarMarks = 1),
            )

        val selected = VocabularyReviewScheduler.selectDueWordsForQuiz(entries, todayKey, limit = 5)
        assertEquals(
            listOf("unfam-oldest", "unfam-old-high", "unfam-old-low", "unfam-today", "learn-old"),
            selected.map { it.normalizedWord },
        )
        assertTrue(VocabularyReviewScheduler.selectDueWordsForQuiz(entries, todayKey, limit = 0).isEmpty())
    }

    @Test
    fun filterAndSearchSupportsAllFiltersAndCaseInsensitiveSubstringMatching() {
        val entries =
            listOf(
                entry(
                    "ubiquitous",
                    masteryState = MasteryState.UNFAMILIAR,
                    lookupStatus = LookupStatus.READY,
                    meaningZh = "無所不在的",
                    nextReviewDate = "2027-01-01",
                ),
                entry(
                    "ephemeral",
                    masteryState = MasteryState.LEARNING,
                    lookupStatus = LookupStatus.PENDING,
                    nextReviewDate = "2027-01-02",
                ),
                entry(
                    "candid",
                    masteryState = MasteryState.MASTERED,
                    lookupStatus = LookupStatus.READY,
                    meaningZh = "坦率的",
                    nextReviewDate = "2027-01-10",
                    context = "She gave a candid assessment.",
                ),
            )

        assertEquals(3, VocabularyReviewScheduler.filterAndSearch(entries, VocabularyFilter.ALL, "", todayKey).size)
        assertEquals(
            listOf("ubiquitous", "ephemeral"),
            VocabularyReviewScheduler
                .filterAndSearch(
                    entries,
                    VocabularyFilter.DUE,
                    "",
                    todayKey,
                ).map { it.normalizedWord },
        )
        assertEquals(
            listOf("ubiquitous"),
            VocabularyReviewScheduler
                .filterAndSearch(
                    entries,
                    VocabularyFilter.UNFAMILIAR,
                    "",
                    todayKey,
                ).map { it.normalizedWord },
        )
        assertEquals(
            listOf("ephemeral"),
            VocabularyReviewScheduler
                .filterAndSearch(
                    entries,
                    VocabularyFilter.LEARNING,
                    "",
                    todayKey,
                ).map { it.normalizedWord },
        )
        assertEquals(
            listOf("candid"),
            VocabularyReviewScheduler
                .filterAndSearch(
                    entries,
                    VocabularyFilter.MASTERED,
                    "",
                    todayKey,
                ).map { it.normalizedWord },
        )
        assertEquals(
            listOf("ephemeral"),
            VocabularyReviewScheduler.filterAndSearch(entries, VocabularyFilter.PENDING_LOOKUP, "", todayKey).map {
                it.normalizedWord
            },
        )
        assertEquals(
            listOf("ubiquitous"),
            VocabularyReviewScheduler
                .filterAndSearch(
                    entries,
                    VocabularyFilter.ALL,
                    "無所",
                    todayKey,
                ).map { it.normalizedWord },
        )
        assertEquals(
            listOf("candid"),
            VocabularyReviewScheduler.filterAndSearch(entries, VocabularyFilter.ALL, "assessment", todayKey).map {
                it.normalizedWord
            },
        )
    }

    private fun entry(
        word: String,
        masteryState: MasteryState = MasteryState.UNFAMILIAR,
        lookupStatus: LookupStatus = LookupStatus.READY,
        meaningZh: String = "",
        intervalDays: Int = 1,
        nextReviewDate: String = todayKey,
        unfamiliarMarks: Int = 1,
        contextEncounterCount: Int = 0,
        contextCorrectCount: Int = 0,
        context: String? = null,
        lastReviewedAt: Long? = null,
    ): VocabularyEntry =
        VocabularyEntry(
            normalizedWord = word.lowercase(),
            displayWord = word,
            meaningZh = meaningZh,
            sourceContextSentence = context,
            masteryState = masteryState,
            lookupStatus = lookupStatus,
            intervalDays = intervalDays,
            nextReviewDate = nextReviewDate,
            unfamiliarMarkCount = unfamiliarMarks,
            contextEncounterCount = contextEncounterCount,
            contextCorrectCount = contextCorrectCount,
            createdAt = 100L,
            updatedAt = 100L,
            lastReviewedAt = lastReviewedAt,
        )
}
