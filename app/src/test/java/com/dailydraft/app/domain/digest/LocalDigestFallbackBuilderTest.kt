package com.dailydraft.app.domain.digest

import com.dailydraft.app.domain.model.GrammarCorrection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalDigestFallbackBuilderTest {
    @Test
    fun aggregatesTopThreeCategoriesDeterministicallyWithZeroPracticeSentences() {
        val corrections =
            listOf(
                correction("I go", "I went", "Verb Tense"),
                correction("She eat", "She ate", "verb tense"),
                correction("He run", "He ran", "Verb Tense"),
                correction("They walk", "They walked", "Verb Tense"),
                correction("buy book", "buy a book", "Articles"),
                correction("at park", "at the park", "Articles"),
                correction("good at run", "good at running", "Gerund"),
                correction("depend of", "depend on", "Prepositions"),
                correction("listen music", "listen to music", "Prepositions"),
                correction("two apple", "two apples", "Plurals"),
            )

        val digest =
            LocalDigestFallbackBuilder.build(
                corrections = corrections,
                windowStartMillis = 1_000L,
                windowEndMillis = 8_000L,
                sourceEntryCount = 4,
                createdAt = 8_000L,
            )

        assertFalse(digest.isAiGenerated)
        assertNull(digest.modelId)
        assertEquals(4, digest.sourceEntryCount)
        assertEquals(10, digest.sourceCorrectionCount)
        assertEquals(1_000L, digest.windowStartMillis)
        assertEquals(8_000L, digest.windowEndMillis)
        assertEquals(8_000L, digest.createdAt)

        // Counts: Verb Tense = 4, Articles = 2, Prepositions = 2 (Articles before Prepositions alphabetically)
        assertEquals(3, digest.patterns.size)
        assertEquals(
            listOf("Verb Tense", "Articles", "Prepositions"),
            digest.patterns.map { it.category },
        )
        assertEquals(listOf(4, 2, 2), digest.patterns.map { it.occurrenceCount })
        assertTrue(digest.patterns.all { it.practiceSentences.isEmpty() })
        // Examples capped at 3 real items from user corrections.
        assertEquals(
            3,
            digest.patterns
                .first()
                .examples.size,
        )
        assertTrue(
            digest.patterns
                .first()
                .examples
                .first()
                .contains("I go"),
        )
        assertTrue(
            digest.patterns
                .first()
                .examples
                .first()
                .contains("I went"),
        )
    }

    @Test
    fun breaksTiesAlphabeticallyAndHandlesBlankCategory() {
        val corrections =
            listOf(
                correction("a1", "a2", "Syntax"),
                correction("b1", "b2", "Articles"),
                correction("c1", "c2", "   "),
            )

        val digest =
            LocalDigestFallbackBuilder.build(
                corrections = corrections,
                windowStartMillis = 0L,
                windowEndMillis = 100L,
                sourceEntryCount = 1,
                createdAt = 100L,
            )

        assertEquals(
            listOf("Articles", "General", "Syntax"),
            digest.patterns.map { it.category },
        )
        assertEquals(listOf(1, 1, 1), digest.patterns.map { it.occurrenceCount })
        assertTrue(digest.patterns.all { it.practiceSentences.isEmpty() })
    }

    private fun correction(
        original: String,
        corrected: String,
        category: String,
    ) = GrammarCorrection(
        originalExcerpt = original,
        correctedText = corrected,
        category = category,
        explanation = "Explanation for $original",
    )
}
