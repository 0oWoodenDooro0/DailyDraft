package com.dailydraft.app.ui.journal

import com.dailydraft.app.domain.model.DiaryEntry

data class JournalUiState(
    val entries: List<DiaryEntry> = emptyList(),
    val todayDraft: DiaryEntry? = null,
    val isLoading: Boolean = true,
)
