package com.dailydraft.app.domain.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WordCounterTest {

    @Test
    fun countsEmptyAndWhitespaceOnlyAsZero() {
        assertEquals(0, WordCounter.count(""))
        assertEquals(0, WordCounter.count("   "))
        assertEquals(0, WordCounter.count("\n\t  \r\n"))
    }

    @Test
    fun countsPunctuationOnlyTextAsZero() {
        assertEquals(0, WordCounter.count("..."))
        assertEquals(0, WordCounter.count("!@#$%^&*() - — \"\" ''"))
        assertEquals(0, WordCounter.count("  , ; : ?  "))
    }

    @Test
    fun countsPlainWordsAcrossSpacesAndNewlines() {
        val text = "Today I walked   to the park.\n\nIt felt\tpeaceful and bright!"
        assertEquals(11, WordCounter.count(text))
    }

    @Test
    fun countsContractionsAndHyphenatedWordsAccurately() {
        assertEquals(1, WordCounter.count("don't"))
        assertEquals(1, WordCounter.count("well-known"))
        assertEquals(5, WordCounter.count("I didn't expect self-driving cars."))
        assertEquals(3, WordCounter.count("state-of-the-art — very neat!"))
    }

    @Test
    fun countsNumbersAndAlphanumericTokens() {
        assertEquals(5, WordCounter.count("IELTS Task 1 has 150."))
    }

    @Test
    fun countsEmDashSeparatedWordsSeparately() {
        assertEquals(2, WordCounter.count("morning—coffee"))
        assertEquals(2, WordCounter.count("day--night"))
    }

    @Test
    fun identifiesBlankDraftsCorrectly() {
        assertTrue(WordCounter.isBlankDraft(""))
        assertTrue(WordCounter.isBlankDraft("   \n\t  "))
        assertFalse(WordCounter.isBlankDraft("a"))
        assertFalse(WordCounter.isBlankDraft("..."))
    }
}
