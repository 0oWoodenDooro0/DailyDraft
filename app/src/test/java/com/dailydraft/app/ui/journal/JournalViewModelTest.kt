package com.dailydraft.app.ui.journal

import com.dailydraft.app.domain.journal.JournalDateRange
import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.repository.JournalRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class JournalViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private val zone = ZoneId.of("America/New_York")
    private val today = LocalDate.of(2026, 3, 18)
    private val fixedClock =
        Clock.fixed(
            today.atTime(15, 0).atZone(zone).toInstant(),
            zone,
        )

    private lateinit var repository: FakeJournalRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        repository = FakeJournalRepository()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun entry(
        id: Long,
        body: String,
        status: ReviewStatus = ReviewStatus.DRAFT,
        createdAt: Long = fixedClock.millis(),
    ) = DiaryEntry(
        id = id,
        body = body,
        wordCount = body.split(" ").size,
        reviewStatus = status,
        createdAt = createdAt,
        updatedAt = createdAt,
    )

    private fun millis(
        date: LocalDate,
        hour: Int = 12,
    ): Long =
        date
            .atTime(hour, 0)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()

    private fun viewModelWith(entries: List<DiaryEntry>): JournalViewModel {
        repository.seed(entries)
        return JournalViewModel(repository, fixedClock, zone)
    }

    @Test
    fun loadsUnfilteredEntriesAndDraft() =
        runTest {
            val entries =
                listOf(
                    entry(1, "today draft", ReviewStatus.DRAFT, millis(today, 9)),
                    entry(2, "old entry", ReviewStatus.REVIEWED, millis(today.minusDays(40))),
                )
            val vm = viewModelWith(entries)
            runCurrent()

            val state = vm.uiState.value
            assertFalse(state.isLoading)
            assertEquals(2, state.totalEntryCount)
            assertEquals(listOf(1L, 2L), state.entries.map { it.id })
            assertEquals(1L, state.todayDraft?.id)
            assertFalse(state.hasActiveFilters)
            assertFalse(state.hasNoMatches)
        }

    @Test
    fun queryFilterIsCaseInsensitiveAndComposesWithStatusAndDate() =
        runTest {
            val entries =
                listOf(
                    entry(1, "iELTS Essay plan", ReviewStatus.DRAFT, millis(today)),
                    entry(2, "IELTS essay notes", ReviewStatus.REVIEWED, millis(today)),
                    entry(3, "ielts essay", ReviewStatus.DRAFT, millis(today.minusDays(10))),
                    entry(4, "grammar notes", ReviewStatus.DRAFT, millis(today)),
                )
            val vm = viewModelWith(entries)
            runCurrent()

            vm.setQuery("  ielts  ")
            runCurrent()
            assertEquals(
                listOf(1L, 2L, 3L),
                vm.uiState.value.entries
                    .map { it.id },
            )
            assertTrue(vm.uiState.value.hasActiveFilters)

            vm.setStatus(ReviewStatus.DRAFT)
            runCurrent()
            assertEquals(
                listOf(1L, 3L),
                vm.uiState.value.entries
                    .map { it.id },
            )

            vm.setDateRange(JournalDateRange.LAST_7_DAYS)
            runCurrent()
            assertEquals(
                listOf(1L),
                vm.uiState.value.entries
                    .map { it.id },
            )
            // Today's draft CTA is unaffected by history filters (latest updated draft).
            assertEquals(
                4L,
                vm.uiState.value.todayDraft
                    ?.id,
            )
        }

    @Test
    fun blankQueryIsUnfiltered() =
        runTest {
            val vm = viewModelWith(listOf(entry(1, "a"), entry(2, "b")))
            runCurrent()
            vm.setQuery("   ")
            runCurrent()
            assertEquals(
                listOf(1L, 2L),
                vm.uiState.value.entries
                    .map { it.id },
            )
            assertFalse(vm.uiState.value.hasActiveFilters)
        }

    @Test
    fun clearFiltersRestoresFullList() =
        runTest {
            val vm =
                viewModelWith(
                    listOf(
                        entry(1, "match", ReviewStatus.DRAFT, millis(today)),
                        entry(2, "other", ReviewStatus.REVIEWED, millis(today)),
                    ),
                )
            runCurrent()
            vm.setQuery("match")
            vm.setStatus(ReviewStatus.REVIEWED)
            runCurrent()
            assertEquals(
                emptyList<Long>(),
                vm.uiState.value.entries
                    .map { it.id },
            )
            assertTrue(vm.uiState.value.hasNoMatches)

            vm.clearFilters()
            runCurrent()
            assertEquals(
                listOf(1L, 2L),
                vm.uiState.value.entries
                    .map { it.id },
            )
            assertFalse(vm.uiState.value.hasActiveFilters)
            assertFalse(vm.uiState.value.hasNoMatches)
        }

    @Test
    fun noMatchesStateOnlyWhenTotalEntriesExist() =
        runTest {
            val emptyVm = viewModelWith(emptyList())
            runCurrent()
            emptyVm.setQuery("anything")
            runCurrent()
            assertFalse(emptyVm.uiState.value.hasNoMatches) // truly empty journal

            val filteredVm = viewModelWith(listOf(entry(1, "only")))
            runCurrent()
            filteredVm.setQuery("zzz")
            runCurrent()
            assertTrue(filteredVm.uiState.value.hasNoMatches)
            assertEquals(1, filteredVm.uiState.value.totalEntryCount)
        }

    @Test
    fun datePresetsUseInjectedClockBoundaries() =
        runTest {
            val entries =
                listOf(
                    entry(1, "today", createdAt = millis(today, 8)),
                    entry(
                        2,
                        "seven day window start",
                        createdAt =
                            today
                                .minusDays(6)
                                .atStartOfDay(zone)
                                .toInstant()
                                .toEpochMilli(),
                    ),
                    entry(
                        3,
                        "seven day window outside",
                        createdAt =
                            today
                                .minusDays(7)
                                .atStartOfDay(zone)
                                .toInstant()
                                .toEpochMilli(),
                    ),
                    entry(
                        4,
                        "month start",
                        createdAt =
                            today
                                .withDayOfMonth(1)
                                .atStartOfDay(zone)
                                .toInstant()
                                .toEpochMilli(),
                    ),
                    entry(5, "last month", createdAt = millis(today.minusMonths(1), 23)),
                )
            val vm = viewModelWith(entries)
            runCurrent()

            vm.setDateRange(JournalDateRange.LAST_7_DAYS)
            runCurrent()
            assertEquals(
                listOf(1L, 2L),
                vm.uiState.value.entries
                    .map { it.id },
            )

            vm.setDateRange(JournalDateRange.THIS_MONTH)
            runCurrent()
            assertEquals(
                listOf(1L, 2L, 3L, 4L),
                vm.uiState.value.entries
                    .map { it.id },
            )

            vm.setDateRange(JournalDateRange.LAST_30_DAYS)
            runCurrent()
            assertEquals(
                listOf(1L, 2L, 3L, 4L, 5L),
                vm.uiState.value.entries
                    .map { it.id },
            )
        }

    private class FakeJournalRepository : JournalRepository {
        private val entries = MutableStateFlow<List<DiaryEntry>>(emptyList())

        fun seed(list: List<DiaryEntry>) {
            entries.value = list
        }

        override fun observeEntries(): Flow<List<DiaryEntry>> = entries

        override fun observeEntry(id: Long): Flow<DiaryEntry?> =
            entries.map { list -> list.firstOrNull { it.id == id } }

        override suspend fun getEntry(id: Long): DiaryEntry? = entries.value.firstOrNull { it.id == id }

        override suspend fun getEntriesByStatus(status: ReviewStatus): List<DiaryEntry> =
            entries.value.filter { it.reviewStatus == status }

        override suspend fun getTodayLatestDraft(
            nowMillis: Long,
            zoneId: ZoneId,
        ): DiaryEntry? {
            val start =
                LocalDate
                    .ofInstant(Instant.ofEpochMilli(nowMillis), zoneId)
                    .atStartOfDay(zoneId)
                    .toInstant()
                    .toEpochMilli()
            val end =
                LocalDate
                    .ofInstant(Instant.ofEpochMilli(nowMillis), zoneId)
                    .plusDays(1)
                    .atStartOfDay(zoneId)
                    .toInstant()
                    .toEpochMilli()
            return entries.value
                .filter {
                    it.reviewStatus == ReviewStatus.DRAFT &&
                        it.createdAt >= start && it.createdAt < end
                }.maxByOrNull { it.updatedAt }
        }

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
}
