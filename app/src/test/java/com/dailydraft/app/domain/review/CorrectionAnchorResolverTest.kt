package com.dailydraft.app.domain.review

import com.dailydraft.app.domain.model.GrammarCorrection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CorrectionAnchorResolverTest {
    private class RecordingDegradedLogger : DegradedEventLogger {
        data class Entry(
            val tag: String,
            val message: String,
        )

        val entries = mutableListOf<Entry>()

        override fun warn(
            tag: String,
            message: String,
        ) {
            entries.add(Entry(tag = tag, message = message))
        }
    }

    @Test
    fun exactVerifiedOffsetsResolveToAnchoredRangeWithoutLogging() {
        val logger = RecordingDegradedLogger()
        val resolver = CorrectionAnchorResolver(logger)
        val snapshot = "Yesterday I go to the park."
        val correction =
            GrammarCorrection(
                startOffset = 12,
                endOffset = 14,
                originalExcerpt = "go",
                correctedText = "went",
                category = "verb tense",
                explanation = "Use past tense for completed past events.",
            )

        val resolved = resolver.resolveAll(snapshot, listOf(correction))

        assertEquals(1, resolved.size)
        assertEquals(AnchorResolution.Anchored(startInclusive = 12, endExclusive = 14), resolved[0].resolution)
        assertTrue(logger.entries.isEmpty())
    }

    @Test
    fun shiftedOffsetsFallBackToUniqueCaseSensitiveMatchWithoutLogging() {
        val logger = RecordingDegradedLogger()
        val resolver = CorrectionAnchorResolver(logger)
        val snapshot = "I enjoy reading book every evening."
        val correction =
            GrammarCorrection(
                startOffset = 2,
                endOffset = 6,
                originalExcerpt = "book",
                correctedText = "books",
                category = "plural noun",
                explanation = "Use plural noun for general reading.",
            )

        val resolved = resolver.resolveAll(snapshot, listOf(correction))

        assertEquals(AnchorResolution.Anchored(startInclusive = 16, endExclusive = 20), resolved[0].resolution)
        assertTrue(logger.entries.isEmpty())
    }

    @Test
    fun outOfBoundsOffsetsFallBackToUniqueMatchWhenExcerptExistsOnce() {
        val logger = RecordingDegradedLogger()
        val resolver = CorrectionAnchorResolver(logger)
        val snapshot = "She walk slowly."
        val correction =
            GrammarCorrection(
                startOffset = -5,
                endOffset = 999,
                originalExcerpt = "walk",
                correctedText = "walks",
                category = "subject-verb agreement",
                explanation = "Third-person singular takes -s.",
            )

        val resolved = resolver.resolveAll(snapshot, listOf(correction))

        assertEquals(AnchorResolution.Anchored(startInclusive = 4, endExclusive = 8), resolved[0].resolution)
        assertTrue(logger.entries.isEmpty())
    }

    @Test
    fun nullOffsetsResolveViaUniqueMatch() {
        val logger = RecordingDegradedLogger()
        val resolver = CorrectionAnchorResolver(logger)
        val snapshot = "He depend on coffee."
        val correction =
            GrammarCorrection(
                startOffset = null,
                endOffset = null,
                originalExcerpt = "depend",
                correctedText = "depends",
                category = "subject-verb agreement",
                explanation = "Add -s for third-person singular.",
            )

        val resolved = resolver.resolveAll(snapshot, listOf(correction))

        assertEquals(AnchorResolution.Anchored(startInclusive = 3, endExclusive = 9), resolved[0].resolution)
        assertTrue(logger.entries.isEmpty())
    }

    @Test
    fun ambiguousDuplicateExcerptFallsBackToListOnlyAndLogsDegraded() {
        val logger = RecordingDegradedLogger()
        val resolver = CorrectionAnchorResolver(logger)
        val snapshot = "I go home and then I go to sleep."
        val correction =
            GrammarCorrection(
                startOffset = null,
                endOffset = null,
                originalExcerpt = "go",
                correctedText = "went",
                category = "verb tense",
                explanation = "Use past tense consistently.",
            )

        val resolved = resolver.resolveAll(snapshot, listOf(correction))

        assertEquals(
            AnchorResolution.ListOnlyFallback(DegradedAnchorCause.AMBIGUOUS_MATCH),
            resolved[0].resolution,
        )
        assertEquals(1, logger.entries.size)
        val message = logger.entries.single().message
        assertTrue("Expected status=\"DEGRADED\" in: $message", message.contains("status=\"DEGRADED\""))
        assertTrue("Expected AMBIGUOUS_MATCH in: $message", message.contains("AMBIGUOUS_MATCH"))
    }

    @Test
    fun missingExcerptFallsBackToListOnlyAndLogsDegraded() {
        val logger = RecordingDegradedLogger()
        val resolver = CorrectionAnchorResolver(logger)
        val snapshot = "Today was sunny and warm."
        val correction =
            GrammarCorrection(
                startOffset = 0,
                endOffset = 5,
                originalExcerpt = "Yesterday",
                correctedText = "Today",
                category = "word choice",
                explanation = "Match the time expression.",
            )

        val resolved = resolver.resolveAll(snapshot, listOf(correction))

        assertEquals(
            AnchorResolution.ListOnlyFallback(DegradedAnchorCause.NOT_FOUND),
            resolved[0].resolution,
        )
        assertEquals(1, logger.entries.size)
        val message = logger.entries.single().message
        assertTrue(message.contains("status=\"DEGRADED\""))
        assertTrue(message.contains("NOT_FOUND"))
    }

    @Test
    fun emptyOrBlankExcerptFallsBackToListOnlyAndLogsDegraded() {
        val logger = RecordingDegradedLogger()
        val resolver = CorrectionAnchorResolver(logger)
        val snapshot = "A short diary sentence."
        val correction =
            GrammarCorrection(
                startOffset = 0,
                endOffset = 0,
                originalExcerpt = "   ",
                correctedText = "A",
                category = "article",
                explanation = "Check article usage.",
            )

        val resolved = resolver.resolveAll(snapshot, listOf(correction))

        assertEquals(
            AnchorResolution.ListOnlyFallback(DegradedAnchorCause.EMPTY_EXCERPT),
            resolved[0].resolution,
        )
        assertEquals(1, logger.entries.size)
        val message = logger.entries.single().message
        assertTrue(message.contains("status=\"DEGRADED\""))
        assertTrue(message.contains("EMPTY_EXCERPT"))
    }

    @Test
    fun overlappingSpanDegradesSecondCorrectionWithoutDroppingIt() {
        val logger = RecordingDegradedLogger()
        val resolver = CorrectionAnchorResolver(logger)
        val snapshot = "I went to a big city."
        val first =
            GrammarCorrection(
                startOffset = 10,
                endOffset = 20,
                originalExcerpt = "a big city",
                correctedText = "a bustling metropolis",
                category = "vocabulary",
                explanation = "More precise description.",
            )
        val second =
            GrammarCorrection(
                startOffset = 12,
                endOffset = 15,
                originalExcerpt = "big",
                correctedText = "large",
                category = "word choice",
                explanation = "Avoid overusing simple adjectives.",
            )

        val resolved = resolver.resolveAll(snapshot, listOf(first, second))

        assertEquals(2, resolved.size)
        assertEquals(AnchorResolution.Anchored(startInclusive = 10, endExclusive = 20), resolved[0].resolution)
        assertEquals(
            AnchorResolution.ListOnlyFallback(DegradedAnchorCause.OVERLAPPING_RANGE),
            resolved[1].resolution,
        )
        assertEquals(second, resolved[1].correction)
        assertEquals(1, logger.entries.size)
        val message = logger.entries.single().message
        assertTrue(message.contains("status=\"DEGRADED\""))
        assertTrue(message.contains("OVERLAPPING_RANGE"))
    }

    @Test
    fun overlappingSelfMatchesCountAsAmbiguous() {
        val logger = RecordingDegradedLogger()
        val resolver = CorrectionAnchorResolver(logger)
        val snapshot = "aaa"
        val correction =
            GrammarCorrection(
                startOffset = null,
                endOffset = null,
                originalExcerpt = "aa",
                correctedText = "a",
                category = "spelling",
                explanation = "Remove repeated character.",
            )

        val resolved = resolver.resolveAll(snapshot, listOf(correction))

        assertEquals(
            AnchorResolution.ListOnlyFallback(DegradedAnchorCause.AMBIGUOUS_MATCH),
            resolved[0].resolution,
        )
        assertTrue(
            logger.entries
                .single()
                .message
                .contains("AMBIGUOUS_MATCH"),
        )
    }
}
