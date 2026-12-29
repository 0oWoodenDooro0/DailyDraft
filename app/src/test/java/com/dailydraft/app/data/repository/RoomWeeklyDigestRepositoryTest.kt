package com.dailydraft.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dailydraft.app.data.local.DailyDraftDatabase
import com.dailydraft.app.domain.digest.MistakePattern
import com.dailydraft.app.domain.digest.PracticeSentence
import com.dailydraft.app.domain.digest.WeeklyMistakeDigest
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
class RoomWeeklyDigestRepositoryTest {
    private lateinit var database: DailyDraftDatabase
    private lateinit var repository: RoomWeeklyDigestRepository

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        database =
            Room
                .inMemoryDatabaseBuilder(context, DailyDraftDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        repository = RoomWeeklyDigestRepository(database.weeklyDigestDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun roundTripsPatternsAndOrdersLatestFirst() =
        runTest {
            assertNull(repository.getLatestDigest())

            val offlineDigest =
                WeeklyMistakeDigest(
                    windowStartMillis = 1_000L,
                    windowEndMillis = 2_000L,
                    sourceEntryCount = 2,
                    sourceCorrectionCount = 3,
                    isAiGenerated = false,
                    modelId = null,
                    patterns =
                        listOf(
                            MistakePattern(
                                title = "Articles",
                                category = "Articles",
                                occurrenceCount = 3,
                                summary = "Appeared 3 times.",
                                examples = listOf("\"buy book\" → \"buy a book\""),
                                practiceSentences = emptyList(),
                            ),
                        ),
                    createdAt = 2_000L,
                )
            val aiDigest =
                WeeklyMistakeDigest(
                    windowStartMillis = 3_000L,
                    windowEndMillis = 4_000L,
                    sourceEntryCount = 3,
                    sourceCorrectionCount = 5,
                    isAiGenerated = true,
                    modelId = "gemini-3.5-flash-lite",
                    patterns =
                        listOf(
                            MistakePattern(
                                title = "Past simple consistency",
                                category = "Verb Tense",
                                occurrenceCount = 4,
                                summary = "Keep past events in past simple.",
                                examples = listOf("I go -> I went"),
                                practiceSentences =
                                    listOf(
                                        PracticeSentence(
                                            prompt = "Yesterday I visit the museum.",
                                            suggestedCorrection = "Yesterday I visited the museum.",
                                            focusNote = "Use visited.",
                                        ),
                                    ),
                            ),
                        ),
                    createdAt = 4_000L,
                )

            val savedOffline = repository.saveDigest(offlineDigest)
            val savedAi = repository.saveDigest(aiDigest)

            assertEquals(listOf(savedAi, savedOffline), repository.observeAllDigests().first())
            assertEquals(listOf(savedAi, savedOffline), repository.getAllDigests())
            assertEquals(savedAi, repository.getLatestDigest())

            repository.deleteAllDigests()
            assertNull(repository.getLatestDigest())
            assertEquals(emptyList<WeeklyMistakeDigest>(), repository.getAllDigests())
        }
}
