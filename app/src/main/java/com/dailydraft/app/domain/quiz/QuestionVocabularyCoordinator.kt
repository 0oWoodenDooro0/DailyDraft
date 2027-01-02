package com.dailydraft.app.domain.quiz

import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.LookupStatus
import com.dailydraft.app.domain.model.McqKeyVocabulary
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.VocabularyCaptureInput
import com.dailydraft.app.domain.repository.DailyQuizRepository
import com.dailydraft.app.domain.review.TransactionRunner
import com.dailydraft.app.domain.vocab.NormalizedVocabularyWord
import com.dailydraft.app.domain.vocab.VocabularyBankCoordinator
import com.dailydraft.app.domain.vocab.VocabularyEnrichmentResult
import com.dailydraft.app.domain.vocab.VocabularyWordNormalizer
import com.dailydraft.app.domain.vocab.VocabularyWriteResult
import java.time.Clock

data class QuestionVocabCaptureResult(
    val quiz: DailyQuiz?,
    val addedKeys: List<String> = emptyList(),
    val removedKey: String? = null,
    val enrichmentResult: VocabularyEnrichmentResult? = null,
)

class QuestionVocabularyCoordinator(
    private val dailyQuizRepository: DailyQuizRepository,
    private val categoryDifficultyCoordinator: CategoryDifficultyCoordinator,
    private val vocabularyBankCoordinator: VocabularyBankCoordinator,
    private val transactionRunner: TransactionRunner,
    private val clock: Clock,
) {
    private fun todayDateKey(): String =
        clock
            .instant()
            .atZone(clock.zone)
            .toLocalDate()
            .toString()

    suspend fun toggleQuestionUnfamiliarWord(
        dateKey: String,
        questionIndex: Int,
        rawWord: String,
        keyVocabHint: McqKeyVocabulary? = null,
    ): QuestionVocabCaptureResult {
        val normalized =
            VocabularyWordNormalizer.normalize(rawWord)
                ?: return QuestionVocabCaptureResult(quiz = dailyQuizRepository.getByDate(dateKey))
        val txOutcome =
            transactionRunner.runInTransaction {
                applyToggleInTransaction(
                    dateKey = dateKey,
                    questionIndex = questionIndex,
                    normalized = normalized,
                    keyVocabHint = keyVocabHint,
                )
            }
        val enrichment =
            if (txOutcome.pendingLookupKeys.isNotEmpty()) {
                vocabularyBankCoordinator.enrichPendingLookups(txOutcome.pendingLookupKeys)
            } else {
                null
            }
        return QuestionVocabCaptureResult(
            quiz = txOutcome.quiz,
            addedKeys = txOutcome.addedKeys,
            removedKey = txOutcome.removedKey,
            enrichmentResult = enrichment,
        )
    }

    suspend fun markQuestionWordsUnfamiliar(
        dateKey: String,
        questionIndex: Int,
        words: List<String>,
    ): QuestionVocabCaptureResult {
        val normalizedWords =
            words
                .mapNotNull { VocabularyWordNormalizer.normalize(it) }
                .distinctBy { it.normalizedKey }
        if (normalizedWords.isEmpty()) {
            return QuestionVocabCaptureResult(quiz = dailyQuizRepository.getByDate(dateKey))
        }
        val txOutcome =
            transactionRunner.runInTransaction {
                applyBatchMarkInTransaction(
                    dateKey = dateKey,
                    questionIndex = questionIndex,
                    normalizedWords = normalizedWords,
                )
            }
        val enrichment =
            if (txOutcome.pendingLookupKeys.isNotEmpty()) {
                vocabularyBankCoordinator.enrichPendingLookups(txOutcome.pendingLookupKeys)
            } else {
                null
            }
        return QuestionVocabCaptureResult(
            quiz = txOutcome.quiz,
            addedKeys = txOutcome.addedKeys,
            enrichmentResult = enrichment,
        )
    }

    private suspend fun applyToggleInTransaction(
        dateKey: String,
        questionIndex: Int,
        normalized: NormalizedVocabularyWord,
        keyVocabHint: McqKeyVocabulary?,
    ): TxOutcome {
        val quiz = dailyQuizRepository.getByDate(dateKey) ?: return TxOutcome(quiz = null)
        val targetPos = quiz.questions.indexOfFirst { it.index == questionIndex }
        if (targetPos < 0) return TxOutcome(quiz = quiz)
        val question = quiz.questions[targetPos]
        val existingKeyIndex =
            question.unfamiliarWords.indexOfFirst {
                (VocabularyWordNormalizer.normalizeKey(it) ?: it.lowercase()) == normalized.normalizedKey
            }
        return if (existingKeyIndex >= 0) {
            val updatedWords =
                question.unfamiliarWords.filterNot {
                    (VocabularyWordNormalizer.normalizeKey(it) ?: it.lowercase()) == normalized.normalizedKey
                }
            val updatedQuiz = replaceQuestionUnfamiliarWords(quiz, targetPos, updatedWords)
            dailyQuizRepository.upsert(updatedQuiz)
            TxOutcome(quiz = updatedQuiz, removedKey = normalized.normalizedKey)
        } else {
            val updatedWords = question.unfamiliarWords + normalized.normalizedKey
            val updatedQuiz = replaceQuestionUnfamiliarWords(quiz, targetPos, updatedWords)
            dailyQuizRepository.upsert(updatedQuiz)
            val resolvedHint = keyVocabHint ?: findKeyVocabHint(question, normalized.normalizedKey)
            val isPending =
                captureWordInBank(
                    quiz = updatedQuiz,
                    question = question,
                    normalized = normalized,
                    keyVocabHint = resolvedHint,
                )
            categoryDifficultyCoordinator.revertVocabularyStepUpForQuizIfNeeded(
                quiz = updatedQuiz,
                questionCategory = question.category,
                todayDateKey = todayDateKey(),
            )
            TxOutcome(
                quiz = updatedQuiz,
                addedKeys = listOf(normalized.normalizedKey),
                pendingLookupKeys = if (isPending) setOf(normalized.normalizedKey) else emptySet(),
            )
        }
    }

    private suspend fun applyBatchMarkInTransaction(
        dateKey: String,
        questionIndex: Int,
        normalizedWords: List<NormalizedVocabularyWord>,
    ): TxOutcome {
        val quiz = dailyQuizRepository.getByDate(dateKey) ?: return TxOutcome(quiz = null)
        val targetPos = quiz.questions.indexOfFirst { it.index == questionIndex }
        if (targetPos < 0) return TxOutcome(quiz = quiz)
        val question = quiz.questions[targetPos]
        val existingKeys =
            question.unfamiliarWords
                .map { VocabularyWordNormalizer.normalizeKey(it) ?: it.lowercase() }
                .toMutableSet()
        val updatedWords = question.unfamiliarWords.toMutableList()
        val addedKeys = mutableListOf<String>()
        val pendingLookupKeys = linkedSetOf<String>()

        normalizedWords.forEach { word ->
            if (existingKeys.add(word.normalizedKey)) {
                updatedWords.add(word.normalizedKey)
                addedKeys.add(word.normalizedKey)
            }
        }
        if (addedKeys.isEmpty()) return TxOutcome(quiz = quiz)

        val updatedQuiz = replaceQuestionUnfamiliarWords(quiz, targetPos, updatedWords)
        dailyQuizRepository.upsert(updatedQuiz)

        val keyVocabByKey =
            question.keyVocabulary
                .mapNotNull { kv -> VocabularyWordNormalizer.normalizeKey(kv.word)?.let { it to kv } }
                .toMap()
        val wordsByKey = normalizedWords.associateBy { it.normalizedKey }
        addedKeys.forEach { key ->
            val word = wordsByKey.getValue(key)
            val isPending =
                captureWordInBank(
                    quiz = updatedQuiz,
                    question = question,
                    normalized = word,
                    keyVocabHint = keyVocabByKey[key],
                )
            if (isPending) pendingLookupKeys.add(key)
        }
        categoryDifficultyCoordinator.revertVocabularyStepUpForQuizIfNeeded(
            quiz = updatedQuiz,
            questionCategory = question.category,
            todayDateKey = todayDateKey(),
        )
        return TxOutcome(
            quiz = updatedQuiz,
            addedKeys = addedKeys,
            pendingLookupKeys = pendingLookupKeys,
        )
    }

    private suspend fun captureWordInBank(
        quiz: DailyQuiz,
        question: McqQuestion,
        normalized: NormalizedVocabularyWord,
        keyVocabHint: McqKeyVocabulary?,
    ): Boolean {
        val input =
            VocabularyCaptureInput(
                word = keyVocabHint?.word?.takeIf { it.isNotBlank() } ?: normalized.displayWord,
                partOfSpeech = keyVocabHint?.partOfSpeech.orEmpty(),
                meaningZh = keyVocabHint?.meaningZh.orEmpty(),
                collocationOrExample = keyVocabHint?.collocationOrExample.orEmpty(),
                sourceDateKey = quiz.dateKey,
                sourceQuestionIndex = question.index,
                sourceContextSentence = buildContextSentence(question),
            )
        val writeResult = vocabularyBankCoordinator.markWordUnfamiliar(input)
        return writeResult is VocabularyWriteResult.Saved &&
            writeResult.entry.lookupStatus == LookupStatus.PENDING
    }

    private fun replaceQuestionUnfamiliarWords(
        quiz: DailyQuiz,
        targetPos: Int,
        updatedWords: List<String>,
    ): DailyQuiz {
        val updatedQuestions =
            quiz.questions.toMutableList().apply {
                this[targetPos] = this[targetPos].copy(unfamiliarWords = updatedWords)
            }
        return quiz.copy(questions = updatedQuestions)
    }

    private fun findKeyVocabHint(
        question: McqQuestion,
        normalizedKey: String,
    ): McqKeyVocabulary? =
        question.keyVocabulary.firstOrNull {
            VocabularyWordNormalizer.normalizeKey(it.word) == normalizedKey
        }

    private fun buildContextSentence(question: McqQuestion): String? =
        question.stem.trim().takeIf { it.isNotEmpty() }
            ?: question.passage?.trim()?.takeIf { it.isNotEmpty() }

    private data class TxOutcome(
        val quiz: DailyQuiz?,
        val addedKeys: List<String> = emptyList(),
        val removedKey: String? = null,
        val pendingLookupKeys: Set<String> = emptySet(),
    )
}
