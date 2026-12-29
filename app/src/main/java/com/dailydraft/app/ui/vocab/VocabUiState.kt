package com.dailydraft.app.ui.vocab

import com.dailydraft.app.domain.model.MasteryStage
import com.dailydraft.app.domain.model.VocabularyItem

enum class VocabFilter(
    val label: String,
    val stage: MasteryStage?,
) {
    ALL("All", null),
    NEW("New", MasteryStage.NEW),
    PRACTICING("Practicing", MasteryStage.PRACTICING),
    MASTERED("Mastered", MasteryStage.MASTERED),
}

data class VocabUiState(
    val allItems: List<VocabularyItem> = emptyList(),
    val selectedFilter: VocabFilter = VocabFilter.ALL,
    val isLoading: Boolean = true,
) {
    val filteredItems: List<VocabularyItem>
        get() =
            selectedFilter.stage?.let { stage ->
                allItems.filter { it.stage == stage }
            } ?: allItems

    fun countFor(filter: VocabFilter): Int =
        filter.stage?.let { stage ->
            allItems.count { it.stage == stage }
        } ?: allItems.size
}
