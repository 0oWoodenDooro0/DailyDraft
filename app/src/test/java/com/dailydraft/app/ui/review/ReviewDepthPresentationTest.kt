package com.dailydraft.app.ui.review

import com.dailydraft.app.domain.model.ReviewDepth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewDepthPresentationTest {
    @Test
    fun standardDepthLabelIsStandard() {
        assertEquals("Standard", ReviewDepth.STANDARD.label())
    }

    @Test
    fun deeperDepthLabelIsDeeper() {
        assertEquals("Deeper", ReviewDepth.DEEPER.label())
    }

    @Test
    fun everyDepthEntryHasNonBlankLabel() {
        ReviewDepth.entries.forEach { depth ->
            assertTrue("label for $depth should not be blank", depth.label().isNotBlank())
        }
    }
}
