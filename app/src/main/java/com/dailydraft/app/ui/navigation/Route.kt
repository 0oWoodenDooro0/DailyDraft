package com.dailydraft.app.ui.navigation

import kotlinx.serialization.Serializable

sealed interface Route {
    @Serializable
    data object Journal : Route

    @Serializable
    data object Vocab : Route

    @Serializable
    data object Insights : Route

    @Serializable
    data object Settings : Route

    @Serializable
    data class Editor(
        val entryId: Long? = null,
    ) : Route

    @Serializable
    data class Review(
        val entryId: Long,
        val reviewId: Long? = null,
        val requestedDepth: String? = null,
    ) : Route
}
