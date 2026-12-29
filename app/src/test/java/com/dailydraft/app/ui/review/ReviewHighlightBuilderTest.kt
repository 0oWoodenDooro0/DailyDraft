package com.dailydraft.app.ui.review

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.dailydraft.app.domain.model.GrammarCorrection
import com.dailydraft.app.domain.review.AnchorResolution
import com.dailydraft.app.domain.review.DegradedAnchorCause
import com.dailydraft.app.domain.review.ResolvedGrammarCorrection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewHighlightBuilderTest {
    private val highlightBg = Color(0xFFEEE8D5)
    private val highlightText = Color(0xFF3F3A32)
    private val selectedBg = Color(0xFFD6E4F0)
    private val selectedText = Color(0xFF102A43)

    private fun correction(excerpt: String = "excerpt") =
        GrammarCorrection(
            originalExcerpt = excerpt,
            correctedText = "fixed",
            category = "grammar",
            explanation = "explanation",
        )

    private fun build(
        snapshot: String,
        resolved: List<ResolvedGrammarCorrection>,
        selectedIndex: Int? = null,
        onSelect: (Int?) -> Unit = {},
    ) = buildHighlightedSnapshot(
        snapshot = snapshot,
        resolvedCorrections = resolved,
        selectedCorrectionIndex = selectedIndex,
        highlightBg = highlightBg,
        highlightText = highlightText,
        selectedBg = selectedBg,
        selectedText = selectedText,
        onSelectCorrection = onSelect,
    )

    @Test
    fun emptyAndListOnlyFallbackCorrectionsProducePlainTextWithNoLinks() {
        val snapshot = "Yesterday I go to work early."
        val emptyResult = build(snapshot = snapshot, resolved = emptyList())
        assertEquals(snapshot, emptyResult.text)
        assertTrue(emptyResult.getLinkAnnotations(0, emptyResult.length).isEmpty())

        val fallbackOnly =
            listOf(
                ResolvedGrammarCorrection(
                    index = 0,
                    correction = correction("missing"),
                    resolution = AnchorResolution.ListOnlyFallback(DegradedAnchorCause.NOT_FOUND),
                ),
                ResolvedGrammarCorrection(
                    index = 1,
                    correction = correction(""),
                    resolution = AnchorResolution.ListOnlyFallback(DegradedAnchorCause.EMPTY_EXCERPT),
                ),
            )
        val fallbackResult = build(snapshot = snapshot, resolved = fallbackOnly)
        assertEquals(snapshot, fallbackResult.text)
        assertTrue(fallbackResult.getLinkAnnotations(0, fallbackResult.length).isEmpty())
    }

    @Test
    fun singleAnchoredCorrectionPreservesTextAttachesTagAndInvokesCallback() {
        val snapshot = "Yesterday I go to work."
        val selected = mutableListOf<Int?>()
        val resolved =
            listOf(
                ResolvedGrammarCorrection(
                    index = 3,
                    correction = correction("go"),
                    resolution = AnchorResolution.Anchored(startInclusive = 12, endExclusive = 14),
                ),
            )

        val annotated =
            build(
                snapshot = snapshot,
                resolved = resolved,
                onSelect = { selected.add(it) },
            )

        assertEquals(snapshot, annotated.text)
        val links = annotated.getLinkAnnotations(0, annotated.length)
        assertEquals(1, links.size)
        val linkRange = links.single()
        assertEquals(12, linkRange.start)
        assertEquals(14, linkRange.end)

        val clickable = linkRange.item as LinkAnnotation.Clickable
        assertEquals("correction_3", clickable.tag)
        clickable.linkInteractionListener?.onClick(clickable)
        assertEquals(listOf<Int?>(3), selected)
    }

    @Test
    fun multipleUnsortedAnchoredCorrectionsPreserveTextAndInvokeMatchingCallbacks() {
        val snapshot = "Yesterday I go to the park and buyed coffee."
        val selected = mutableListOf<Int?>()
        val resolved =
            listOf(
                ResolvedGrammarCorrection(
                    index = 1,
                    correction = correction("buyed"),
                    resolution = AnchorResolution.Anchored(startInclusive = 31, endExclusive = 36),
                ),
                ResolvedGrammarCorrection(
                    index = 0,
                    correction = correction("go"),
                    resolution = AnchorResolution.Anchored(startInclusive = 12, endExclusive = 14),
                ),
                ResolvedGrammarCorrection(
                    index = 2,
                    correction = correction("missing"),
                    resolution = AnchorResolution.ListOnlyFallback(DegradedAnchorCause.NOT_FOUND),
                ),
            )

        val annotated =
            build(
                snapshot = snapshot,
                resolved = resolved,
                onSelect = { selected.add(it) },
            )

        assertEquals(snapshot, annotated.text)
        val links = annotated.getLinkAnnotations(0, annotated.length).sortedBy { it.start }
        assertEquals(2, links.size)

        val first = links[0].item as LinkAnnotation.Clickable
        val second = links[1].item as LinkAnnotation.Clickable
        assertEquals("correction_0", first.tag)
        assertEquals(12, links[0].start)
        assertEquals(14, links[0].end)
        assertEquals("correction_1", second.tag)
        assertEquals(31, links[1].start)
        assertEquals(36, links[1].end)

        second.linkInteractionListener?.onClick(second)
        first.linkInteractionListener?.onClick(first)
        assertEquals(listOf<Int?>(1, 0), selected)
    }

    @Test
    fun selectedAndUnselectedCorrectionsApplyExpectedStyles() {
        val snapshot = "I go there and buyed tea."
        val resolved =
            listOf(
                ResolvedGrammarCorrection(
                    index = 0,
                    correction = correction("go"),
                    resolution = AnchorResolution.Anchored(startInclusive = 2, endExclusive = 4),
                ),
                ResolvedGrammarCorrection(
                    index = 1,
                    correction = correction("buyed"),
                    resolution = AnchorResolution.Anchored(startInclusive = 15, endExclusive = 20),
                ),
            )

        val annotated =
            build(
                snapshot = snapshot,
                resolved = resolved,
                selectedIndex = 1,
            )

        assertEquals(snapshot, annotated.text)
        val links = annotated.getLinkAnnotations(0, annotated.length).sortedBy { it.start }
        assertEquals(2, links.size)

        val unselectedStyle = (links[0].item as LinkAnnotation.Clickable).styles?.style
        assertNotNull(unselectedStyle)
        assertEquals(highlightBg, unselectedStyle!!.background)
        assertEquals(highlightText, unselectedStyle.color)
        assertEquals(TextDecoration.Underline, unselectedStyle.textDecoration)
        assertEquals(FontWeight.Normal, unselectedStyle.fontWeight)

        val selectedStyle = (links[1].item as LinkAnnotation.Clickable).styles?.style
        assertNotNull(selectedStyle)
        assertEquals(selectedBg, selectedStyle!!.background)
        assertEquals(selectedText, selectedStyle.color)
        assertEquals(TextDecoration.Underline, selectedStyle.textDecoration)
        assertEquals(FontWeight.SemiBold, selectedStyle.fontWeight)
    }

    @Test
    fun invalidAndOverlappingRangesAreSkippedWithoutThrowingOrDroppingText() {
        val snapshot = "Alpha beta gamma delta."
        val resolved =
            listOf(
                ResolvedGrammarCorrection(
                    index = 0,
                    correction = correction("negative"),
                    resolution = AnchorResolution.Anchored(startInclusive = -2, endExclusive = 3),
                ),
                ResolvedGrammarCorrection(
                    index = 1,
                    correction = correction("empty"),
                    resolution = AnchorResolution.Anchored(startInclusive = 5, endExclusive = 5),
                ),
                ResolvedGrammarCorrection(
                    index = 2,
                    correction = correction("inverted"),
                    resolution = AnchorResolution.Anchored(startInclusive = 8, endExclusive = 6),
                ),
                ResolvedGrammarCorrection(
                    index = 3,
                    correction = correction("pastEnd"),
                    resolution = AnchorResolution.Anchored(startInclusive = 17, endExclusive = snapshot.length + 5),
                ),
                ResolvedGrammarCorrection(
                    index = 4,
                    correction = correction("Alpha beta"),
                    resolution = AnchorResolution.Anchored(startInclusive = 0, endExclusive = 10),
                ),
                ResolvedGrammarCorrection(
                    index = 5,
                    correction = correction("beta gamma"),
                    resolution = AnchorResolution.Anchored(startInclusive = 6, endExclusive = 16),
                ),
                ResolvedGrammarCorrection(
                    index = 6,
                    correction = correction("delta"),
                    resolution = AnchorResolution.Anchored(startInclusive = 17, endExclusive = 22),
                ),
            )

        val annotated = build(snapshot = snapshot, resolved = resolved)

        assertEquals(snapshot, annotated.text)
        val links = annotated.getLinkAnnotations(0, annotated.length).sortedBy { it.start }
        assertEquals(2, links.size)
        assertEquals("correction_4", (links[0].item as LinkAnnotation.Clickable).tag)
        assertEquals(0, links[0].start)
        assertEquals(10, links[0].end)
        assertEquals("correction_6", (links[1].item as LinkAnnotation.Clickable).tag)
        assertEquals(17, links[1].start)
        assertEquals(22, links[1].end)
    }
}
