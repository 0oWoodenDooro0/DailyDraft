package com.dailydraft.app.domain.digest

import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.GrammarCorrection
import com.dailydraft.app.domain.model.Review
import com.dailydraft.app.domain.model.ReviewAiError
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.repository.JournalRepository
import com.dailydraft.app.domain.repository.ReviewRepository
import com.dailydraft.app.domain.repository.WeeklyDigestRepository
import com.dailydraft.app.domain.review.DegradedEventLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

class WeeklyDigestCoordinatorTest {
    private val zoneId = ZoneId.of("Asia/Taipei")
    private val today = LocalDate.of(2026, 12, 29)
    private val nowInstant = today.atTime(20, 0).atZone(zoneId).toInstant()
    private val clock = Clock.fixed(nowInstant, zoneId)
    private val windowStartMillis =
        today
            .minusDays(6)
            .atStartOfDay(zoneId)
            .toInstant()
            .toEpochMilli()
    private val windowEndMillis = nowInstant.toEpochMilli()

    @Test
    fun emptyWindowShortCircuitsWithoutCallingAiOrPersisting() =
        runTest {
            val journalRepo = FakeJournalRepository()
            val reviewRepo = FakeReviewRepository()
            val digestRepo = FakeWeeklyDigestRepository()
            val aiClient = FakeDigestAiClient()
            val logger = RecordingDegradedLogger()

            // Entry outside rolling 7-day window (1 ms before start).
            journalRepo.entries.value = listOf(entry(id = 1L, createdAt = windowStartMillis - 1L))
            reviewRepo.reviews.value =
                listOf(
                    review(
                        id = 10L,
                        entryId = 1L,
                        createdAt = windowStartMillis + 1_000L,
                        corrections = listOf(correction("a", "b", "Articles")),
                    ),
                )

            val coordinator =
                WeeklyDigestCoordinator(
                    journalRepository = journalRepo,
                    reviewRepository = reviewRepo,
                    weeklyDigestRepository = digestRepo,
                    digestAiClient = aiClient,
                    degradedEventLogger = logger,
                    clock = clock,
                    zoneId = zoneId,
                )

            val result = coordinator.generateWeeklyDigest()

            assertEquals(DigestGenerationResult.EmptyWindow, result)
            assertEquals(0, aiClient.callCount)
            assertTrue(digestRepo.digests.value.isEmpty())
            assertTrue(logger.events.isEmpty())
        }

    @Test
    fun selectsWindowBoundaryAndOnlyLatestReviewPerEntryPerAdr0002() =
        runTest {
            val journalRepo = FakeJournalRepository()
            val reviewRepo = FakeReviewRepository()
            val digestRepo = FakeWeeklyDigestRepository()
            val aiClient =
                FakeDigestAiClient(
                    nextResult =
                        DigestAiResult.Success(
                            DigestAiPayload(
                                modelId = "gemini-3.5-flash-lite",
                                patterns =
                                    listOf(
                                        MistakePattern(
                                            title = "Articles",
                                            category = "Articles",
                                            occurrenceCount = 2,
                                            summary = "Watch articles.",
                                            examples = listOf("buy book -> buy a book"),
                                            practiceSentences = emptyList(),
                                        ),
                                    ),
                            ),
                        ),
                )
            val logger = RecordingDegradedLogger()

            journalRepo.entries.value =
                listOf(
                    entry(id = 1L, createdAt = windowStartMillis - 1L), // Outside window
                    entry(id = 2L, createdAt = windowStartMillis), // Exactly on start boundary (included)
                    entry(id = 3L, createdAt = windowEndMillis), // Exactly on end boundary (included)
                )
            reviewRepo.reviews.value =
                listOf(
                    // Entry 1: excluded
                    review(
                        id = 10L,
                        entryId = 1L,
                        createdAt = windowStartMillis,
                        corrections = listOf(correction("old-window", "fix", "OldWindow")),
                    ),
                    // Entry 2: older review (ignored) + newer review (selected)
                    review(
                        id = 20L,
                        entryId = 2L,
                        createdAt = windowStartMillis + 100L,
                        corrections = listOf(correction("superseded", "fix", "Superseded")),
                    ),
                    review(
                        id = 21L,
                        entryId = 2L,
                        createdAt = windowStartMillis + 200L,
                        corrections = listOf(correction("latest-2", "fix", "Articles")),
                    ),
                    // Entry 3: tie on createdAt -> higher id wins
                    review(
                        id = 30L,
                        entryId = 3L,
                        createdAt = windowEndMillis,
                        corrections = listOf(correction("tie-old", "fix", "TieOld")),
                    ),
                    review(
                        id = 31L,
                        entryId = 3L,
                        createdAt = windowEndMillis,
                        corrections = listOf(correction("tie-new", "fix", "Verb Tense")),
                    ),
                )

            val coordinator =
                WeeklyDigestCoordinator(
                    journalRepository = journalRepo,
                    reviewRepository = reviewRepo,
                    weeklyDigestRepository = digestRepo,
                    digestAiClient = aiClient,
                    degradedEventLogger = logger,
                    clock = clock,
                    zoneId = zoneId,
                )

            val result = coordinator.generateWeeklyDigest()

            assertTrue(result is DigestGenerationResult.Generated)
            val saved = (result as DigestGenerationResult.Generated).digest
            assertTrue(saved.isAiGenerated)
            assertEquals("gemini-3.5-flash-lite", saved.modelId)
            assertEquals(2, saved.sourceEntryCount)
            assertEquals(2, saved.sourceCorrectionCount)
            assertEquals(windowStartMillis, saved.windowStartMillis)
            assertEquals(windowEndMillis, saved.windowEndMillis)
            assertEquals(
                listOf("latest-2", "tie-new"),
                aiClient.lastCorrections.map { it.originalExcerpt },
            )
            assertEquals(listOf(saved), digestRepo.digests.value)
            assertTrue(logger.events.isEmpty())
        }

    @Test
    fun fallsBackLocallyLogsDegradedAndPersistsOnAllErrorTypesWithoutExposingKey() =
        runTest {
            val secretKey = "AIzaSyDoNotLogThis999"
            val errors =
                listOf(
                    ReviewAiError.MissingApiKey,
                    ReviewAiError.Offline,
                    ReviewAiError.NetworkTimeout,
                    ReviewAiError.QuotaExceeded,
                    ReviewAiError.ServiceUnavailable,
                    ReviewAiError.InvalidModel("bad-model"),
                    ReviewAiError.InvalidApiKey,
                    ReviewAiError.MalformedResponse("bad json"),
                    ReviewAiError.UnknownError(httpCode = 500, detail = "Server error", transient = true),
                )

            errors.forEach { error ->
                val journalRepo =
                    FakeJournalRepository().apply {
                        entries.value = listOf(entry(id = 1L, createdAt = windowStartMillis + 500L))
                    }
                val reviewRepo =
                    FakeReviewRepository().apply {
                        reviews.value =
                            listOf(
                                review(
                                    id = 1L,
                                    entryId = 1L,
                                    createdAt = windowStartMillis + 600L,
                                    corrections =
                                        listOf(
                                            correction("I go", "I went", "Verb Tense"),
                                            correction("buy book", "buy a book", "Articles"),
                                        ),
                                ),
                            )
                    }
                val digestRepo = FakeWeeklyDigestRepository()
                val aiClient = FakeDigestAiClient(nextResult = DigestAiResult.Failure(error))
                val logger = RecordingDegradedLogger()

                val coordinator =
                    WeeklyDigestCoordinator(
                        journalRepository = journalRepo,
                        reviewRepository = reviewRepo,
                        weeklyDigestRepository = digestRepo,
                        digestAiClient = aiClient,
                        degradedEventLogger = logger,
                        clock = clock,
                        zoneId = zoneId,
                    )

                val result = coordinator.generateWeeklyDigest()

                assertTrue("Expected degraded fallback for $error", result is DigestGenerationResult.DegradedFallback)
                val fallback = (result as DigestGenerationResult.DegradedFallback)
                assertEquals(error, fallback.error)
                assertFalse(fallback.digest.isAiGenerated)
                assertNull(fallback.digest.modelId)
                assertEquals(2, fallback.digest.sourceCorrectionCount)
                assertTrue(fallback.digest.patterns.all { it.practiceSentences.isEmpty() })
                assertEquals(listOf(fallback.digest), digestRepo.digests.value)
                assertEquals(1, logger.events.size)
                val (_, message) = logger.events.first()
                assertTrue("Expected status=DEGRADED in log: $message", message.contains("status=DEGRADED"))
                assertFalse("API key must never appear in log", message.contains(secretKey))
            }
        }

    @Test(expected = CancellationException::class)
    fun rethrowsCancellationExceptionWithoutFallbackOrLogging() =
        runTest {
            val journalRepo =
                FakeJournalRepository().apply {
                    entries.value = listOf(entry(id = 1L, createdAt = windowStartMillis + 100L))
                }
            val reviewRepo =
                FakeReviewRepository().apply {
                    reviews.value =
                        listOf(
                            review(
                                id = 1L,
                                entryId = 1L,
                                createdAt = windowStartMillis + 200L,
                                corrections = listOf(correction("a", "b", "Articles")),
                            ),
                        )
                }
            val digestRepo = FakeWeeklyDigestRepository()
            val aiClient = FakeDigestAiClient(throwable = CancellationException("cancelled"))
            val logger = RecordingDegradedLogger()

            val coordinator =
                WeeklyDigestCoordinator(
                    journalRepository = journalRepo,
                    reviewRepository = reviewRepo,
                    weeklyDigestRepository = digestRepo,
                    digestAiClient = aiClient,
                    degradedEventLogger = logger,
                    clock = clock,
                    zoneId = zoneId,
                )

            coordinator.generateWeeklyDigest()
        }

    @Test
    fun unexpectedExceptionFallsBackAndLogsSimpleNameWithoutMessage() =
        runTest {
            val journalRepo =
                FakeJournalRepository().apply {
                    entries.value = listOf(entry(id = 1L, createdAt = windowStartMillis + 100L))
                }
            val reviewRepo =
                FakeReviewRepository().apply {
                    reviews.value =
                        listOf(
                            review(
                                id = 1L,
                                entryId = 1L,
                                createdAt = windowStartMillis + 200L,
                                corrections = listOf(correction("a", "b", "Articles")),
                            ),
                        )
                }
            val digestRepo = FakeWeeklyDigestRepository()
            val aiClient = FakeDigestAiClient(throwable = IllegalStateException("secret detail AIzaSy123"))
            val logger = RecordingDegradedLogger()

            val coordinator =
                WeeklyDigestCoordinator(
                    journalRepository = journalRepo,
                    reviewRepository = reviewRepo,
                    weeklyDigestRepository = digestRepo,
                    digestAiClient = aiClient,
                    degradedEventLogger = logger,
                    clock = clock,
                    zoneId = zoneId,
                )

            val result = coordinator.generateWeeklyDigest()

            assertTrue(result is DigestGenerationResult.DegradedFallback)
            assertEquals(1, logger.events.size)
            val (_, message) = logger.events.first()
            assertTrue("Expected status=DEGRADED in log: $message", message.contains("status=DEGRADED"))
            assertTrue(
                "Expected exception simple name in log: $message",
                message.contains("exception=IllegalStateException"),
            )
            assertFalse("Exception message must not be logged: $message", message.contains("secret detail"))
            assertFalse("Exception message must not be logged: $message", message.contains("AIzaSy123"))
        }

    @Test(expected = AssertionError::class)
    fun rethrowsFatalErrorWithoutFallbackOrLogging() =
        runTest {
            val journalRepo =
                FakeJournalRepository().apply {
                    entries.value = listOf(entry(id = 1L, createdAt = windowStartMillis + 100L))
                }
            val reviewRepo =
                FakeReviewRepository().apply {
                    reviews.value =
                        listOf(
                            review(
                                id = 1L,
                                entryId = 1L,
                                createdAt = windowStartMillis + 200L,
                                corrections = listOf(correction("a", "b", "Articles")),
                            ),
                        )
                }
            val digestRepo = FakeWeeklyDigestRepository()
            val aiClient = FakeDigestAiClient(throwable = AssertionError("fatal error"))
            val logger = RecordingDegradedLogger()

            val coordinator =
                WeeklyDigestCoordinator(
                    journalRepository = journalRepo,
                    reviewRepository = reviewRepo,
                    weeklyDigestRepository = digestRepo,
                    digestAiClient = aiClient,
                    degradedEventLogger = logger,
                    clock = clock,
                    zoneId = zoneId,
                )

            coordinator.generateWeeklyDigest()
        }

    private fun entry(
        id: Long,
        createdAt: Long,
    ) = DiaryEntry(
        id = id,
        body = "Entry $id",
        wordCount = 10,
        reviewStatus = ReviewStatus.REVIEWED,
        createdAt = createdAt,
        updatedAt = createdAt,
    )

    private fun review(
        id: Long,
        entryId: Long,
        createdAt: Long,
        corrections: List<GrammarCorrection>,
    ) = Review(
        id = id,
        entryId = entryId,
        reviewedTextSnapshot = "Snapshot $entryId",
        depth = ReviewDepth.STANDARD,
        modelId = "gemini-3.5-flash-lite",
        grammarBand = 6.5,
        lexicalBand = 7.0,
        corrections = corrections,
        vocabularyUpgrades = emptyList(),
        naturalRewrite = "Rewrite",
        dailyFocus = "Focus",
        createdAt = createdAt,
    )

    private fun correction(
        original: String,
        corrected: String,
        category: String,
    ) = GrammarCorrection(
        originalExcerpt = original,
        correctedText = corrected,
        category = category,
        explanation = "Explain",
    )

    private class FakeDigestAiClient(
        private val nextResult: DigestAiResult = DigestAiResult.Failure(ReviewAiError.Offline),
        private val throwable: Throwable? = null,
    ) : DigestAiClient {
        var callCount: Int = 0
        var lastCorrections: List<GrammarCorrection> = emptyList()

        override suspend fun generateDigest(
            corrections: List<GrammarCorrection>,
            windowStartMillis: Long,
            windowEndMillis: Long,
        ): DigestAiResult {
            callCount += 1
            lastCorrections = corrections
            throwable?.let { throw it }
            return nextResult
        }
    }

    private class RecordingDegradedLogger : DegradedEventLogger {
        val events = mutableListOf<Pair<String, String>>()

        override fun warn(
            tag: String,
            message: String,
        ) {
            events.add(tag to message)
        }
    }

    private class FakeWeeklyDigestRepository : WeeklyDigestRepository {
        val digests = MutableStateFlow<List<WeeklyMistakeDigest>>(emptyList())
        private var nextId = 1L

        override fun observeAllDigests(): Flow<List<WeeklyMistakeDigest>> = digests

        override suspend fun getAllDigests(): List<WeeklyMistakeDigest> = digests.value

        override suspend fun getLatestDigest(): WeeklyMistakeDigest? = digests.value.firstOrNull()

        override suspend fun saveDigest(digest: WeeklyMistakeDigest): WeeklyMistakeDigest {
            val saved = digest.copy(id = nextId++)
            digests.value = listOf(saved) + digests.value
            return saved
        }

        override suspend fun deleteAllDigests() {
            digests.value = emptyList()
        }
    }

    private class FakeJournalRepository : JournalRepository {
        val entries = MutableStateFlow<List<DiaryEntry>>(emptyList())

        override fun observeEntries(): Flow<List<DiaryEntry>> = entries

        override fun observeEntry(entryId: Long): Flow<DiaryEntry?> =
            entries.map {
                it.firstOrNull { e ->
                    e.id ==
                        entryId
                }
            }

        override suspend fun getEntry(entryId: Long): DiaryEntry? = entries.value.firstOrNull { it.id == entryId }

        override suspend fun getEntriesByStatus(status: ReviewStatus): List<DiaryEntry> =
            entries.value.filter {
                it.reviewStatus ==
                    status
            }

        override suspend fun getTodayLatestDraft(
            nowMillis: Long,
            zoneId: ZoneId,
        ): DiaryEntry? = null

        override suspend fun saveDraft(
            entryId: Long?,
            body: String,
            nowMillis: Long,
        ): DiaryEntry? = null

        override suspend fun createEntry(
            body: String,
            nowMillis: Long,
        ): DiaryEntry? = null

        override suspend fun updateReviewStatus(
            entryId: Long,
            status: ReviewStatus,
            pendingDepth: ReviewDepth?,
            updatedAt: Long,
        ) = Unit

        override suspend fun deleteEntry(entryId: Long) = Unit
    }

    private class FakeReviewRepository : ReviewRepository {
        val reviews = MutableStateFlow<List<Review>>(emptyList())

        override fun observeAllReviews(): Flow<List<Review>> = reviews

        override fun observeReviewsForEntry(entryId: Long): Flow<List<Review>> =
            reviews.map {
                it.filter { r ->
                    r.entryId ==
                        entryId
                }
            }

        override suspend fun getReviewsForEntry(entryId: Long): List<Review> =
            reviews.value.filter {
                it.entryId ==
                    entryId
            }

        override suspend fun getReview(reviewId: Long): Review? = reviews.value.firstOrNull { it.id == reviewId }

        override suspend fun getLatestReviewForEntry(entryId: Long): Review? =
            reviews.value
                .filter {
                    it.entryId ==
                        entryId
                }.maxByOrNull { it.createdAt }

        override suspend fun saveReview(review: Review): Review = review
    }
}
