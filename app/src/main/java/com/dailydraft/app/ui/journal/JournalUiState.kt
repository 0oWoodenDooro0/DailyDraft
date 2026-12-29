package com.dailydraft.app.ui.journal

import com.dailydraft.app.domain.journal.JournalFilter
import com.dailydraft.app.domain.model.DiaryEntry

data class JournalUiState(
    /** Entries visible after applying the active search/filter. */
    val entries: List<DiaryEntry> = emptyList(),
    /** Unfiltered entry count, used to distinguish "no entries" from "no matches". */
    val totalEntryCount: Int = 0,
    val todayDraft: DiaryEntry? = null,
    val isLoading: Boolean = true,
    val filter: JournalFilter = JournalFilter.Empty,
) {
    val hasActiveFilters: Boolean get() = filter.isActive
    val hasNoMatches: Boolean
        get() = !isLoading && totalEntryCount > 0 && entries.isEmpty()
}
