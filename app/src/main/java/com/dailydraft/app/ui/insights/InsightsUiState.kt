package com.dailydraft.app.ui.insights

import com.dailydraft.app.domain.progress.ProgressOverview
import java.time.ZoneId

data class InsightsUiState(
    val overview: ProgressOverview = ProgressOverview(),
    val isLoading: Boolean = true,
    val zoneId: ZoneId = ZoneId.systemDefault(),
)
