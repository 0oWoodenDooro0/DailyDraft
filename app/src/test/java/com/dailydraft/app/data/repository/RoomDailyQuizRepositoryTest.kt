package com.dailydraft.app.data.repository

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dailydraft.app.data.local.DailyDraftDatabase
import com.dailydraft.app.data.local.mapper.DailyQuizEntityMapper.toEntity
import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.model.TranslationEvaluation
import com.dailydraft.app.domain.model.TranslationPrompt
import com.dailydraft.app.domain.model.TranslationVerdict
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
class RoomDailyQuizRepositoryTest {
    private lateinit var database: DailyDraftDatabase
    private lateinit var repository: RoomDailyQuizRepository

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        database =
            Room
                .inMemoryDatabaseBuilder(context, DailyDraftDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        repository = RoomDailyQuizRepository(database.dailyQuizDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun upsertAndGetByDatePreserveAllFieldsAcrossJsonRoundTrip() =
        runTest {
            val quiz = sampleQuiz(dateKey = "2027-01-02", withEvaluation = true, completedAt = 2_000L)

            repository.upsert(quiz)

            assertEquals(quiz, repository.getByDate("2027-01-02"))
            assertEquals(quiz, repository.observeByDate("2027-01-02").first())
            assertNull(repository.getByDate("2027-01-03"))
            assertNull(repository.observeByDate("2027-01-03").first())
        }

    @Test
    fun observeAllReturnsQuizzesOrderedByDateDesc() =
        runTest {
            val older = sampleQuiz(dateKey = "2027-01-01", withEvaluation = false, completedAt = null)
            val newest = sampleQuiz(dateKey = "2027-01-03", withEvaluation = true, completedAt = 3_000L)
            val middle = sampleQuiz(dateKey = "2027-01-02", withEvaluation = false, completedAt = null)

            repository.upsert(older)
            repository.upsert(newest)
            repository.upsert(middle)

            val all = repository.observeAll().first()
            assertEquals(listOf("2027-01-03", "2027-01-02", "2027-01-01"), all.map { it.dateKey })
        }

    @Test
    fun upsertUpdatesMcqSelectionsTranslationStateAndReplacesIncompleteQuiz() =
        runTest {
            val initial = sampleQuiz(dateKey = "2027-01-05", withEvaluation = false, completedAt = null)
            repository.upsert(initial)

            val updatedQuestions =
                initial.questions.mapIndexed { idx, q ->
                    if (idx == 0) q.copy(selectedOptionIndex = 2) else q
                }
            val answered =
                initial.copy(
                    questions = updatedQuestions,
                    translationAnswer = "My draft translation.",
                    selfChecked = true,
                )
            repository.upsert(answered)
            assertEquals(answered, repository.getByDate("2027-01-05"))

            val replacement =
                sampleQuiz(dateKey = "2027-01-05", withEvaluation = true, completedAt = 9_999L)
                    .copy(generationModelId = "gemini-custom-model")
            repository.upsert(replacement)
            assertEquals(replacement, repository.getByDate("2027-01-05"))
        }

    @Test
    fun deleteByDateRemovesOnlyTargetedQuiz() =
        runTest {
            val q1 = sampleQuiz(dateKey = "2027-01-01", withEvaluation = false, completedAt = null)
            val q2 = sampleQuiz(dateKey = "2027-01-02", withEvaluation = false, completedAt = null)
            repository.upsert(q1)
            repository.upsert(q2)

            repository.deleteByDate("2027-01-01")

            assertNull(repository.getByDate("2027-01-01"))
            assertEquals(q2, repository.getByDate("2027-01-02"))
        }

    @Test
    fun daoInsertAllAbortRejectsDuplicateDateKeysAndDeleteAllClearsTable() =
        runTest {
            val dao = database.dailyQuizDao()
            val quiz = sampleQuiz(dateKey = "2027-01-07", withEvaluation = false, completedAt = null)
            dao.insertAllAbort(listOf(quiz.toEntity()))

            val threwConstraint =
                try {
                    dao.insertAllAbort(listOf(quiz.toEntity()))
                    false
                } catch (_: SQLiteConstraintException) {
                    true
                }
            assertTrue("Expected SQLiteConstraintException on duplicate date_key", threwConstraint)

            dao.deleteAll()
            assertTrue(dao.getAllOrderByDateDesc().isEmpty())
        }

    private fun sampleQuiz(
        dateKey: String,
        withEvaluation: Boolean,
        completedAt: Long?,
    ): DailyQuiz =
        DailyQuiz(
            dateKey = dateKey,
            targetBand = TargetBand.BAND_7_5,
            questions =
                listOf(
                    McqQuestion(
                        index = 0,
                        category = QuestionCategory.READING,
                        passage = "Urban greenery lowers surface temperatures.",
                        stem = "What is the main benefit mentioned?",
                        options = listOf("Lower cost", "Cooler surfaces", "More parking", "Faster transit"),
                        correctOptionIndex = 1,
                        explanationZh = "短文指出城市綠化能降低地表溫度。",
                        selectedOptionIndex = if (withEvaluation) 1 else null,
                    ),
                    McqQuestion(
                        index = 1,
                        category = QuestionCategory.VOCABULARY,
                        passage = null,
                        stem = "Choose the best collocation.",
                        options = listOf("make", "pose", "do", "put"),
                        correctOptionIndex = 1,
                        explanationZh = "pose a threat 為常見搭配詞。",
                        selectedOptionIndex = null,
                    ),
                ),
            translationPrompt =
                TranslationPrompt(
                    chinesePrompt = "許多城市正投資公共交通以減少碳排放。",
                    referenceTranslations =
                        listOf(
                            "Many cities are investing in public transport to reduce carbon emissions.",
                        ),
                    keyHints = listOf("invest in", "carbon emissions"),
                ),
            translationAnswer = if (withEvaluation) "Many cities invest in public transport to cut emissions." else "",
            translationEvaluation =
                if (withEvaluation) {
                    TranslationEvaluation(
                        verdict = TranslationVerdict.PASS,
                        feedbackZh = "語意完整正確。",
                        tipsZh = listOf("可改用 reduce carbon emissions。"),
                        referenceTranslations =
                            listOf(
                                "Many cities are investing in public transport to reduce carbon emissions.",
                            ),
                        evaluatedAt = 1_500L,
                        modelId = "gemini-3.5-flash-lite",
                    )
                } else {
                    null
                },
            selfChecked = false,
            generationModelId = "gemini-3-flash-preview",
            createdAt = 1_000L,
            completedAt = completedAt,
        )
}
