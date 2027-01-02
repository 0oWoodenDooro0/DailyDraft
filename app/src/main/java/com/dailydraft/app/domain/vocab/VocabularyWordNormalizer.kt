package com.dailydraft.app.domain.vocab

import java.util.Locale

data class NormalizedVocabularyWord(
    val normalizedKey: String,
    val displayWord: String,
)

object VocabularyWordNormalizer {
    private val whitespaceRegex = Regex("\\s+")
    private val leadingPunctuationRegex = Regex("^[^\\p{L}\\p{N}]+")
    private val trailingPunctuationRegex = Regex("[^\\p{L}\\p{N}]+$")

    fun normalize(raw: String): NormalizedVocabularyWord? {
        val collapsed = raw.trim().replace(whitespaceRegex, " ")
        val stripped =
            collapsed
                .replace(leadingPunctuationRegex, "")
                .replace(trailingPunctuationRegex, "")
                .trim()
        if (stripped.isEmpty()) return null
        return NormalizedVocabularyWord(
            normalizedKey = stripped.lowercase(Locale.ROOT),
            displayWord = stripped,
        )
    }

    fun normalizeKey(raw: String): String? = normalize(raw)?.normalizedKey
}
