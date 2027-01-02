package com.dailydraft.app.ui.navigation

import kotlinx.serialization.Serializable

sealed interface Route {
    @Serializable
    data object Today : Route

    @Serializable
    data object Vocab : Route

    @Serializable
    data object History : Route

    @Serializable
    data object Settings : Route

    @Serializable
    data class HistoryDetail(
        val dateKey: String,
    ) : Route
}
