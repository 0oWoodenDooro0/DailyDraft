package com.dailydraft.app.data.repository

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dailydraft.app.data.local.DailyDraftDatabase
import com.dailydraft.app.data.local.mapper.CategoryDifficultyEntityMapper.toEntity
import com.dailydraft.app.domain.model.AdaptiveBand
import com.dailydraft.app.domain.model.CategoryDifficulty
import com.dailydraft.app.domain.model.DifficultyDelta
import com.dailydraft.app.domain.model.QuestionCategory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RoomCategoryDifficultyRepositoryTest {
    private lateinit var database: DailyDraftDatabase
    private lateinit var repository: RoomCategoryDifficultyRepository

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        database =
            Room
                .inMemoryDatabaseBuilder(context, DailyDraftDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        repository = RoomCategoryDifficultyRepository(database.categoryDifficultyDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun upsertAllObserveAndDeleteAllRoundTrip() =
        runTest {
            val items =
                listOf(
                    CategoryDifficulty(
                        category = QuestionCategory.VOCABULARY,
                        currentBand = AdaptiveBand.BAND_5_5,
                        consecutiveHighScoreCount = 0,
                        lastScorePercent = 40,
                        lastDelta = DifficultyDelta.STEPPED_DOWN,
                        updatedAt = 1_000L,
                    ),
                    CategoryDifficulty(
                        category = QuestionCategory.GRAMMAR,
                        currentBand = AdaptiveBand.BAND_7_5,
                        consecutiveHighScoreCount = 1,
                        lastScorePercent = 100,
                        lastDelta = DifficultyDelta.HELD,
                        updatedAt = 1_000L,
                    ),
                )

            repository.upsertAll(items)
            assertEquals(items.sortedBy { it.category.name }, repository.getAll())
            assertEquals(items.sortedBy { it.category.name }, repository.observeAll().first())

            repository.deleteAll()
            assertTrue(repository.getAll().isEmpty())
        }

    @Test
    fun daoInsertAllAbortRejectsDuplicateCategories() =
        runTest {
            val dao = database.categoryDifficultyDao()
            val entry =
                CategoryDifficulty(
                    category = QuestionCategory.READING,
                    currentBand = AdaptiveBand.BAND_7_0,
                    updatedAt = 2_000L,
                ).toEntity()
            dao.insertAllAbort(listOf(entry))

            val threwConstraint =
                try {
                    dao.insertAllAbort(listOf(entry))
                    false
                } catch (_: SQLiteConstraintException) {
                    true
                }
            assertTrue("Expected SQLiteConstraintException on duplicate category", threwConstraint)
        }
}
