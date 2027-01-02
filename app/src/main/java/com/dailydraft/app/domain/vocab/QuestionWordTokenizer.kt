package com.dailydraft.app.domain.vocab

import com.dailydraft.app.domain.model.McqQuestion
import java.util.Locale

object QuestionWordTokenizer {
    private const val MIN_LETTER_COUNT = 3
    private val delimiterRegex =
        Regex("[\\s/—–,;:.!?()\\[\\]{}\"“”`~@#\$%^&*+=|<>\\\\，。？！（）【】；：、「」『』]+|-{2,}")
    private val nonAsciiRegex = Regex("[^\\x00-\\x7F]")
    private val edgeNonLetterRegex = Regex("^[^A-Za-z]+|[^A-Za-z]+$")
    private val contractionRegex = Regex("(?i)^[a-z]+(?:'(?:re|ve|ll|d|m)|n't)$")
    private val validTokenRegex = Regex("^[A-Za-z]+(?:[-'][A-Za-z]+)*$")

    private val STOP_WORDS: Set<String> =
        setOf(
            "the",
            "and",
            "for",
            "are",
            "but",
            "not",
            "you",
            "all",
            "can",
            "had",
            "her",
            "was",
            "one",
            "our",
            "out",
            "has",
            "him",
            "his",
            "how",
            "its",
            "may",
            "she",
            "too",
            "who",
            "whom",
            "whose",
            "did",
            "with",
            "that",
            "this",
            "from",
            "they",
            "have",
            "were",
            "been",
            "what",
            "when",
            "why",
            "will",
            "would",
            "there",
            "their",
            "which",
            "about",
            "could",
            "other",
            "than",
            "then",
            "them",
            "these",
            "those",
            "into",
            "more",
            "some",
            "such",
            "only",
            "over",
            "also",
            "just",
            "most",
            "very",
            "much",
            "many",
            "each",
            "both",
            "does",
            "here",
            "your",
            "yours",
            "ours",
            "hers",
            "theirs",
            "shall",
            "should",
            "might",
            "must",
            "being",
            "where",
            "below",
            "above",
            "under",
            "between",
            "through",
            "during",
            "after",
            "before",
            "off",
            "own",
            "any",
            "few",
            "same",
            "now",
            "via",
            "per",
            "etc",
        )

    fun extractCandidates(question: McqQuestion): List<String> =
        extractFromTexts(
            buildList {
                question.passage?.let(::add)
                add(question.stem)
                addAll(question.options)
            },
        )

    fun extractFromTexts(texts: Iterable<String>): List<String> {
        val seenByKey = LinkedHashMap<String, String>()
        texts.forEach { text ->
            if (text.isBlank()) return@forEach
            val normalizedQuotes = text.replace('’', '\'').replace('‘', '\'')
            delimiterRegex.split(normalizedQuotes).forEach { rawChunk ->
                val cleaned = cleanToken(rawChunk) ?: return@forEach
                val normalized = VocabularyWordNormalizer.normalize(cleaned) ?: return@forEach
                if (normalized.normalizedKey in STOP_WORDS) return@forEach
                seenByKey.putIfAbsent(normalized.normalizedKey, normalized.displayWord)
            }
        }
        return seenByKey.values.toList()
    }

    private fun cleanToken(rawChunk: String): String? {
        if (rawChunk.isBlank() || nonAsciiRegex.containsMatchIn(rawChunk)) return null
        val stripped = rawChunk.replace(edgeNonLetterRegex, "")
        if (stripped.isEmpty()) return null
        val withoutPossessive =
            if (stripped.length > 2 && stripped.endsWith("'s", ignoreCase = true)) {
                stripped.dropLast(2).replace(edgeNonLetterRegex, "")
            } else {
                stripped
            }
        val isInvalid =
            withoutPossessive.isEmpty() ||
                contractionRegex.matches(withoutPossessive) ||
                !validTokenRegex.matches(withoutPossessive) ||
                withoutPossessive.count { it.isLetter() } < MIN_LETTER_COUNT
        if (isInvalid) return null
        return if (withoutPossessive.all { it.isUpperCase() }) {
            withoutPossessive
        } else {
            withoutPossessive.lowercase(Locale.ROOT)
        }
    }
}
