package com.dailydraft.app.ui.insights

import com.dailydraft.app.domain.digest.WeeklyMistakeDigest
import com.dailydraft.app.domain.progress.ProgressOverview
import java.time.ZoneId

data class InsightsUiState(
    val overview: ProgressOverview = ProgressOverview(),
    val isLoading: Boolean = true,
    val zoneId: ZoneId = ZoneId.systemDefault(),
    val digests: List<WeeklyMistakeDigest> = emptyList(),
    val selectedDigestId: Long? = null,
    val isGeneratingDigest: Boolean = false,
    val digestMessage: String? = null,
    val isDigestMessageDegraded: Boolean = false,
) {
    val selectedDigest: WeeklyMistakeDigest?
        get() = digests.firstOrNull { it.id == selectedDigestId } ?: digests.firstOrNull()
}
