package com.dailydraft.app.ui.editor

import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.model.VocabularyItem
import com.dailydraft.app.domain.model.WritingMilestone
import com.dailydraft.app.domain.model.WritingMilestoneState

enum class SaveState {
    IDLE,
    SAVING,
    SAVED,
}

data class EditorUiState(
    val entryId: Long? = null,
    val body: String = "",
    val wordCount: Int = 0,
    val milestone: WritingMilestoneState = WritingMilestone.evaluate(0),
    val reviewStatus: ReviewStatus = ReviewStatus.DRAFT,
    val createdAtMillis: Long = 0L,
    val lastSavedAtMillis: Long? = null,
    val saveState: SaveState = SaveState.IDLE,
    val isLoading: Boolean = true,
    val hasUnsavedChanges: Boolean = false,
    val dailyPromptItems: List<VocabularyItem> = emptyList(),
    val canSwapDailyPrompt: Boolean = false,
)
