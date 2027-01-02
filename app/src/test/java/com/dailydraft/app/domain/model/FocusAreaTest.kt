package com.dailydraft.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusAreaTest {
    @Test
    fun taxonomyCoversFifteenControlledFocusAreasAcrossFivePillars() {
        assertEquals(15, FocusArea.entries.size)
        assertEquals(12, FocusArea.mcqEntries.size)
        assertEquals(3, FocusArea.translationEntries.size)

        QuestionCategory.entries.forEach { category ->
            val items = FocusArea.entriesForCategory(category)
            assertEquals("Expected 3 focus areas for $category", 3, items.size)
            assertTrue(items.all { it.pillar == SkillPillar.fromCategory(category) })
        }

        FocusArea.entries.forEach { focusArea ->
            assertTrue(focusArea.displayLabel.isNotBlank())
            assertTrue(focusArea.reinforcementTipZh.isNotBlank())
        }
        SkillPillar.entries.forEach { pillar ->
            assertTrue(pillar.displayLabel.isNotBlank())
            assertTrue(pillar.reinforcementTipZh.isNotBlank())
        }
    }

    @Test
    fun parsesCategoryMatchingFocusAreasAndRejectsUnknownOrMismatchedTokens() {
        assertEquals(
            FocusArea.ACADEMIC_COLLOCATIONS,
            FocusArea.fromNameForCategoryOrNull(" ACADEMIC_COLLOCATIONS ", QuestionCategory.VOCABULARY),
        )
        assertEquals(
            FocusArea.COMPLEX_CLAUSES,
            FocusArea.fromNameForCategoryOrNull("COMPLEX_CLAUSES", QuestionCategory.GRAMMAR),
        )
        assertEquals(
            FocusArea.SYNONYM_PRECISION,
            FocusArea.fromNameForCategoryOrNull("SYNONYM_PRECISION", QuestionCategory.PARAPHRASING),
        )
        assertEquals(
            FocusArea.INFERENCE_AND_ATTITUDE,
            FocusArea.fromNameForCategoryOrNull("INFERENCE_AND_ATTITUDE", QuestionCategory.READING),
        )

        assertNull(FocusArea.fromNameForCategoryOrNull(null, QuestionCategory.VOCABULARY))
        assertNull(FocusArea.fromNameForCategoryOrNull("   ", QuestionCategory.VOCABULARY))
        assertNull(FocusArea.fromNameForCategoryOrNull("UNKNOWN_TAG", QuestionCategory.VOCABULARY))
        assertNull(FocusArea.fromNameForCategoryOrNull("COMPLEX_CLAUSES", QuestionCategory.VOCABULARY))
        assertNull(FocusArea.fromNameForCategoryOrNull("CORE_MEANING_ACCURACY", QuestionCategory.READING))
    }

    @Test
    fun parsesTranslationFocusAreasAndRejectsNonTranslationOrUnknownTokens() {
        assertEquals(
            FocusArea.CORE_MEANING_ACCURACY,
            FocusArea.fromNameForTranslationOrNull("CORE_MEANING_ACCURACY"),
        )
        assertEquals(
            FocusArea.NATURAL_ACADEMIC_PHRASING,
            FocusArea.fromNameForTranslationOrNull(" NATURAL_ACADEMIC_PHRASING "),
        )
        assertEquals(
            FocusArea.TRANSLATION_GRAMMAR_STRUCTURE,
            FocusArea.fromNameForTranslationOrNull("TRANSLATION_GRAMMAR_STRUCTURE"),
        )

        assertNull(FocusArea.fromNameForTranslationOrNull(null))
        assertNull(FocusArea.fromNameForTranslationOrNull("   "))
        assertNull(FocusArea.fromNameForTranslationOrNull("UNKNOWN"))
        assertNull(FocusArea.fromNameForTranslationOrNull("COMPLEX_CLAUSES"))
    }
}
