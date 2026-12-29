package com.dailydraft.app.domain.vocab

import com.dailydraft.app.domain.model.VocabularyItem

object VocabularyUsageDetector {
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val ES_SUFFIX_LAST_CHARS = setOf('s', 'x', 'z', 'o')
    private val NON_INFLECTED_TAIL_WORDS =
        setOf(
            "a",
            "an",
            "the",
            "in",
            "on",
            "at",
            "to",
            "of",
            "for",
            "by",
            "up",
            "out",
            "off",
            "into",
            "onto",
            "with",
            "from",
            "over",
            "down",
            "away",
        )

    private val IRREGULAR_FORMS: Map<String, Set<String>> =
        mapOf(
            "be" to setOf("am", "is", "are", "was", "were", "been", "being"),
            "begin" to setOf("began", "begun", "beginning"),
            "break" to setOf("broke", "broken"),
            "bring" to setOf("brought"),
            "build" to setOf("built"),
            "buy" to setOf("bought"),
            "catch" to setOf("caught"),
            "choose" to setOf("chose", "chosen"),
            "come" to setOf("came"),
            "do" to setOf("does", "did", "done", "doing"),
            "draw" to setOf("drew", "drawn"),
            "drive" to setOf("drove", "driven"),
            "eat" to setOf("ate", "eaten"),
            "fall" to setOf("fell", "fallen"),
            "feel" to setOf("felt"),
            "find" to setOf("found"),
            "forget" to setOf("forgot", "forgotten"),
            "get" to setOf("got", "gotten", "getting"),
            "give" to setOf("gave", "given"),
            "go" to setOf("goes", "went", "gone", "going"),
            "grow" to setOf("grew", "grown"),
            "have" to setOf("has", "had", "having"),
            "hold" to setOf("held"),
            "keep" to setOf("kept"),
            "know" to setOf("knew", "known"),
            "lead" to setOf("led"),
            "leave" to setOf("left"),
            "lose" to setOf("lost"),
            "make" to setOf("made", "making"),
            "mean" to setOf("meant"),
            "meet" to setOf("met"),
            "pay" to setOf("paid"),
            "put" to setOf("putting"),
            "run" to setOf("ran", "running"),
            "say" to setOf("said"),
            "see" to setOf("saw", "seen", "seeing"),
            "sell" to setOf("sold"),
            "send" to setOf("sent"),
            "set" to setOf("setting"),
            "show" to setOf("shown"),
            "sit" to setOf("sat", "sitting"),
            "speak" to setOf("spoke", "spoken"),
            "spend" to setOf("spent"),
            "stand" to setOf("stood"),
            "take" to setOf("took", "taken", "taking"),
            "teach" to setOf("taught"),
            "tell" to setOf("told"),
            "think" to setOf("thought"),
            "understand" to setOf("understood"),
            "win" to setOf("won", "winning"),
            "write" to setOf("wrote", "written"),
        )

    fun detectUsedItems(
        text: String,
        items: List<VocabularyItem>,
    ): List<VocabularyItem> {
        if (text.isBlank() || items.isEmpty()) return emptyList()
        val seenIds = mutableSetOf<Long>()
        val matched = mutableListOf<VocabularyItem>()
        for (item in items) {
            val regex = if (item.id in seenIds) null else buildPhraseRegex(item.expression)
            if (regex != null && regex.containsMatchIn(text)) {
                seenIds.add(item.id)
                matched.add(item)
            }
        }
        return matched
    }

    internal fun buildPhraseRegex(expression: String): Regex? {
        val normalized = ExpressionNormalizer.normalize(expression)
        if (normalized.isEmpty()) return null
        if (normalized.none { it.isLetterOrDigit() }) return null

        val tokens = normalized.split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return null

        val patternBody =
            tokens
                .mapIndexed { index, token ->
                    val shouldInflect =
                        index == 0 ||
                            (index == tokens.lastIndex && token !in NON_INFLECTED_TAIL_WORDS)
                    if (shouldInflect) {
                        val forms =
                            inflectionForms(token)
                                .sortedByDescending { it.length }
                                .joinToString(separator = "|") { Regex.escape(it) }
                        "(?:$forms)"
                    } else {
                        Regex.escape(token)
                    }
                }.joinToString(separator = "\\s+")

        return Regex(
            pattern = "(?<![\\p{L}\\p{N}])$patternBody(?![\\p{L}\\p{N}])",
            option = RegexOption.IGNORE_CASE,
        )
    }

    internal fun inflectionForms(word: String): Set<String> {
        val forms = linkedSetOf(word)
        if (word.length < 2 || word.any { it !in 'a'..'z' }) {
            return forms
        }

        IRREGULAR_FORMS[word]?.let { forms.addAll(it) }

        addPluralForms(word, forms)
        addPastForms(word, forms)
        addProgressiveForms(word, forms)
        return forms
    }

    private fun addPluralForms(
        word: String,
        forms: MutableSet<String>,
    ) {
        val last = word.last()
        val endsWithConsonantY = last == 'y' && !isVowel(word[word.length - 2])

        forms.add("${word}s")
        if (endsWithConsonantY) {
            forms.add("${word.dropLast(1)}ies")
        }
        if (last in ES_SUFFIX_LAST_CHARS || word.endsWith("ch") || word.endsWith("sh")) {
            forms.add("${word}es")
        }
        if (word.length >= 3 && word.endsWith("fe")) {
            forms.add("${word.dropLast(2)}ves")
        } else if (word.length >= 3 && last == 'f') {
            forms.add("${word.dropLast(1)}ves")
        }
    }

    private fun addPastForms(
        word: String,
        forms: MutableSet<String>,
    ) {
        val last = word.last()
        val endsWithConsonantY = last == 'y' && !isVowel(word[word.length - 2])

        when {
            endsWithConsonantY -> {
                forms.add("${word.dropLast(1)}ied")
            }

            last == 'e' -> {
                forms.add("${word}d")
            }

            else -> {
                forms.add("${word}ed")
                if (isCvcDoublingCandidate(word)) {
                    forms.add("${word}${last}ed")
                }
            }
        }
    }

    private fun addProgressiveForms(
        word: String,
        forms: MutableSet<String>,
    ) {
        val last = word.last()
        when {
            word.length >= 3 && word.endsWith("ie") -> {
                forms.add("${word.dropLast(2)}ying")
            }

            last == 'e' && !word.endsWith("ee") && !word.endsWith("oe") && !word.endsWith("ye") -> {
                forms.add("${word.dropLast(1)}ing")
            }

            else -> {
                forms.add("${word}ing")
                if (isCvcDoublingCandidate(word)) {
                    forms.add("${word}${last}ing")
                }
            }
        }
    }

    private fun isCvcDoublingCandidate(word: String): Boolean {
        if (word.length < 3) return false
        val last = word[word.length - 1]
        val secondLast = word[word.length - 2]
        val thirdLast = word[word.length - 3]
        return !isVowel(last) &&
            last !in setOf('w', 'x', 'y') &&
            isVowel(secondLast) &&
            !isVowel(thirdLast)
    }

    private fun isVowel(ch: Char): Boolean = ch == 'a' || ch == 'e' || ch == 'i' || ch == 'o' || ch == 'u'
}
