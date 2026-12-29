package com.dailydraft.app.domain.review

import com.dailydraft.app.domain.model.GrammarCorrection
import javax.inject.Inject

enum class DegradedAnchorCause {
    EMPTY_EXCERPT,
    NOT_FOUND,
    AMBIGUOUS_MATCH,
    OVERLAPPING_RANGE,
}

sealed interface AnchorResolution {
    data class Anchored(
        val startInclusive: Int,
        val endExclusive: Int,
    ) : AnchorResolution

    data class ListOnlyFallback(
        val cause: DegradedAnchorCause,
    ) : AnchorResolution
}

data class ResolvedGrammarCorrection(
    val index: Int,
    val correction: GrammarCorrection,
    val resolution: AnchorResolution,
)

class CorrectionAnchorResolver
    @Inject
    constructor(
        private val degradedEventLogger: DegradedEventLogger,
    ) {
        fun resolveAll(
            snapshot: String,
            corrections: List<GrammarCorrection>,
        ): List<ResolvedGrammarCorrection> {
            val occupiedRanges = mutableListOf<IntRange>()
            return corrections.mapIndexed { index, correction ->
                val resolution =
                    resolveOne(
                        snapshot = snapshot,
                        correction = correction,
                        index = index,
                        occupiedRanges = occupiedRanges,
                    )
                ResolvedGrammarCorrection(
                    index = index,
                    correction = correction,
                    resolution = resolution,
                )
            }
        }

        private fun resolveOne(
            snapshot: String,
            correction: GrammarCorrection,
            index: Int,
            occupiedRanges: MutableList<IntRange>,
        ): AnchorResolution {
            val excerpt = correction.originalExcerpt
            if (excerpt.isBlank()) {
                return logAndFallback(
                    cause = DegradedAnchorCause.EMPTY_EXCERPT,
                    index = index,
                    excerptLength = excerpt.length,
                )
            }

            val candidateRange =
                verifiedOffsetRange(snapshot, correction)
                    ?: when (val uniqueMatch = findUniqueMatch(snapshot, excerpt)) {
                        is UniqueMatchResult.Found -> {
                            uniqueMatch.range
                        }

                        UniqueMatchResult.NotFound -> {
                            return logAndFallback(
                                cause = DegradedAnchorCause.NOT_FOUND,
                                index = index,
                                excerptLength = excerpt.length,
                            )
                        }

                        is UniqueMatchResult.Ambiguous -> {
                            return logAndFallback(
                                cause = DegradedAnchorCause.AMBIGUOUS_MATCH,
                                index = index,
                                excerptLength = excerpt.length,
                                extra = " matchCount=${uniqueMatch.matchCount}",
                            )
                        }
                    }

            val overlapsExisting =
                occupiedRanges.any { existing ->
                    candidateRange.first <= existing.last && existing.first <= candidateRange.last
                }
            if (overlapsExisting) {
                return logAndFallback(
                    cause = DegradedAnchorCause.OVERLAPPING_RANGE,
                    index = index,
                    excerptLength = excerpt.length,
                )
            }

            occupiedRanges.add(candidateRange)
            return AnchorResolution.Anchored(
                startInclusive = candidateRange.first,
                endExclusive = candidateRange.last + 1,
            )
        }

        private fun verifiedOffsetRange(
            snapshot: String,
            correction: GrammarCorrection,
        ): IntRange? {
            val start = correction.startOffset ?: return null
            val end = correction.endOffset ?: return null
            if (start < 0 || end > snapshot.length || start >= end) {
                return null
            }
            if (snapshot.substring(start, end) != correction.originalExcerpt) {
                return null
            }
            return start until end
        }

        private fun findUniqueMatch(
            snapshot: String,
            excerpt: String,
        ): UniqueMatchResult {
            var searchFrom = 0
            var firstMatch = -1
            var count = 0
            while (searchFrom <= snapshot.length - excerpt.length) {
                val found = snapshot.indexOf(excerpt, startIndex = searchFrom, ignoreCase = false)
                if (found < 0) break
                if (count == 0) {
                    firstMatch = found
                }
                count++
                if (count >= 2) {
                    return UniqueMatchResult.Ambiguous(matchCount = count)
                }
                searchFrom = found + 1
            }
            return when (count) {
                0 -> UniqueMatchResult.NotFound
                1 -> UniqueMatchResult.Found(firstMatch until (firstMatch + excerpt.length))
                else -> UniqueMatchResult.Ambiguous(matchCount = count)
            }
        }

        private fun logAndFallback(
            cause: DegradedAnchorCause,
            index: Int,
            excerptLength: Int,
            extra: String = "",
        ): AnchorResolution.ListOnlyFallback {
            degradedEventLogger.warn(
                TAG,
                "status=\"DEGRADED\" component=\"CorrectionAnchorResolver\" cause=\"${cause.name}\" index=$index excerptLength=$excerptLength$extra",
            )
            return AnchorResolution.ListOnlyFallback(cause)
        }

        private sealed interface UniqueMatchResult {
            data class Found(
                val range: IntRange,
            ) : UniqueMatchResult

            data object NotFound : UniqueMatchResult

            data class Ambiguous(
                val matchCount: Int,
            ) : UniqueMatchResult
        }

        companion object {
            const val TAG: String = "DailyDraft"
        }
    }
