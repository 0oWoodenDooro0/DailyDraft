package com.dailydraft.app.domain.vocab

import com.dailydraft.app.domain.model.MasteryStage
import com.dailydraft.app.domain.model.VocabularyItem
import java.time.LocalDate

object DailyPromptSelector {
    const val DEFAULT_PROMPT_LIMIT: Int = 3

    fun select(
        items: List<VocabularyItem>,
        date: LocalDate,
        swapIndex: Int = 0,
        limit: Int = DEFAULT_PROMPT_LIMIT,
    ): List<VocabularyItem> {
        if (limit <= 0 || items.isEmpty()) return emptyList()

        val eligible = items.filter { it.stage != MasteryStage.MASTERED }
        if (eligible.isEmpty()) return emptyList()

        val epochDay = date.toEpochDay()
        val ordered =
            eligible.sortedWith(
                compareBy<VocabularyItem>(
                    { it.practiceCount },
                    { it.lastPracticedAt ?: Long.MIN_VALUE },
                    { dailyStableHash(epochDay, it.id) },
                    { it.id },
                ),
            )

        if (ordered.size <= limit) return ordered

        val safeSwap = swapIndex.coerceAtLeast(0)
        val startIndex = (safeSwap * limit) % ordered.size
        return List(limit) { offset ->
            ordered[(startIndex + offset) % ordered.size]
        }
    }

    private fun dailyStableHash(
        epochDay: Long,
        itemId: Long,
    ): Long {
        var z = epochDay * -0x61c8864680b583ebL + itemId * -0x4498517a7b3558c5L
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }
}
