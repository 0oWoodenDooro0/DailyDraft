package com.dailydraft.app.domain.model

data class WritingMilestoneState(
    val wordCount: Int,
    val task1Reached: Boolean,
    val task2Reached: Boolean,
    val task1Progress: Float,
    val task2Progress: Float,
    val nextMilestoneWords: Int?,
    val wordsToNextMilestone: Int,
)

object WritingMilestone {
    const val TASK_1_WORDS: Int = 150
    const val TASK_2_WORDS: Int = 250

    fun evaluate(rawWordCount: Int): WritingMilestoneState {
        val count = rawWordCount.coerceAtLeast(0)
        val task1Reached = count >= TASK_1_WORDS
        val task2Reached = count >= TASK_2_WORDS
        val nextMilestone =
            when {
                !task1Reached -> TASK_1_WORDS
                !task2Reached -> TASK_2_WORDS
                else -> null
            }
        val wordsRemaining = if (nextMilestone != null) nextMilestone - count else 0
        return WritingMilestoneState(
            wordCount = count,
            task1Reached = task1Reached,
            task2Reached = task2Reached,
            task1Progress = (count.toFloat() / TASK_1_WORDS).coerceIn(0f, 1f),
            task2Progress = (count.toFloat() / TASK_2_WORDS).coerceIn(0f, 1f),
            nextMilestoneWords = nextMilestone,
            wordsToNextMilestone = wordsRemaining,
        )
    }
}
