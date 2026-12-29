package com.dailydraft.app.domain.review

import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.GrammarCorrection
import com.dailydraft.app.domain.model.MasteryStage
import com.dailydraft.app.domain.model.Review
import com.dailydraft.app.domain.model.ReviewAiError
import com.dailydraft.app.domain.model.ReviewAiPayload
import com.dailydraft.app.domain.model.ReviewAiResult
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.model.VocabularyItem
import com.dailydraft.app.domain.repository.JournalRepository
import com.dailydraft.app.domain.repository.ReviewRepository
import com.dailydraft.app.domain.text.WordCounter
import com.dailydraft.app.domain.vocab.ExpressionNormalizer
import com.dailydraft.app.domain.vocab.VocabularyUsageDetector
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Explicit-state model check and boundary property verification over DailyDraft's pure
 * domain seams: ReviewCoordinator lifecycle, ReviewResponseParser band-score validation,
 * CorrectionAnchorResolver non-overlap/degraded-log invariants, and VocabularyUsageDetector.
 */
class ReviewLifecyclePropertyTest {
    private enum class BodyKind(
        val text: String,
    ) {
        BLANK("   "),
        V1_NO_VOCAB("Yesterday I walked to the park and read a quiet book."),
        V2_WITH_VOCAB("Today I implemented a new study plan and mitigated distractions."),
    }

    private enum class AiOutcome {
        SUCCESS,
        TRANSIENT_FAILURE,
        PERMANENT_FAILURE,
        HOOK_FAILURE,
    }

    private data class ModelState(
        val bodyKind: BodyKind,
        val status: ReviewStatus,
        val pendingDepth: ReviewDepth?,
        val snapshots: List<BodyKind>,
        val vocabStage: MasteryStage,
        val practiceCount: Int,
        val everScheduled: Boolean,
    )

    @Test
    fun reviewLifecycleExplicitStateModelIsExhaustiveAndSatisfiesAllSixProperties() =
        runTest {
            val maxReviews = 2
            val targetVocab =
                VocabularyItem(
                    id = 10L,
                    expression = "implement",
                    normalizedExpression = ExpressionNormalizer.normalize("implement"),
                    explanation = "Put a plan into effect",
                    exampleSentence = "We implement new rules each week.",
                    stage = MasteryStage.NEW,
                    practiceCount = 0,
                    createdAt = 1L,
                )

            val initial =
                ModelState(
                    bodyKind = BodyKind.BLANK,
                    status = ReviewStatus.DRAFT,
                    pendingDepth = null,
                    snapshots = emptyList(),
                    vocabStage = MasteryStage.NEW,
                    practiceCount = 0,
                    everScheduled = false,
                )

            val visited = LinkedHashMap<ModelState, Int>()
            val queue = ArrayDeque<ModelState>()
            val adjacency = mutableMapOf<Int, MutableList<Int>>()
            val reverseAdj = mutableMapOf<Int, MutableList<Int>>()

            fun register(state: ModelState): Int =
                visited.getOrPut(state) {
                    val id = visited.size
                    queue.addLast(state)
                    adjacency[id] = mutableListOf()
                    reverseAdj[id] = mutableListOf()
                    id
                }

            register(initial)
            var transitionsChecked = 0
            var refusalsChecked = 0

            while (queue.isNotEmpty()) {
                val state = queue.removeFirst()
                val stateId = visited.getValue(state)

                // Invariants checked on every reachable state
                assertTrue(
                    "practiceCount must stay in 0..1 for a single entry, got ${state.practiceCount}",
                    state.practiceCount in 0..1,
                )
                if (state.practiceCount > 0) {
                    assertTrue(
                        "Reused vocab item must never remain NEW",
                        state.vocabStage != MasteryStage.NEW,
                    )
                }
                if (state.status == ReviewStatus.REVIEWED) {
                    assertTrue("REVIEWED state must have >= 1 review snapshot", state.snapshots.isNotEmpty())
                    assertEquals("REVIEWED state must clear pendingDepth", null, state.pendingDepth)
                }

                // Action 1: editDraft (models partial SQL updateDraftBody preserving status & pendingDepth)
                for (nextBody in BodyKind.entries) {
                    if (nextBody == state.bodyKind) continue
                    val next = state.copy(bodyKind = nextBody)
                    assertEquals("Editing draft must preserve review status", state.status, next.status)
                    assertEquals("Editing draft must preserve pendingDepth", state.pendingDepth, next.pendingDepth)
                    assertEquals("Editing draft must preserve immutable snapshots", state.snapshots, next.snapshots)
                    val nextId = register(next)
                    adjacency.getValue(stateId).add(nextId)
                    reverseAdj.getValue(nextId).add(stateId)
                    transitionsChecked++
                }

                // Action 2: manual markMastered
                if (state.vocabStage != MasteryStage.MASTERED) {
                    val next = state.copy(vocabStage = MasteryStage.MASTERED)
                    val nextId = register(next)
                    adjacency.getValue(stateId).add(nextId)
                    reverseAdj.getValue(nextId).add(stateId)
                    transitionsChecked++
                }

                // Action 3: submitReview across depths and outcomes (bounded at maxReviews for finite exhaustive graph)
                for (depth in ReviewDepth.entries) {
                    for (outcome in AiOutcome.entries) {
                        if (
                            (outcome == AiOutcome.SUCCESS || outcome == AiOutcome.HOOK_FAILURE) &&
                            state.snapshots.size >= maxReviews
                        ) {
                            continue
                        }

                        val step = executeSubmitStep(state, targetVocab, depth, outcome, isRetry = false)
                        val isBlank = state.bodyKind == BodyKind.BLANK
                        if (isBlank) {
                            assertTrue(
                                "Blank entry must be Rejected, got ${step.result}",
                                step.result is ReviewSubmissionResult.Rejected,
                            )
                            assertEquals("Refused submitReview must leave state unchanged", state, step.nextState)
                            refusalsChecked++
                        } else {
                            verifySubmissionPostconditions(state, step, depth, outcome)
                            val nextId = register(step.nextState)
                            adjacency.getValue(stateId).add(nextId)
                            reverseAdj.getValue(nextId).add(stateId)
                            transitionsChecked++
                        }
                    }
                }

                // Action 4: retryPending when in PENDING_REVIEW or REVIEW_FAILED
                if (state.status == ReviewStatus.PENDING_REVIEW || state.status == ReviewStatus.REVIEW_FAILED) {
                    val expectedDepth = state.pendingDepth ?: ReviewDepth.STANDARD
                    for (outcome in listOf(
                        AiOutcome.SUCCESS,
                        AiOutcome.TRANSIENT_FAILURE,
                        AiOutcome.PERMANENT_FAILURE,
                    )) {
                        if (outcome == AiOutcome.SUCCESS && state.snapshots.size >= maxReviews) continue
                        val step = executeSubmitStep(state, targetVocab, expectedDepth, outcome, isRetry = true)
                        if (state.bodyKind == BodyKind.BLANK) {
                            assertTrue(step.result is ReviewSubmissionResult.Rejected)
                            assertEquals(state, step.nextState)
                            refusalsChecked++
                        } else {
                            verifySubmissionPostconditions(state, step, expectedDepth, outcome)
                            val nextId = register(step.nextState)
                            adjacency.getValue(stateId).add(nextId)
                            reverseAdj.getValue(nextId).add(stateId)
                            transitionsChecked++
                        }
                    }
                }
            }

            // Liveness: from every reachable PENDING_REVIEW / REVIEW_FAILED state with non-blank body and room for another review,
            // a REVIEWED state is reachable.
            val canReachReviewed = mutableSetOf<Int>()
            val revQueue = ArrayDeque<Int>()
            for ((state, id) in visited) {
                if (state.status == ReviewStatus.REVIEWED) {
                    canReachReviewed.add(id)
                    revQueue.addLast(id)
                }
            }
            while (revQueue.isNotEmpty()) {
                val cur = revQueue.removeFirst()
                for (prev in reverseAdj.getValue(cur)) {
                    if (canReachReviewed.add(prev)) {
                        revQueue.addLast(prev)
                    }
                }
            }
            var livenessStatesChecked = 0
            for ((state, id) in visited) {
                val isPendingOrFailed =
                    state.status == ReviewStatus.PENDING_REVIEW || state.status == ReviewStatus.REVIEW_FAILED
                if (isPendingOrFailed && state.bodyKind != BodyKind.BLANK && state.snapshots.size < maxReviews) {
                    livenessStatesChecked++
                    assertTrue(
                        "Liveness violated: state $state cannot reach REVIEWED",
                        id in canReachReviewed,
                    )
                }
            }

            assertTrue("Expected exhaustive exploration of >20 reachable states", visited.size > 20)
            assertTrue("Expected liveness to check >0 pending/failed states", livenessStatesChecked > 0)
            println(
                "PROPERTY_MODEL_EXHAUSTIVE states=${visited.size} transitions=$transitionsChecked refusals=$refusalsChecked livenessChecked=$livenessStatesChecked",
            )
        }

    @Test
    fun bandScoreParserExhaustivelyValidatesAllBoundaryAndStepValues() {
        val candidates = linkedSetOf<Double>()
        for (i in -20..110) candidates.add(i / 10.0)
        for (i in -4..40) candidates.add(i * 0.25)

        var accepted = 0
        var rejected = 0
        for (value in candidates) {
            val raw =
                """
                {
                  "candidates": [{
                    "content": {
                      "parts": [{
                        "text": "{\"grammarBand\":$value,\"lexicalBand\":7.0,\"corrections\":[],\"vocabularyUpgrades\":[],\"naturalRewrite\":\"Rewritten diary text.\",\"dailyFocus\":\"Check verb tenses.\"}"
                      }]
                    }
                  }]
                }
                """.trimIndent()

            val expectedValid = value in 1.0..9.0 && ((value * 2.0) % 1.0 == 0.0)
            val result = ReviewResponseParser.parse(raw, "gemini-3.5-flash-lite")
            if (expectedValid) {
                assertTrue("Expected band $value to be accepted, got $result", result is ReviewAiResult.Success)
                assertEquals(value, (result as ReviewAiResult.Success).payload.grammarBand, 0.0)
                accepted++
            } else {
                assertTrue("Expected band $value to be rejected, got $result", result is ReviewAiResult.Failure)
                rejected++
            }
        }
        assertEquals("Exactly 17 valid IELTS 0.5-increment bands exist in 1.0..9.0", 17, accepted)
        assertTrue("Expected >100 rejected boundary values", rejected > 100)
    }

    @Test
    fun correctionAnchorResolverPreservesZeroLossAndNonOverlappingSpansExhaustively() {
        val snapshot = "Yesterday I go to park and I go home quickly."
        val palette =
            listOf(
                GrammarCorrection(10, 14, "I go", "I went", "Verb Tense", "Exact verified offset"),
                GrammarCorrection(99, 105, "to park", "to the park", "Articles", "Shifted offset unique match"),
                GrammarCorrection(null, null, "I go", "I went", "Verb Tense", "Ambiguous duplicate without offset"),
                GrammarCorrection(null, null, "nonexistent", "fixed", "Other", "Missing excerpt"),
                GrammarCorrection(null, null, "   ", "fixed", "Other", "Blank excerpt"),
                GrammarCorrection(12, 17, "go to", "went to", "Verb Tense", "Overlaps first span"),
            )

        var casesChecked = 0
        for (a in palette) {
            for (b in palette) {
                val logs = mutableListOf<String>()
                val resolver = CorrectionAnchorResolver(DegradedEventLogger { _, msg -> logs.add(msg) })
                val input = listOf(a, b)
                val resolved = resolver.resolveAll(snapshot, input)

                assertEquals("Zero corrections may be dropped", input.size, resolved.size)

                val anchored = resolved.mapNotNull { it.resolution as? AnchorResolution.Anchored }
                for (item in resolved) {
                    when (val res = item.resolution) {
                        is AnchorResolution.Anchored -> {
                            assertTrue(res.startInclusive in 0 until snapshot.length)
                            assertTrue(res.endExclusive in (res.startInclusive + 1)..snapshot.length)
                            assertEquals(
                                item.correction.originalExcerpt,
                                snapshot.substring(res.startInclusive, res.endExclusive),
                            )
                        }

                        is AnchorResolution.ListOnlyFallback -> {
                            assertTrue(
                                "Degraded fallback must log status=\"DEGRADED\" and cause=${res.cause.name}",
                                logs.any {
                                    it.contains("status=\"DEGRADED\"") &&
                                        it.contains("cause=\"${res.cause.name}\"")
                                },
                            )
                        }
                    }
                }

                // Pairwise non-overlap invariant
                for (i in anchored.indices) {
                    for (j in (i + 1) until anchored.size) {
                        val r1 = anchored[i]
                        val r2 = anchored[j]
                        assertTrue(
                            "Anchored ranges must not overlap: $r1 vs $r2",
                            r1.endExclusive <= r2.startInclusive || r2.endExclusive <= r1.startInclusive,
                        )
                    }
                }
                casesChecked++
            }
        }
        assertEquals(36, casesChecked)
    }

    private data class StepExecution(
        val result: ReviewSubmissionResult,
        val nextState: ModelState,
        val degradedLogs: List<String>,
        val scheduledInStep: Boolean,
    )

    private suspend fun executeSubmitStep(
        state: ModelState,
        targetVocab: VocabularyItem,
        depth: ReviewDepth,
        outcome: AiOutcome,
        isRetry: Boolean,
    ): StepExecution {
        val entryId = 1L
        var entry =
            DiaryEntry(
                id = entryId,
                body = state.bodyKind.text,
                wordCount = WordCounter.count(state.bodyKind.text),
                reviewStatus = state.status,
                pendingReviewDepth = state.pendingDepth,
                createdAt = 100L,
                updatedAt = 100L,
            )
        val reviews =
            state.snapshots
                .mapIndexed { idx, kind ->
                    Review(
                        id = (idx + 1).toLong(),
                        entryId = entryId,
                        reviewedTextSnapshot = kind.text,
                        depth = ReviewDepth.STANDARD,
                        modelId = "gemini-3.5-flash-lite",
                        grammarBand = 6.5,
                        lexicalBand = 6.5,
                        corrections = emptyList(),
                        vocabularyUpgrades = emptyList(),
                        naturalRewrite = "Rewrite",
                        dailyFocus = "Focus",
                        createdAt = 100L + idx,
                    )
                }.toMutableList()

        var vocabItem =
            targetVocab.copy(
                stage = state.vocabStage,
                practiceCount = state.practiceCount,
            )
        val usedEntries = if (state.practiceCount > 0) mutableSetOf(entryId) else mutableSetOf()
        var scheduledInStep = false
        val logs = mutableListOf<String>()

        val journalRepo =
            object : JournalRepository {
                override fun observeEntries(): Flow<List<DiaryEntry>> = MutableStateFlow(listOf(entry))

                override fun observeEntry(entryId: Long): Flow<DiaryEntry?> = MutableStateFlow(entry)

                override suspend fun getEntry(entryId: Long): DiaryEntry? = entry.takeIf { it.id == entryId }

                override suspend fun getEntriesByStatus(status: ReviewStatus): List<DiaryEntry> =
                    listOf(entry).filter { it.reviewStatus == status }

                override suspend fun getTodayLatestDraft(
                    nowMillis: Long,
                    zoneId: ZoneId,
                ): DiaryEntry? = null

                override suspend fun saveDraft(
                    entryId: Long?,
                    body: String,
                    nowMillis: Long,
                ): DiaryEntry? = entry

                override suspend fun createEntry(
                    body: String,
                    nowMillis: Long,
                ): DiaryEntry? = entry

                override suspend fun updateReviewStatus(
                    entryId: Long,
                    status: ReviewStatus,
                    pendingDepth: ReviewDepth?,
                    updatedAt: Long,
                ) {
                    entry =
                        entry.copy(
                            reviewStatus = status,
                            pendingReviewDepth = pendingDepth,
                            updatedAt = updatedAt,
                        )
                }

                override suspend fun deleteEntry(entryId: Long) = Unit
            }

        val reviewRepo =
            object : ReviewRepository {
                override fun observeAllReviews(): Flow<List<Review>> = MutableStateFlow(reviews.toList())

                override fun observeReviewsForEntry(entryId: Long): Flow<List<Review>> =
                    MutableStateFlow(reviews.toList())

                override suspend fun getReviewsForEntry(entryId: Long): List<Review> = reviews.toList()

                override suspend fun getReview(reviewId: Long): Review? = reviews.find { it.id == reviewId }

                override suspend fun getLatestReviewForEntry(entryId: Long): Review? = reviews.lastOrNull()

                override suspend fun saveReview(review: Review): Review {
                    val saved = review.copy(id = (reviews.size + 1).toLong())
                    reviews.add(saved)
                    return saved
                }
            }

        val aiClient =
            object : ReviewAiClient {
                override suspend fun reviewEntry(
                    textSnapshot: String,
                    depth: ReviewDepth,
                ): ReviewAiResult =
                    when (outcome) {
                        AiOutcome.SUCCESS, AiOutcome.HOOK_FAILURE -> {
                            ReviewAiResult.Success(
                                ReviewAiPayload(
                                    modelId = "gemini-3.5-flash-lite",
                                    grammarBand = 6.5,
                                    lexicalBand = 7.0,
                                    corrections = emptyList(),
                                    vocabularyUpgrades = emptyList(),
                                    naturalRewrite = "Natural rewrite.",
                                    dailyFocus = "Watch articles.",
                                ),
                            )
                        }

                        AiOutcome.TRANSIENT_FAILURE -> {
                            ReviewAiResult.Failure(ReviewAiError.Offline)
                        }

                        AiOutcome.PERMANENT_FAILURE -> {
                            ReviewAiResult.Failure(ReviewAiError.InvalidApiKey)
                        }
                    }

                override suspend fun testConnection(
                    apiKey: String,
                    modelId: String,
                ) = error("not used in lifecycle model")
            }

        val hook =
            ReviewSubmittedHook { id, _, snapshotText ->
                if (outcome == AiOutcome.HOOK_FAILURE) {
                    throw IllegalStateException("simulated hook failure")
                }
                val matched = VocabularyUsageDetector.detectUsedItems(snapshotText, listOf(vocabItem))
                if (matched.isNotEmpty() && usedEntries.add(id)) {
                    val nextStage =
                        if (vocabItem.stage == MasteryStage.NEW) {
                            MasteryStage.PRACTICING
                        } else {
                            vocabItem.stage
                        }
                    vocabItem =
                        vocabItem.copy(
                            practiceCount = vocabItem.practiceCount + 1,
                            stage = nextStage,
                        )
                }
            }

        val coordinator =
            ReviewCoordinator(
                journalRepository = journalRepo,
                reviewRepository = reviewRepo,
                reviewAiClient = aiClient,
                pendingReviewScheduler =
                    object : PendingReviewScheduler {
                        override fun schedulePendingReview(entryId: Long) {
                            scheduledInStep = true
                        }
                    },
                reviewSubmittedHook = hook,
                transactionRunner = TransactionRunner.Direct,
                degradedEventLogger = DegradedEventLogger { _, msg -> logs.add(msg) },
                clock = Clock.fixed(Instant.ofEpochMilli(200L), ZoneOffset.UTC),
            )

        val result =
            if (isRetry) {
                coordinator.retryPendingReview(entryId)
            } else {
                coordinator.submitReview(entryId, depth)
            }

        val snapshotKinds =
            reviews.map { rev ->
                BodyKind.entries.first { it.text == rev.reviewedTextSnapshot }
            }
        val nextState =
            ModelState(
                bodyKind = BodyKind.entries.first { it.text == entry.body },
                status = entry.reviewStatus,
                pendingDepth = entry.pendingReviewDepth,
                snapshots = snapshotKinds,
                vocabStage = vocabItem.stage,
                practiceCount = vocabItem.practiceCount,
                everScheduled = state.everScheduled || scheduledInStep,
            )
        return StepExecution(result, nextState, logs, scheduledInStep)
    }

    private fun verifySubmissionPostconditions(
        before: ModelState,
        step: StepExecution,
        depth: ReviewDepth,
        outcome: AiOutcome,
    ) {
        val after = step.nextState
        assertEquals("Submission must never mutate DiaryEntry.body", before.bodyKind, after.bodyKind)
        when (outcome) {
            AiOutcome.SUCCESS, AiOutcome.HOOK_FAILURE -> {
                assertTrue(step.result is ReviewSubmissionResult.Success)
                assertEquals(ReviewStatus.REVIEWED, after.status)
                assertEquals(null, after.pendingDepth)
                assertEquals(before.snapshots + before.bodyKind, after.snapshots)
                assertEquals(false, step.scheduledInStep)
                if (outcome == AiOutcome.HOOK_FAILURE) {
                    assertTrue(
                        "Hook failure must emit status=\"DEGRADED\" log",
                        step.degradedLogs.any { it.contains("status=\"DEGRADED\"") },
                    )
                    assertEquals(before.practiceCount, after.practiceCount)
                    assertEquals(before.vocabStage, after.vocabStage)
                } else {
                    val expectsMatch = before.bodyKind == BodyKind.V2_WITH_VOCAB && before.practiceCount == 0
                    assertEquals(if (expectsMatch) 1 else before.practiceCount, after.practiceCount)
                    val expectedStage =
                        when {
                            before.vocabStage == MasteryStage.MASTERED -> MasteryStage.MASTERED
                            expectsMatch && before.vocabStage == MasteryStage.NEW -> MasteryStage.PRACTICING
                            else -> before.vocabStage
                        }
                    assertEquals(expectedStage, after.vocabStage)
                }
            }

            AiOutcome.TRANSIENT_FAILURE -> {
                assertTrue(step.result is ReviewSubmissionResult.Queued)
                assertEquals(ReviewStatus.PENDING_REVIEW, after.status)
                assertEquals(depth, after.pendingDepth)
                assertEquals(before.snapshots, after.snapshots)
                assertTrue("Transient failure must schedule pending review worker", step.scheduledInStep)
            }

            AiOutcome.PERMANENT_FAILURE -> {
                assertTrue(step.result is ReviewSubmissionResult.Failed)
                assertEquals(ReviewStatus.REVIEW_FAILED, after.status)
                assertEquals(depth, after.pendingDepth)
                assertEquals(before.snapshots, after.snapshots)
                assertEquals(false, step.scheduledInStep)
            }
        }
    }
}
