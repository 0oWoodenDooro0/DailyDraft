package com.dailydraft.app.data.repository

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dailydraft.app.data.local.DailyDraftDatabase
import com.dailydraft.app.data.local.mapper.VocabularyEntryEntityMapper.toEntity
import com.dailydraft.app.domain.model.LookupStatus
import com.dailydraft.app.domain.model.MasteryState
import com.dailydraft.app.domain.model.VocabularyEntry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RoomVocabularyRepositoryTest {
    private lateinit var database: DailyDraftDatabase
    private lateinit var repository: RoomVocabularyRepository

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        database =
            Room
                .inMemoryDatabaseBuilder(context, DailyDraftDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        repository = RoomVocabularyRepository(database.vocabularyDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun upsertObserveUpdateDeleteAndDeleteAllRoundTrip() =
        runTest {
            val first =
                VocabularyEntry(
                    normalizedWord = "mitigate",
                    displayWord = "Mitigate",
                    partOfSpeech = "v.",
                    meaningZh = "減輕；緩和",
                    collocationOrExample = "mitigate the risk",
                    sourceDateKey = "2027-01-01",
                    sourceQuestionIndex = 2,
                    sourceContextSentence = "Steps to mitigate climate risk.",
                    masteryState = MasteryState.UNFAMILIAR,
                    lookupStatus = LookupStatus.READY,
                    intervalDays = 1,
                    nextReviewDate = "2027-01-01",
                    unfamiliarMarkCount = 2,
                    contextEncounterCount = 3,
                    contextCorrectCount = 1,
                    createdAt = 1_000L,
                    updatedAt = 2_000L,
                    lastReviewedAt = 1_500L,
                )
            val second =
                VocabularyEntry(
                    normalizedWord = "ephemeral",
                    displayWord = "ephemeral",
                    masteryState = MasteryState.LEARNING,
                    lookupStatus = LookupStatus.PENDING,
                    intervalDays = 3,
                    nextReviewDate = "2027-01-05",
                    unfamiliarMarkCount = 1,
                    createdAt = 1_100L,
                    updatedAt = 3_000L,
                )

            repository.upsertAll(listOf(first, second))
            assertEquals(listOf(second, first), repository.getAll())
            assertEquals(listOf(second, first), repository.observeAll().first())
            assertEquals(first, repository.getByNormalizedWord("mitigate"))
            assertNull(repository.getByNormalizedWord("nonexistent"))

            val updatedFirst = first.copy(meaningZh = "緩和", updatedAt = 4_000L)
            repository.upsert(updatedFirst)
            assertEquals(listOf(updatedFirst, second), repository.getAll())

            repository.deleteByNormalizedWord("ephemeral")
            assertEquals(listOf(updatedFirst), repository.getAll())

            repository.deleteAll()
            assertTrue(repository.getAll().isEmpty())
        }

    @Test
    fun mapperClampsNonPositiveIntervalOnRead() =
        runTest {
            val entity =
                VocabularyEntry(
                    normalizedWord = "resilient",
                    displayWord = "resilient",
                    intervalDays = 0,
                    nextReviewDate = "2027-01-02",
                    createdAt = 100L,
                    updatedAt = 100L,
                ).toEntity()
            // Insert raw entity with invalid interval_days = 0
            database.vocabularyDao().upsert(entity.copy(intervalDays = 0))

            val readBack = repository.getByNormalizedWord("resilient")
            assertEquals(1, readBack?.intervalDays)
        }

    @Test
    fun daoInsertAllAbortRejectsDuplicateNormalizedWords() =
        runTest {
            val dao = database.vocabularyDao()
            val entity =
                VocabularyEntry(
                    normalizedWord = "candid",
                    displayWord = "candid",
                    nextReviewDate = "2027-01-02",
                    createdAt = 100L,
                    updatedAt = 100L,
                ).toEntity()
            dao.insertAllAbort(listOf(entity))

            val threwConstraint =
                try {
                    dao.insertAllAbort(listOf(entity))
                    false
                } catch (_: SQLiteConstraintException) {
                    true
                }
            assertTrue("Expected SQLiteConstraintException on duplicate normalized_word", threwConstraint)
        }
}
