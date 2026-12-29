package com.dailydraft.app.data.local

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dailydraft.app.data.local.dao.WeeklyDigestDao
import com.dailydraft.app.data.local.entity.WeeklyMistakeDigestEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WeeklyDigestDaoTest {
    private lateinit var database: DailyDraftDatabase
    private lateinit var dao: WeeklyDigestDao

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        database =
            Room
                .inMemoryDatabaseBuilder(context, DailyDraftDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        dao = database.weeklyDigestDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun emptyTableReturnsNullLatestAndEmptyLists() =
        runTest {
            assertNull(dao.getLatestDigest())
            assertEquals(emptyList<WeeklyMistakeDigestEntity>(), dao.getAllDigests())
            assertEquals(emptyList<WeeklyMistakeDigestEntity>(), dao.observeAllDigests().first())
        }

    @Test
    fun ordersByCreatedAtDescThenIdDescAndSupportsReplaceAndDeleteAll() =
        runTest {
            val oldestId = dao.insertDigest(digest(createdAt = 1_000L, isAi = false, modelId = null))
            val tieFirstId = dao.insertDigest(digest(createdAt = 2_000L, isAi = true, modelId = "model-a"))
            val tieSecondId = dao.insertDigest(digest(createdAt = 2_000L, isAi = true, modelId = "model-b"))

            val expectedOrder = listOf(tieSecondId, tieFirstId, oldestId)
            assertEquals(expectedOrder, dao.getAllDigests().map { it.id })
            assertEquals(expectedOrder, dao.observeAllDigests().first().map { it.id })
            assertEquals(tieSecondId, dao.getLatestDigest()?.id)

            // Replace existing row via REPLACE conflict strategy.
            dao.insertDigest(
                digest(
                    id = tieFirstId,
                    createdAt = 3_000L,
                    isAi = true,
                    modelId = "model-updated",
                    sourceCorrectionCount = 99,
                ),
            )
            assertEquals(tieFirstId, dao.getLatestDigest()?.id)
            assertEquals("model-updated", dao.getLatestDigest()?.modelId)
            assertEquals(99, dao.getLatestDigest()?.sourceCorrectionCount)

            // Bulk insert replaces/inserts.
            dao.insertDigests(
                listOf(
                    digest(id = 100L, createdAt = 4_000L, isAi = false, modelId = null),
                    digest(id = 101L, createdAt = 5_000L, isAi = true, modelId = "model-c"),
                ),
            )
            assertEquals(5, dao.getAllDigests().size)
            assertEquals(101L, dao.getLatestDigest()?.id)

            dao.deleteAllDigests()
            assertNull(dao.getLatestDigest())
            assertEquals(emptyList<WeeklyMistakeDigestEntity>(), dao.getAllDigests())
        }

    @Test(expected = SQLiteConstraintException::class)
    fun insertDigestsAbortsOnDuplicateId() =
        runTest {
            dao.insertDigests(
                listOf(digest(id = 200L, createdAt = 1_000L, isAi = false, modelId = null)),
            )
            dao.insertDigests(
                listOf(digest(id = 200L, createdAt = 2_000L, isAi = true, modelId = "model-dup")),
            )
        }

    private fun digest(
        id: Long = 0L,
        createdAt: Long,
        isAi: Boolean,
        modelId: String?,
        sourceEntryCount: Int = 2,
        sourceCorrectionCount: Int = 5,
    ) = WeeklyMistakeDigestEntity(
        id = id,
        windowStartMillis = createdAt - 7L * 86_400_000L,
        windowEndMillis = createdAt,
        sourceEntryCount = sourceEntryCount,
        sourceCorrectionCount = sourceCorrectionCount,
        isAiGenerated = isAi,
        modelId = modelId,
        patternsJson = """[{"title":"Articles"}]""",
        createdAt = createdAt,
    )
}
