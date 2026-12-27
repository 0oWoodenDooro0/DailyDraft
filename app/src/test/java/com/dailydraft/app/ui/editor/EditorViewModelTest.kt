package com.dailydraft.app.ui.editor

import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.repository.JournalRepository
import com.dailydraft.app.domain.text.WordCounter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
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
import java.time.Instant
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class EditorViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val fixedInstant = Instant.parse("2026-12-27T09:00:00Z")
    private val fixedClock = Clock.fixed(fixedInstant, ZoneId.of("UTC"))
    private lateinit var fakeRepository: FakeJournalRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        fakeRepository = FakeJournalRepository()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun debouncedAutoSavePersistsAfterDelayAndUpdatesWordCountAndMilestone() = runTest {
        val viewModel = EditorViewModel(fakeRepository, fixedClock)
        viewModel.initialize(null)
        runCurrent()

        viewModel.onBodyChanged("Today I")
        advanceTimeBy(300L)
        runCurrent()
        assertEquals(0, fakeRepository.saveCalls)

        viewModel.onBodyChanged("Today I practiced writing carefully.")
        advanceTimeBy(599L)
        runCurrent()
        assertEquals(0, fakeRepository.saveCalls)
        assertEquals(5, viewModel.uiState.value.wordCount)

        advanceTimeBy(1L)
        runCurrent()
        assertEquals(1, fakeRepository.saveCalls)
        assertNotNull(viewModel.uiState.value.entryId)
        assertEquals(SaveState.SAVED, viewModel.uiState.value.saveState)
        assertFalse(viewModel.uiState.value.hasUnsavedChanges)
        assertEquals(145, viewModel.uiState.value.milestone.wordsToNextMilestone)
    }

    @Test
    fun blankAndWhitespaceDraftsAreNeverPersistedEvenOnFlush() = runTest {
        val viewModel = EditorViewModel(fakeRepository, fixedClock)
        viewModel.initialize(null)
        runCurrent()

        viewModel.onBodyChanged("   \n\t  ")
        advanceTimeBy(1_000L)
        runCurrent()
        val flushedId = viewModel.flushAndGetEntryId()

        assertNull(flushedId)
        assertNull(viewModel.uiState.value.entryId)
        assertEquals(0, fakeRepository.saveCalls)
        assertTrue(fakeRepository.entries.value.isEmpty())
    }

    @Test
    fun flushPendingSavePersistsImmediatelyWithoutWaitingForDebounce() = runTest {
        val viewModel = EditorViewModel(fakeRepository, fixedClock)
        viewModel.initialize(null)
        runCurrent()

        viewModel.onBodyChanged("Draft saved on pause before debounce completes.")
        viewModel.flushPendingSave()
        runCurrent()

        assertEquals(1, fakeRepository.saveCalls)
        assertEquals(
            "Draft saved on pause before debounce completes.",
            fakeRepository.entries.value.single().body,
        )
        assertEquals(SaveState.SAVED, viewModel.uiState.value.saveState)
    }

    @Test
    fun loadsExistingEntryAndAvoidsRedundantWriteWhenUnchanged() = runTest {
        val existing = fakeRepository.createEntry("Existing diary body.", fixedInstant.toEpochMilli() - 60_000L)!!
        fakeRepository.saveCalls = 0

        val viewModel = EditorViewModel(fakeRepository, fixedClock)
        viewModel.initialize(existing.id)
        runCurrent()

        assertEquals(existing.id, viewModel.uiState.value.entryId)
        assertEquals("Existing diary body.", viewModel.uiState.value.body)
        assertEquals(3, viewModel.uiState.value.wordCount)

        viewModel.flushPendingSave()
        runCurrent()
        assertEquals(0, fakeRepository.saveCalls)
    }

    @Test
    fun rapidFlushAndDebounceDoNotCreateDuplicateEntries() = runTest {
        val viewModel = EditorViewModel(fakeRepository, fixedClock)
        viewModel.initialize(null)
        runCurrent()

        viewModel.onBodyChanged("First sentence.")
        val firstId = viewModel.flushAndGetEntryId()
        viewModel.onBodyChanged("First sentence. Second sentence.")
        val secondId = viewModel.flushAndGetEntryId()
        advanceTimeBy(1_000L)
        runCurrent()

        assertNotNull(firstId)
        assertEquals(firstId, secondId)
        assertEquals(1, fakeRepository.entries.value.size)
        assertEquals("First sentence. Second sentence.", fakeRepository.entries.value.single().body)
    }

    private class FakeJournalRepository : JournalRepository {
        private var nextId = 1L
        val entries = MutableStateFlow<List<DiaryEntry>>(emptyList())
        var saveCalls: Int = 0

        override fun observeEntries(): Flow<List<DiaryEntry>> = entries

        override fun observeEntry(entryId: Long): Flow<DiaryEntry?> =
            entries.map { list -> list.firstOrNull { it.id == entryId } }

        override suspend fun getEntry(entryId: Long): DiaryEntry? =
            entries.value.firstOrNull { it.id == entryId }

        override suspend fun getEntriesByStatus(status: ReviewStatus): List<DiaryEntry> =
            entries.value.filter { it.reviewStatus == status }

        override suspend fun getTodayLatestDraft(nowMillis: Long, zoneId: ZoneId): DiaryEntry? = null

        override suspend fun saveDraft(entryId: Long?, body: String, nowMillis: Long): DiaryEntry? {
            if (entryId == null && WordCounter.isBlankDraft(body)) return null
            saveCalls++
            val current = entries.value
            val existing = entryId?.let { id -> current.firstOrNull { it.id == id } }
            return if (existing == null) {
                val created = DiaryEntry(
                    id = nextId++,
                    body = body,
                    wordCount = WordCounter.count(body),
                    reviewStatus = ReviewStatus.DRAFT,
                    createdAt = nowMillis,
                    updatedAt = nowMillis,
                )
                entries.value = listOf(created) + current
                created
            } else {
                val updated = existing.copy(
                    body = body,
                    wordCount = WordCounter.count(body),
                    updatedAt = nowMillis,
                )
                entries.value = current.map { if (it.id == updated.id) updated else it }
                updated
            }
        }

        override suspend fun createEntry(body: String, nowMillis: Long): DiaryEntry? =
            saveDraft(null, body, nowMillis)

        override suspend fun updateReviewStatus(
            entryId: Long,
            status: ReviewStatus,
            pendingDepth: ReviewDepth?,
            updatedAt: Long,
        ) {
            entries.value = entries.value.map {
                if (it.id == entryId) it.copy(reviewStatus = status, pendingReviewDepth = pendingDepth, updatedAt = updatedAt) else it
            }
        }

        override suspend fun deleteEntry(entryId: Long) {
            entries.value = entries.value.filterNot { it.id == entryId }
        }
    }
}
