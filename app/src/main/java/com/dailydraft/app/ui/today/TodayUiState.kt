package com.dailydraft.app.ui.today

import com.dailydraft.app.domain.model.CategoryDifficultySnapshot
import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.DailyResultSummary
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.model.VocabularyEntry

sealed interface TodayLoadState {
    data object Loading : TodayLoadState

    data object MissingApiKey : TodayLoadState

    data class Error(
        val message: String,
        val isTransient: Boolean,
    ) : TodayLoadState

    data class Ready(
        val quiz: DailyQuiz,
    ) : TodayLoadState
}

data class TodayUiState(
    val dateKey: String = "",
    val targetBand: TargetBand = TargetBand.BAND_7_5,
    val loadState: TodayLoadState = TodayLoadState.Loading,
    val dailyResultSummary: DailyResultSummary? = null,
    val categoryDifficultySnapshot: CategoryDifficultySnapshot? = null,
    val currentStepIndex: Int = 0,
    val isShowingSummary: Boolean = false,
    val translationDraft: String = "",
    val isEvaluatingTranslation: Boolean = false,
    val isRegenerating: Boolean = false,
    val translationErrorMessage: String? = null,
    val actionErrorMessage: String? = null,
    val showRegenerateConfirmDialog: Boolean = false,
    val bankedEntriesByKey: Map<String, VocabularyEntry> = emptyMap(),
    val vocabFeedbackMessage: String? = null,
) {
    val quiz: DailyQuiz?
        get() = (loadState as? TodayLoadState.Ready)?.quiz

    val translationStepIndex: Int
        get() = quiz?.questions?.size ?: DEFAULT_TRANSLATION_STEP_INDEX

    val currentQuestion: McqQuestion?
        get() = quiz?.questions?.getOrNull(currentStepIndex)

    val isOnTranslationStep: Boolean
        get() = quiz != null && currentStepIndex == translationStepIndex

    val hasProgress: Boolean
        get() {
            val activeQuiz = quiz ?: return false
            return activeQuiz.answeredMcqCount > 0 ||
                translationDraft.isNotBlank() ||
                activeQuiz.translationAnswer.isNotBlank()
        }

    val canRegenerate: Boolean
        get() = quiz?.let { !it.isCompleted } == true

    companion object {
        const val DEFAULT_TRANSLATION_STEP_INDEX = 10
    }
}
