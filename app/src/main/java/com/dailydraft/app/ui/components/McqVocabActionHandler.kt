package com.dailydraft.app.ui.components

import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.McqKeyVocabulary
import com.dailydraft.app.domain.model.VocabularyEntry
import com.dailydraft.app.domain.quiz.QuestionVocabCaptureResult
import com.dailydraft.app.domain.quiz.QuestionVocabularyCoordinator
import com.dailydraft.app.domain.vocab.VocabularyEnrichmentResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

data class McqVocabActions(
    val bankedEntriesByKey: Map<String, VocabularyEntry> = emptyMap(),
    val onToggleKeyVocab: (questionIndex: Int, vocab: McqKeyVocabulary) -> Unit = { _, _ -> },
    val onToggleCustomWord: (questionIndex: Int, rawWord: String) -> Unit = { _, _ -> },
    val onMarkWordsUnfamiliar: (questionIndex: Int, words: List<String>) -> Unit = { _, _ -> },
    val onDismissFeedback: () -> Unit = {},
)

class McqVocabActionHandler(
    private val scope: CoroutineScope,
    private val questionVocabularyCoordinator: QuestionVocabularyCoordinator,
    private val currentDateKey: () -> String?,
    private val onQuizUpdated: (DailyQuiz) -> Unit,
    private val onFeedback: (String?) -> Unit,
) {
    fun toggleKeyVocab(
        questionIndex: Int,
        vocab: McqKeyVocabulary,
    ) {
        val dateKey = currentDateKey() ?: return
        scope.launch {
            val result =
                questionVocabularyCoordinator.toggleQuestionUnfamiliarWord(
                    dateKey = dateKey,
                    questionIndex = questionIndex,
                    rawWord = vocab.word,
                    keyVocabHint = vocab,
                )
            applyResult(result)
        }
    }

    fun toggleCustomWord(
        questionIndex: Int,
        rawWord: String,
    ) {
        val dateKey = currentDateKey() ?: return
        scope.launch {
            val result =
                questionVocabularyCoordinator.toggleQuestionUnfamiliarWord(
                    dateKey = dateKey,
                    questionIndex = questionIndex,
                    rawWord = rawWord,
                )
            applyResult(result)
        }
    }

    fun markWordsUnfamiliar(
        questionIndex: Int,
        words: List<String>,
    ) {
        val dateKey = currentDateKey() ?: return
        if (words.isEmpty()) return
        scope.launch {
            val result =
                questionVocabularyCoordinator.markQuestionWordsUnfamiliar(
                    dateKey = dateKey,
                    questionIndex = questionIndex,
                    words = words,
                )
            applyResult(result)
        }
    }

    fun dismissFeedback() {
        onFeedback(null)
    }

    fun toActions(bankedEntriesByKey: Map<String, VocabularyEntry>): McqVocabActions =
        McqVocabActions(
            bankedEntriesByKey = bankedEntriesByKey,
            onToggleKeyVocab = ::toggleKeyVocab,
            onToggleCustomWord = ::toggleCustomWord,
            onMarkWordsUnfamiliar = ::markWordsUnfamiliar,
            onDismissFeedback = ::dismissFeedback,
        )

    private fun applyResult(result: QuestionVocabCaptureResult) {
        result.quiz?.let(onQuizUpdated)
        formatVocabCaptureFeedback(result)?.let(onFeedback)
    }
}

internal fun formatVocabCaptureFeedback(result: QuestionVocabCaptureResult): String? {
    result.removedKey?.let { removed ->
        return "已移除「$removed」標記（單字庫紀錄保留）"
    }
    if (result.addedKeys.isEmpty()) return null
    val label =
        if (result.addedKeys.size == 1) {
            "「${result.addedKeys.first()}」"
        } else {
            "${result.addedKeys.size} 個生字"
        }
    return when (val enrichment = result.enrichmentResult) {
        null -> {
            "已收錄 $label 為不熟單字"
        }

        VocabularyEnrichmentResult.NothingPending -> {
            "已收錄 $label 為不熟單字"
        }

        VocabularyEnrichmentResult.MissingApiKey -> {
            "已收錄 $label（未設定 API Key，已標記待補釋義）"
        }

        is VocabularyEnrichmentResult.Failed -> {
            "已收錄 $label（目前無法查詢釋義，已標記待補釋義）"
        }

        is VocabularyEnrichmentResult.Completed -> {
            if (enrichment.remainingPendingCount == 0) {
                "已收錄 $label 並補齊釋義"
            } else {
                "已收錄 $label（尚有 ${enrichment.remainingPendingCount} 個待補釋義）"
            }
        }
    }
}
