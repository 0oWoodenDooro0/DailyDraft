package com.dailydraft.app.domain.vocab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VocabularyWordNormalizerTest {
    @Test
    fun rejectsBlankAndPunctuationOnlyInputs() {
        val invalidInputs =
            listOf(
                "",
                "   ",
                "\t\n",
                "...",
                "---",
                "!@#\$%^&*()",
                "\"''\"",
                "“”‘’",
                " , ; : ",
                "()[]{}",
            )
        invalidInputs.forEach { raw ->
            assertNull("Expected null for input <$raw>", VocabularyWordNormalizer.normalize(raw))
            assertNull("Expected null key for input <$raw>", VocabularyWordNormalizer.normalizeKey(raw))
        }
    }

    @Test
    fun trimsCollapsesWhitespaceStripsBoundaryPunctuationAndLowercasesKey() {
        val normalized = VocabularyWordNormalizer.normalize("  \"Paradigm   Shift!\"  ")
        assertNotNull(normalized)
        assertEquals("paradigm shift", normalized?.normalizedKey)
        assertEquals("Paradigm Shift", normalized?.displayWord)
    }

    @Test
    fun preservesInternalHyphensAndApostrophes() {
        val hyphenated = VocabularyWordNormalizer.normalize("  well-known, ")
        assertEquals(NormalizedVocabularyWord("well-known", "well-known"), hyphenated)

        val contraction = VocabularyWordNormalizer.normalize("“Can't!”")
        assertEquals(NormalizedVocabularyWord("can't", "Can't"), contraction)

        val smartQuoted = VocabularyWordNormalizer.normalize("‘self-evident’.")
        assertEquals(NormalizedVocabularyWord("self-evident", "self-evident"), smartQuoted)
    }

    @Test
    fun normalizesKeyConsistentlyAcrossCaseAndPunctuationVariants() {
        val variants =
            listOf(
                "mitigate",
                "Mitigate",
                "  MITIGATE  ",
                "\"mitigate,\"",
                "(Mitigate).",
                "mitigate?!",
            )
        val keys = variants.map { VocabularyWordNormalizer.normalizeKey(it) }.toSet()
        assertEquals(setOf("mitigate"), keys)
    }

    @Test
    fun normalizationIsIdempotent() {
        val samples =
            listOf(
                "  Take   Into\tAccount! ",
                "\"long-term\"",
                "Ubiquitous...",
                "‘resilient’",
                "can't",
                "COVID-19.",
            )
        samples.forEach { raw ->
            val first = VocabularyWordNormalizer.normalize(raw)
            assertNotNull(first)
            val fromDisplay = VocabularyWordNormalizer.normalize(first!!.displayWord)
            val fromKey = VocabularyWordNormalizer.normalize(first.normalizedKey)
            assertEquals(first, fromDisplay)
            assertEquals(first.normalizedKey, fromKey?.normalizedKey)
            assertTrue(first.normalizedKey == first.normalizedKey.lowercase())
        }
    }
}
