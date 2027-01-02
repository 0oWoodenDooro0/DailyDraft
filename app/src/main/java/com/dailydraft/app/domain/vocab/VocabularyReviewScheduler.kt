package com.dailydraft.app.domain.vocab

import com.dailydraft.app.domain.model.FlashcardRating
import com.dailydraft.app.domain.model.LookupStatus
import com.dailydraft.app.domain.model.MasteryState
import com.dailydraft.app.domain.model.VocabularyCaptureInput
import com.dailydraft.app.domain.model.VocabularyEntry
import com.dailydraft.app.domain.model.VocabularyFilter
import com.dailydraft.app.domain.model.VocabularySummary
import java.time.LocalDate
import java.util.Locale

object VocabularyReviewScheduler {
    val INTERVAL_LADDER_DAYS: List<Int> = listOf(1, 3, 7, 14, 30)
    const val DEFAULT_QUIZ_WORD_LIMIT: Int = 5
    private const val HARD_MAX_INTERVAL_DAYS: Int = 3
    private const val LEARNING_MAX_INTERVAL_DAYS: Int = 7

    fun sanitizeIntervalDays(intervalDays: Int): Int =
        if (intervalDays <= 1) {
            INTERVAL_LADDER_DAYS.first()
        } else {
            INTERVAL_LADDER_DAYS.lastOrNull { it <= intervalDays } ?: INTERVAL_LADDER_DAYS.first()
        }

    fun applyRating(
        entry: VocabularyEntry,
        rating: FlashcardRating,
        today: LocalDate,
        nowMillis: Long,
    ): VocabularyEntry {
        val currentInterval = sanitizeIntervalDays(entry.intervalDays)
        val (nextMastery, nextInterval) =
            when (rating) {
                FlashcardRating.AGAIN -> {
                    MasteryState.UNFAMILIAR to INTERVAL_LADDER_DAYS.first()
                }

                FlashcardRating.HARD -> {
                    if (entry.masteryState == MasteryState.MASTERED) {
                        MasteryState.LEARNING to HARD_MAX_INTERVAL_DAYS
                    } else {
                        entry.masteryState to currentInterval.coerceIn(1, HARD_MAX_INTERVAL_DAYS)
                    }
                }

                FlashcardRating.GOOD -> {
                    val currentIndex = INTERVAL_LADDER_DAYS.indexOf(currentInterval).coerceAtLeast(0)
                    val nextIndex = (currentIndex + 1).coerceAtMost(INTERVAL_LADDER_DAYS.lastIndex)
                    val advancedInterval = INTERVAL_LADDER_DAYS[nextIndex]
                    masteryForInterval(advancedInterval) to advancedInterval
                }
            }

        return entry.copy(
            masteryState = nextMastery,
            intervalDays = nextInterval,
            nextReviewDate = today.plusDays(nextInterval.toLong()).toString(),
            updatedAt = nowMillis,
            lastReviewedAt = nowMillis,
        )
    }

    fun markUnfamiliar(
        existing: VocabularyEntry?,
        normalized: NormalizedVocabularyWord,
        input: VocabularyCaptureInput,
        today: LocalDate,
        nowMillis: Long,
    ): VocabularyEntry {
        val incomingPos = input.partOfSpeech.trim()
        val incomingMeaning = input.meaningZh.trim()
        val incomingCollocation = input.collocationOrExample.trim()
        val incomingContext = input.sourceContextSentence?.trim()?.takeIf { it.isNotEmpty() }
        val todayKey = today.toString()

        if (existing == null) {
            return VocabularyEntry(
                normalizedWord = normalized.normalizedKey,
                displayWord = normalized.displayWord,
                partOfSpeech = incomingPos,
                meaningZh = incomingMeaning,
                collocationOrExample = incomingCollocation,
                sourceDateKey = input.sourceDateKey?.takeIf { it.isNotBlank() },
                sourceQuestionIndex = input.sourceQuestionIndex,
                sourceContextSentence = incomingContext,
                masteryState = MasteryState.UNFAMILIAR,
                lookupStatus = if (incomingMeaning.isNotEmpty()) LookupStatus.READY else LookupStatus.PENDING,
                intervalDays = INTERVAL_LADDER_DAYS.first(),
                nextReviewDate = todayKey,
                unfamiliarMarkCount = 1,
                contextEncounterCount = 0,
                contextCorrectCount = 0,
                createdAt = nowMillis,
                updatedAt = nowMillis,
                lastReviewedAt = null,
            )
        }

        val hasNewMeaning = incomingMeaning.isNotEmpty()
        return existing.copy(
            partOfSpeech = incomingPos.ifEmpty { existing.partOfSpeech },
            meaningZh = if (hasNewMeaning) incomingMeaning else existing.meaningZh,
            collocationOrExample = incomingCollocation.ifEmpty { existing.collocationOrExample },
            sourceDateKey = input.sourceDateKey?.takeIf { it.isNotBlank() } ?: existing.sourceDateKey,
            sourceQuestionIndex = input.sourceQuestionIndex ?: existing.sourceQuestionIndex,
            sourceContextSentence = incomingContext ?: existing.sourceContextSentence,
            masteryState = MasteryState.UNFAMILIAR,
            lookupStatus = if (hasNewMeaning) LookupStatus.READY else existing.lookupStatus,
            intervalDays = INTERVAL_LADDER_DAYS.first(),
            nextReviewDate = todayKey,
            unfamiliarMarkCount = existing.unfamiliarMarkCount + 1,
            updatedAt = nowMillis,
        )
    }

    fun recordContextEncounter(
        entry: VocabularyEntry,
        answeredCorrectly: Boolean,
        nowMillis: Long,
    ): VocabularyEntry =
        entry.copy(
            contextEncounterCount = entry.contextEncounterCount + 1,
            contextCorrectCount = entry.contextCorrectCount + if (answeredCorrectly) 1 else 0,
            updatedAt = nowMillis,
        )

    fun selectDueWordsForQuiz(
        entries: List<VocabularyEntry>,
        todayDateKey: String,
        limit: Int = DEFAULT_QUIZ_WORD_LIMIT,
    ): List<VocabularyEntry> {
        if (limit <= 0) return emptyList()
        return entries
            .filter { entry ->
                entry.isDue(todayDateKey) && entry.masteryState != MasteryState.MASTERED
            }.sortedWith(duePriorityComparator)
            .take(limit)
    }

    fun selectFlashcardDeck(
        entries: List<VocabularyEntry>,
        todayDateKey: String,
        includePracticeFallback: Boolean = true,
    ): List<VocabularyEntry> {
        val due =
            entries
                .filter { it.isDue(todayDateKey) }
                .sortedWith(duePriorityComparator)
        if (due.isNotEmpty() || !includePracticeFallback) return due
        return entries
            .filter { it.masteryState != MasteryState.MASTERED }
            .sortedWith(duePriorityComparator)
    }

    fun filterAndSearch(
        entries: List<VocabularyEntry>,
        filter: VocabularyFilter,
        query: String,
        todayDateKey: String,
    ): List<VocabularyEntry> {
        val normalizedQuery = query.trim().lowercase(Locale.ROOT)
        return entries.filter { entry ->
            matchesFilter(entry, filter, todayDateKey) && matchesQuery(entry, normalizedQuery)
        }
    }

    fun summarize(
        entries: List<VocabularyEntry>,
        todayDateKey: String,
    ): VocabularySummary {
        var dueCount = 0
        var pendingCount = 0
        var unfamiliarCount = 0
        var learningCount = 0
        var masteredCount = 0
        entries.forEach { entry ->
            if (entry.isDue(todayDateKey)) dueCount++
            if (entry.lookupStatus == LookupStatus.PENDING) pendingCount++
            when (entry.masteryState) {
                MasteryState.UNFAMILIAR -> unfamiliarCount++
                MasteryState.LEARNING -> learningCount++
                MasteryState.MASTERED -> masteredCount++
            }
        }
        return VocabularySummary(
            totalCount = entries.size,
            dueCount = dueCount,
            pendingLookupCount = pendingCount,
            unfamiliarCount = unfamiliarCount,
            learningCount = learningCount,
            masteredCount = masteredCount,
            practiceCandidateCount = unfamiliarCount + learningCount,
        )
    }

    private val duePriorityComparator: Comparator<VocabularyEntry> =
        compareBy<VocabularyEntry>(
            { it.masteryState.ordinal },
            { it.nextReviewDate },
            { -it.unfamiliarMarkCount },
            { it.normalizedWord },
        )

    private fun masteryForInterval(intervalDays: Int): MasteryState =
        when {
            intervalDays <= INTERVAL_LADDER_DAYS.first() -> MasteryState.UNFAMILIAR
            intervalDays <= LEARNING_MAX_INTERVAL_DAYS -> MasteryState.LEARNING
            else -> MasteryState.MASTERED
        }

    private fun matchesFilter(
        entry: VocabularyEntry,
        filter: VocabularyFilter,
        todayDateKey: String,
    ): Boolean =
        when (filter) {
            VocabularyFilter.ALL -> true
            VocabularyFilter.DUE -> entry.isDue(todayDateKey)
            VocabularyFilter.UNFAMILIAR -> entry.masteryState == MasteryState.UNFAMILIAR
            VocabularyFilter.LEARNING -> entry.masteryState == MasteryState.LEARNING
            VocabularyFilter.MASTERED -> entry.masteryState == MasteryState.MASTERED
            VocabularyFilter.PENDING_LOOKUP -> entry.lookupStatus == LookupStatus.PENDING
        }

    private fun matchesQuery(
        entry: VocabularyEntry,
        normalizedQuery: String,
    ): Boolean {
        if (normalizedQuery.isEmpty()) return true
        return entry.normalizedWord.contains(normalizedQuery) ||
            entry.displayWord.lowercase(Locale.ROOT).contains(normalizedQuery) ||
            entry.meaningZh.lowercase(Locale.ROOT).contains(normalizedQuery) ||
            entry.partOfSpeech.lowercase(Locale.ROOT).contains(normalizedQuery) ||
            entry.collocationOrExample.lowercase(Locale.ROOT).contains(normalizedQuery) ||
            entry.sourceContextSentence
                .orEmpty()
                .lowercase(Locale.ROOT)
                .contains(normalizedQuery)
    }
}
