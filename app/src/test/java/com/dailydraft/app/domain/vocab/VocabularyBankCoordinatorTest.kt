package com.dailydraft.app.domain.vocab

import com.dailydraft.app.domain.model.FlashcardRating
import com.dailydraft.app.domain.model.LookupStatus
import com.dailydraft.app.domain.model.MasteryState
import com.dailydraft.app.domain.model.VocabularyCaptureInput
import com.dailydraft.app.domain.model.VocabularyEntry
import com.dailydraft.app.domain.repository.VocabularyRepository
import com.dailydraft.app.domain.review.TransactionRunner
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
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

class VocabularyBankCoordinatorTest {
    private val fixedInstant = Instant.parse("2027-01-02T09:00:00Z")
    private val fixedClock = Clock.fixed(fixedInstant, ZoneId.of("UTC"))
    private lateinit var repository: FakeVocabularyRepository
    private lateinit var transactionRunner: RecordingTransactionRunner
    private lateinit var coordinator: VocabularyBankCoordinator

    @Before
    fun setUp() {
        repository = FakeVocabularyRepository()
        transactionRunner = RecordingTransactionRunner()
        coordinator =
            VocabularyBankCoordinator(
                vocabularyRepository = repository,
                transactionRunner = transactionRunner,
                clock = fixedClock,
            )
    }

    @Test
    fun markWordUnfamiliarRejectsBlankOrPunctuationOnlyWithoutWriting() =
        runTest {
            assertEquals(
                VocabularyWriteResult.InvalidWord,
                coordinator.markWordUnfamiliar(VocabularyCaptureInput(word = "   ")),
            )
            assertEquals(
                VocabularyWriteResult.InvalidWord,
                coordinator.markWordUnfamiliar(VocabularyCaptureInput(word = "!!!...")),
            )
            assertTrue(repository.getAll().isEmpty())
            assertEquals(0, transactionRunner.calls)
        }

    @Test
    fun markWordUnfamiliarDeduplicatesNormalizedWordsAndMergesContextPreservingDefinition() =
        runTest {
            val first =
                coordinator.markWordUnfamiliar(
                    VocabularyCaptureInput(
                        word = "  Mitigate, ",
                        partOfSpeech = "v.",
                        meaningZh = "減輕",
                        collocationOrExample = "mitigate risks",
                        sourceDateKey = "2027-01-01",
                        sourceQuestionIndex = 1,
                        sourceContextSentence = "First context.",
                    ),
                ) as VocabularyWriteResult.Saved
            assertFalse(first.wasExisting)
            assertEquals("mitigate", first.entry.normalizedWord)
            assertEquals("Mitigate", first.entry.displayWord)
            assertEquals(LookupStatus.READY, first.entry.lookupStatus)
            assertEquals(1, first.entry.unfamiliarMarkCount)

            // Promote to MASTERED via 3 GOOD reviews
            coordinator.submitFlashcardReview("mitigate", FlashcardRating.GOOD)
            coordinator.submitFlashcardReview("mitigate", FlashcardRating.GOOD)
            val mastered = coordinator.submitFlashcardReview("mitigate", FlashcardRating.GOOD)
            assertEquals(MasteryState.MASTERED, mastered?.masteryState)
            assertEquals(14, mastered?.intervalDays)

            val remark =
                coordinator.markWordUnfamiliar(
                    VocabularyCaptureInput(
                        word = "\"MITIGATE!\"",
                        sourceDateKey = "2027-01-02",
                        sourceQuestionIndex = 4,
                        sourceContextSentence = "Second context.",
                    ),
                ) as VocabularyWriteResult.Saved
            assertTrue(remark.wasExisting)
            assertEquals(1, repository.getAll().size)
            assertEquals(MasteryState.UNFAMILIAR, remark.entry.masteryState)
            assertEquals(1, remark.entry.intervalDays)
            assertEquals("2027-01-02", remark.entry.nextReviewDate)
            assertEquals(2, remark.entry.unfamiliarMarkCount)
            assertEquals("減輕", remark.entry.meaningZh)
            assertEquals("v.", remark.entry.partOfSpeech)
            assertEquals("mitigate risks", remark.entry.collocationOrExample)
            assertEquals(LookupStatus.READY, remark.entry.lookupStatus)
            assertEquals("2027-01-02", remark.entry.sourceDateKey)
            assertEquals(4, remark.entry.sourceQuestionIndex)
            assertEquals("Second context.", remark.entry.sourceContextSentence)
        }

    @Test
    fun saveManualEntrySupportsOfflinePendingCreateEditAndRenameSafely() =
        runTest {
            val created =
                coordinator.saveManualEntry(
                    VocabularyCaptureInput(word = "  Pragmatic ", partOfSpeech = "adj.", meaningZh = ""),
                ) as VocabularyWriteResult.Saved
            assertFalse(created.wasExisting)
            assertEquals(LookupStatus.PENDING, created.entry.lookupStatus)
            assertEquals("pragmatic", created.entry.normalizedWord)

            val edited =
                coordinator.saveManualEntry(
                    input =
                        VocabularyCaptureInput(
                            word = "Pragmatic",
                            partOfSpeech = "adj.",
                            meaningZh = "務實的",
                            collocationOrExample = "a pragmatic approach",
                        ),
                    editingNormalizedWord = "pragmatic",
                ) as VocabularyWriteResult.Saved
            assertTrue(edited.wasExisting)
            assertEquals(LookupStatus.READY, edited.entry.lookupStatus)
            assertEquals("務實的", edited.entry.meaningZh)
            assertEquals(1, edited.entry.unfamiliarMarkCount)

            val renamed =
                coordinator.saveManualEntry(
                    input =
                        VocabularyCaptureInput(
                            word = "Pragmatism",
                            partOfSpeech = "n.",
                            meaningZh = "實用主義",
                        ),
                    editingNormalizedWord = "pragmatic",
                ) as VocabularyWriteResult.Saved
            assertEquals("pragmatism", renamed.entry.normalizedWord)
            assertNull(repository.getByNormalizedWord("pragmatic"))
            assertNotNull(repository.getByNormalizedWord("pragmatism"))

            coordinator.saveManualEntry(VocabularyCaptureInput(word = "Candid", meaningZh = "坦率的"))
            val duplicateRename =
                coordinator.saveManualEntry(
                    input = VocabularyCaptureInput(word = "candid", meaningZh = "覆蓋測試"),
                    editingNormalizedWord = "pragmatism",
                )
            assertTrue(duplicateRename is VocabularyWriteResult.DuplicateWord)
            assertEquals("坦率的", repository.getByNormalizedWord("candid")?.meaningZh)
            assertNotNull(repository.getByNormalizedWord("pragmatism"))
        }

    @Test
    fun submitFlashcardReviewRunsInsideTransactionAndReturnsNullForMissingWord() =
        runTest {
            assertNull(coordinator.submitFlashcardReview("missing", FlashcardRating.GOOD))
            coordinator.saveManualEntry(VocabularyCaptureInput(word = "resilient", meaningZh = "有韌性的"))
            val beforeCalls = transactionRunner.calls

            val updated = coordinator.submitFlashcardReview("  Resilient! ", FlashcardRating.GOOD)
            assertEquals(beforeCalls + 1, transactionRunner.calls)
            assertEquals(MasteryState.LEARNING, updated?.masteryState)
            assertEquals(3, updated?.intervalDays)
            assertEquals("2027-01-05", updated?.nextReviewDate)
        }

    @Test
    fun recordQuizEncountersNormalizesKeysAndNeverPromotesMasteryOrReviewDate() =
        runTest {
            coordinator.saveManualEntry(VocabularyCaptureInput(word = "ubiquitous", meaningZh = "無所不在的"))
            coordinator.saveManualEntry(VocabularyCaptureInput(word = "ephemeral", meaningZh = "短暫的"))

            coordinator.recordQuizEncounters(
                mapOf(
                    "  Ubiquitous! " to true,
                    "EPHEMERAL" to false,
                    "not-in-bank" to true,
                    "!!!" to true,
                ),
            )

            val ubiquitous = repository.getByNormalizedWord("ubiquitous")!!
            assertEquals(1, ubiquitous.contextEncounterCount)
            assertEquals(1, ubiquitous.contextCorrectCount)
            assertEquals(MasteryState.UNFAMILIAR, ubiquitous.masteryState)
            assertEquals("2027-01-02", ubiquitous.nextReviewDate)

            val ephemeral = repository.getByNormalizedWord("ephemeral")!!
            assertEquals(1, ephemeral.contextEncounterCount)
            assertEquals(0, ephemeral.contextCorrectCount)
            assertEquals(MasteryState.UNFAMILIAR, ephemeral.masteryState)
            assertEquals("2027-01-02", ephemeral.nextReviewDate)
            assertEquals(2, repository.getAll().size)
        }

    @Test
    fun selectDueWordsForQuizUsesTodayAndCapsAtLimit() =
        runTest {
            (1..7).forEach { i ->
                repository.upsert(
                    VocabularyEntry(
                        normalizedWord = "word$i",
                        displayWord = "word$i",
                        masteryState = if (i <= 4) MasteryState.UNFAMILIAR else MasteryState.LEARNING,
                        lookupStatus = LookupStatus.READY,
                        intervalDays = 1,
                        nextReviewDate = "2027-01-01",
                        unfamiliarMarkCount = i,
                        createdAt = 100L,
                        updatedAt = 100L,
                    ),
                )
            }

            val selected = coordinator.selectDueWordsForQuiz()
            assertEquals(5, selected.size)
            assertEquals(
                listOf("word4", "word3", "word2", "word1", "word7"),
                selected.map { it.normalizedWord },
            )
        }

    private class RecordingTransactionRunner : TransactionRunner {
        var calls: Int = 0

        override suspend fun <T> runInTransaction(block: suspend () -> T): T {
            calls++
            return block()
        }
    }

    private class FakeVocabularyRepository : VocabularyRepository {
        private val state = MutableStateFlow<List<VocabularyEntry>>(emptyList())

        override fun observeAll(): Flow<List<VocabularyEntry>> = state

        override suspend fun getAll(): List<VocabularyEntry> = state.value

        override suspend fun getByNormalizedWord(normalizedWord: String): VocabularyEntry? =
            state.value.firstOrNull { it.normalizedWord == normalizedWord }

        override suspend fun upsert(entry: VocabularyEntry) {
            state.value = state.value.filterNot { it.normalizedWord == entry.normalizedWord } + entry
        }

        override suspend fun upsertAll(entries: List<VocabularyEntry>) {
            val map = state.value.associateBy { it.normalizedWord }.toMutableMap()
            entries.forEach { map[it.normalizedWord] = it }
            state.value = map.values.toList()
        }

        override suspend fun deleteByNormalizedWord(normalizedWord: String) {
            state.value = state.value.filterNot { it.normalizedWord == normalizedWord }
        }

        override suspend fun deleteAll() {
            state.value = emptyList()
        }
    }
}
