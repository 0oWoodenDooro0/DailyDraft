package com.dailydraft.app.ui.history

import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.DailyResultSummary

sealed interface HistoryDetailLoadState {
    data object Loading : HistoryDetailLoadState

    data object NotFound : HistoryDetailLoadState

    data class Ready(
        val quiz: DailyQuiz,
        val dailyResultSummary: DailyResultSummary? = null,
    ) : HistoryDetailLoadState
}

data class HistoryDetailUiState(
    val dateKey: String = "",
    val loadState: HistoryDetailLoadState = HistoryDetailLoadState.Loading,
)
