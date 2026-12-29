package com.dailydraft.app.ui.insights

import com.dailydraft.app.domain.digest.DigestAiClient
import com.dailydraft.app.domain.digest.DigestAiPayload
import com.dailydraft.app.domain.digest.DigestAiResult
import com.dailydraft.app.domain.digest.MistakePattern
import com.dailydraft.app.domain.digest.WeeklyDigestCoordinator
import com.dailydraft.app.domain.digest.WeeklyMistakeDigest
import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.GrammarCorrection
import com.dailydraft.app.domain.model.Review
import com.dailydraft.app.domain.model.ReviewAiError
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.progress.BandTrendPoint
import com.dailydraft.app.domain.repository.JournalRepository
import com.dailydraft.app.domain.repository.ReviewRepository
import com.dailydraft.app.domain.repository.WeeklyDigestRepository
import com.dailydraft.app.domain.review.DegradedEventLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class InsightsViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private val zoneId = ZoneId.of("Asia/Taipei")
    private val today = LocalDate.of(2026, 12, 29)
    private val fixedClock = Clock.fixed(today.atTime(20, 0).atZone(zoneId).toInstant(), zoneId)

    private lateinit var journalRepository: FakeJournalRepository
    private lateinit var reviewRepository: FakeReviewRepository
    private lateinit var weeklyDigestRepository: FakeWeeklyDigestRepository
    private lateinit var fakeDigestAiClient: FakeDigestAiClient
    private lateinit var degradedLogger: RecordingDegradedLogger

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        journalRepository = FakeJournalRepository()
        reviewRepository = FakeReviewRepository()
        weeklyDigestRepository = FakeWeeklyDigestRepository()
        fakeDigestAiClient = FakeDigestAiClient()
        degradedLogger = RecordingDegradedLogger()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(): InsightsViewModel {
        val coordinator =
            WeeklyDigestCoordinator(
                journalRepository = journalRepository,
                reviewRepository = reviewRepository,
                weeklyDigestRepository = weeklyDigestRepository,
                digestAiClient = fakeDigestAiClient,
                degradedEventLogger = degradedLogger,
                clock = fixedClock,
                zoneId = zoneId,
            )
        return InsightsViewModel(
            journalRepository = journalRepository,
            reviewRepository = reviewRepository,
            weeklyDigestRepository = weeklyDigestRepository,
            weeklyDigestCoordinator = coordinator,
            clock = fixedClock,
            zoneId = zoneId,
        )
    }

    @Test
    fun emitsEmptyOverviewOnceStreamsDeliverEmptyData() =
        runTest {
            val viewModel = createViewModel()
            runCurrent()

            val state = viewModel.uiState.value
            assertFalse(state.isLoading)
            assertEquals(zoneId, state.zoneId)
            assertEquals(0, state.overview.currentStreakDays)
            assertEquals(0, state.overview.totalEntries)
            assertNull(state.overview.latestGrammarBand)
            assertTrue(state.overview.bandTrendPoints.isEmpty())
            assertTrue(state.digests.isEmpty())
            assertNull(state.selectedDigest)
        }

    @Test
    fun recomputesProgressOverviewReactivelyWhenEntriesOrReviewsChange() =
        runTest {
            val viewModel = createViewModel()
            runCurrent()

            val yesterdayMillis =
                today
                    .minusDays(1)
                    .atTime(9, 0)
                    .atZone(zoneId)
                    .toInstant()
                    .toEpochMilli()
            val todayMillis =
                today
                    .atTime(9, 0)
                    .atZone(zoneId)
                    .toInstant()
                    .toEpochMilli()

            journalRepository.entries.value =
                listOf(
                    entry(id = 1L, createdAt = yesterdayMillis, wordCount = 150),
                    entry(id = 2L, createdAt = todayMillis, wordCount = 250),
                )
            runCurrent()

            assertEquals(2, viewModel.uiState.value.overview.currentStreakDays)
            assertEquals(400, viewModel.uiState.value.overview.totalWords)
            assertEquals(0, viewModel.uiState.value.overview.reviewedEntriesCount)

            reviewRepository.reviews.value =
                listOf(
                    review(
                        id = 10L,
                        entryId = 1L,
                        createdAt = yesterdayMillis + 500L,
                        grammarBand = 6.0,
                        lexicalBand = 6.5,
                    ),
                    review(
                        id = 11L,
                        entryId = 1L,
                        createdAt = yesterdayMillis + 1_500L,
                        grammarBand = 6.5,
                        lexicalBand = 7.0,
                    ),
                    review(
                        id = 12L,
                        entryId = 2L,
                        createdAt = todayMillis + 500L,
                        grammarBand = 7.5,
                        lexicalBand = 7.0,
                    ),
                )
            runCurrent()

            val overview = viewModel.uiState.value.overview
            assertEquals(2, overview.reviewedEntriesCount)
            assertEquals(7.5, overview.latestGrammarBand ?: 0.0, 0.001)
            assertEquals(7.0, overview.latestLexicalBand ?: 0.0, 0.001)
            assertEquals(7.0, overview.averageGrammarBand ?: 0.0, 0.001)
            assertEquals(7.0, overview.averageLexicalBand ?: 0.0, 0.001)
            assertEquals(
                listOf(
                    BandTrendPoint(
                        entryId = 1L,
                        entryDateMillis = yesterdayMillis,
                        grammarBand = 6.5,
                        lexicalBand = 7.0,
                    ),
                    BandTrendPoint(entryId = 2L, entryDateMillis = todayMillis, grammarBand = 7.5, lexicalBand = 7.0),
                ),
                overview.bandTrendPoints,
            )
        }

    @Test
    fun observesSavedDigestsAndSupportsHistorySelection() =
        runTest {
            val older = sampleDigest(id = 1L, isAi = false, modelId = null, createdAt = 1_000L)
            val newer = sampleDigest(id = 2L, isAi = true, modelId = "gemini-3.5-flash-lite", createdAt = 2_000L)
            weeklyDigestRepository.digests.value = listOf(newer, older)

            val viewModel = createViewModel()
            runCurrent()

            assertEquals(listOf(newer, older), viewModel.uiState.value.digests)
            assertEquals(newer, viewModel.uiState.value.selectedDigest)

            viewModel.selectDigest(older.id)
            assertEquals(older.id, viewModel.uiState.value.selectedDigestId)
            assertEquals(older, viewModel.uiState.value.selectedDigest)
        }

    @Test
    fun generateWeeklyDigestHandlesEmptyWindowWithoutDegradedFlag() =
        runTest {
            val viewModel = createViewModel()
            runCurrent()

            viewModel.generateWeeklyDigest()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isGeneratingDigest)
            assertFalse(state.isDigestMessageDegraded)
            assertNotNull(state.digestMessage)
            assertTrue(state.digestMessage!!.contains("No grammar corrections"))
            assertEquals(0, fakeDigestAiClient.callCount)
        }

    @Test
    fun generateWeeklyDigestPersistsAiDigestAndSelectsIt() =
        runTest {
            val todayMillis =
                today
                    .atTime(9, 0)
                    .atZone(zoneId)
                    .toInstant()
                    .toEpochMilli()
            journalRepository.entries.value = listOf(entry(id = 1L, createdAt = todayMillis, wordCount = 120))
            reviewRepository.reviews.value =
                listOf(
                    review(
                        id = 10L,
                        entryId = 1L,
                        createdAt = todayMillis + 1_000L,
                        grammarBand = 6.5,
                        lexicalBand = 7.0,
                        corrections =
                            listOf(
                                GrammarCorrection(
                                    originalExcerpt = "I go",
                                    correctedText = "I went",
                                    category = "Verb Tense",
                                    explanation = "Use past simple.",
                                ),
                            ),
                    ),
                )
            fakeDigestAiClient.nextResult =
                DigestAiResult.Success(
                    DigestAiPayload(
                        modelId = "gemini-3.5-flash-lite",
                        patterns =
                            listOf(
                                MistakePattern(
                                    title = "Past simple",
                                    category = "Verb Tense",
                                    occurrenceCount = 1,
                                    summary = "Check tense.",
                                    examples = listOf("I go -> I went"),
                                    practiceSentences = emptyList(),
                                ),
                            ),
                    ),
                )

            val viewModel = createViewModel()
            runCurrent()

            viewModel.generateWeeklyDigest()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isGeneratingDigest)
            assertNull(state.digestMessage)
            assertFalse(state.isDigestMessageDegraded)
            assertEquals(1, state.digests.size)
            assertTrue(state.selectedDigest!!.isAiGenerated)
            assertEquals("gemini-3.5-flash-lite", state.selectedDigest!!.modelId)
        }

    @Test
    fun generateWeeklyDigestFallsBackOfflineAndShowsDegradedBanner() =
        runTest {
            val todayMillis =
                today
                    .atTime(9, 0)
                    .atZone(zoneId)
                    .toInstant()
                    .toEpochMilli()
            journalRepository.entries.value = listOf(entry(id = 1L, createdAt = todayMillis, wordCount = 120))
            reviewRepository.reviews.value =
                listOf(
                    review(
                        id = 10L,
                        entryId = 1L,
                        createdAt = todayMillis + 1_000L,
                        grammarBand = 6.5,
                        lexicalBand = 7.0,
                        corrections =
                            listOf(
                                GrammarCorrection(
                                    originalExcerpt = "buy book",
                                    correctedText = "buy a book",
                                    category = "Articles",
                                    explanation = "Add article.",
                                ),
                            ),
                    ),
                )
            fakeDigestAiClient.nextResult = DigestAiResult.Failure(ReviewAiError.Offline)

            val viewModel = createViewModel()
            runCurrent()

            viewModel.generateWeeklyDigest()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isGeneratingDigest)
            assertTrue(state.isDigestMessageDegraded)
            assertNotNull(state.digestMessage)
            assertEquals(1, state.digests.size)
            assertFalse(state.selectedDigest!!.isAiGenerated)
            assertEquals(1, degradedLogger.events.size)

            viewModel.dismissDigestMessage()
            assertNull(viewModel.uiState.value.digestMessage)
            assertFalse(viewModel.uiState.value.isDigestMessageDegraded)
        }

    @Test
    fun computeBandAxisRangeHandlesEmptySingleAndBoundaryPoints() {
        assertEquals(1.0 to 9.0, computeBandAxisRange(emptyList()))

        val (minSingle, maxSingle) =
            computeBandAxisRange(
                listOf(BandTrendPoint(1L, 1_000L, grammarBand = 6.5, lexicalBand = 6.5)),
            )
        assertTrue(minSingle in 1.0..6.5)
        assertTrue(maxSingle in 6.5..9.0)
        assertTrue(maxSingle - minSingle >= 2.0)

        val (minHigh, maxHigh) =
            computeBandAxisRange(
                listOf(BandTrendPoint(1L, 1_000L, grammarBand = 9.0, lexicalBand = 9.0)),
            )
        assertEquals(7.0, minHigh, 0.001)
        assertEquals(9.0, maxHigh, 0.001)
    }

    private fun sampleDigest(
        id: Long,
        isAi: Boolean,
        modelId: String?,
        createdAt: Long,
    ) = WeeklyMistakeDigest(
        id = id,
        windowStartMillis = createdAt - 6L * 86_400_000L,
        windowEndMillis = createdAt,
        sourceEntryCount = 2,
        sourceCorrectionCount = 3,
        isAiGenerated = isAi,
        modelId = modelId,
        patterns =
            listOf(
                MistakePattern(
                    title = "Articles",
                    category = "Articles",
                    occurrenceCount = 3,
                    summary = "Use articles consistently.",
                    examples = listOf("buy book -> buy a book"),
                    practiceSentences = emptyList(),
                ),
            ),
        createdAt = createdAt,
    )

    private fun entry(
        id: Long,
        createdAt: Long,
        wordCount: Int,
    ) = DiaryEntry(
        id = id,
        body = "Entry $id",
        wordCount = wordCount,
        reviewStatus = ReviewStatus.REVIEWED,
        createdAt = createdAt,
        updatedAt = createdAt,
    )

    private fun review(
        id: Long,
        entryId: Long,
        createdAt: Long,
        grammarBand: Double,
        lexicalBand: Double,
        corrections: List<GrammarCorrection> = emptyList(),
    ) = Review(
        id = id,
        entryId = entryId,
        reviewedTextSnapshot = "Snapshot $entryId",
        depth = ReviewDepth.STANDARD,
        modelId = "gemini-3.5-flash-lite",
        grammarBand = grammarBand,
        lexicalBand = lexicalBand,
        corrections = corrections,
        vocabularyUpgrades = emptyList(),
        naturalRewrite = "Rewrite.",
        dailyFocus = "Focus.",
        createdAt = createdAt,
    )

    private class FakeDigestAiClient(
        var nextResult: DigestAiResult = DigestAiResult.Failure(ReviewAiError.Offline),
    ) : DigestAiClient {
        var callCount: Int = 0

        override suspend fun generateDigest(
            corrections: List<GrammarCorrection>,
            windowStartMillis: Long,
            windowEndMillis: Long,
        ): DigestAiResult {
            callCount += 1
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
            entries.map { list -> list.firstOrNull { it.id == entryId } }

        override suspend fun getEntry(entryId: Long): DiaryEntry? = entries.value.firstOrNull { it.id == entryId }

        override suspend fun getEntriesByStatus(status: ReviewStatus): List<DiaryEntry> =
            entries.value.filter { it.reviewStatus == status }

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
            reviews.map { list -> list.filter { it.entryId == entryId } }

        override suspend fun getReviewsForEntry(entryId: Long): List<Review> =
            reviews.value.filter { it.entryId == entryId }

        override suspend fun getReview(reviewId: Long): Review? = reviews.value.firstOrNull { it.id == reviewId }

        override suspend fun getLatestReviewForEntry(entryId: Long): Review? =
            reviews.value.filter { it.entryId == entryId }.maxByOrNull { it.createdAt }

        override suspend fun saveReview(review: Review): Review = review
    }
}
