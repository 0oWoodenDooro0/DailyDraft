package com.dailydraft.app.domain.model

data class Review(
    val id: Long = 0L,
    val entryId: Long,
    val reviewedTextSnapshot: String,
    val depth: ReviewDepth,
    val modelId: String,
    val grammarBand: Double,
    val lexicalBand: Double,
    val corrections: List<GrammarCorrection>,
    val vocabularyUpgrades: List<VocabularyUpgrade>,
    val naturalRewrite: String,
    val dailyFocus: String,
    val createdAt: Long,
)

fun Iterable<Review>.latestReviewByEntryId(): Map<Long, Review> =
    groupBy { it.entryId }
        .mapValues { (_, entryReviews) ->
            entryReviews.maxWith(compareBy<Review> { it.createdAt }.thenBy { it.id })
        }
