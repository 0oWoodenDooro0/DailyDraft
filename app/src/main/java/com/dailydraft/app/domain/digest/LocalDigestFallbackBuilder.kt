package com.dailydraft.app.domain.digest

import com.dailydraft.app.domain.model.GrammarCorrection
import java.util.Locale

object LocalDigestFallbackBuilder {
    const val MAX_PATTERNS = 3
    const val MAX_EXAMPLES_PER_PATTERN = 3
    private const val DEFAULT_CATEGORY = "General"

    fun build(
        corrections: List<GrammarCorrection>,
        windowStartMillis: Long,
        windowEndMillis: Long,
        sourceEntryCount: Int,
        createdAt: Long,
    ): WeeklyMistakeDigest {
        val grouped =
            corrections.groupBy { correction ->
                correction.category
                    .trim()
                    .ifEmpty { DEFAULT_CATEGORY }
                    .lowercase(Locale.ROOT)
            }

        val patterns =
            grouped.entries
                .sortedWith(
                    compareByDescending<Map.Entry<String, List<GrammarCorrection>>> { it.value.size }
                        .thenBy { it.key },
                ).take(MAX_PATTERNS)
                .map { (_, items) ->
                    val displayCategory =
                        items
                            .first()
                            .category
                            .trim()
                            .ifEmpty { DEFAULT_CATEGORY }
                    val count = items.size
                    val timeWord = if (count == 1) "time" else "times"
                    val examples =
                        items
                            .map { c -> "\"${c.originalExcerpt.trim()}\" → \"${c.correctedText.trim()}\"" }
                            .distinct()
                            .take(MAX_EXAMPLES_PER_PATTERN)

                    MistakePattern(
                        title = displayCategory,
                        category = displayCategory,
                        occurrenceCount = count,
                        summary = "Appeared $count $timeWord in the past 7 days (offline frequency summary).",
                        examples = examples,
                        practiceSentences = emptyList(),
                    )
                }

        return WeeklyMistakeDigest(
            id = 0L,
            windowStartMillis = windowStartMillis,
            windowEndMillis = windowEndMillis,
            sourceEntryCount = sourceEntryCount,
            sourceCorrectionCount = corrections.size,
            isAiGenerated = false,
            modelId = null,
            patterns = patterns,
            createdAt = createdAt,
        )
    }
}
