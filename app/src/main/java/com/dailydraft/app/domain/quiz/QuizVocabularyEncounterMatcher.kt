package com.dailydraft.app.domain.quiz

import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.vocab.VocabularyWordNormalizer
import java.util.Locale

internal object QuizVocabularyEncounterMatcher {
    private val wordTokenRegex = Regex("[\\p{L}]+(?:['’\\-][\\p{L}]+)*")

    fun collectEncounterOutcomes(
        quiz: DailyQuiz,
        bankedNormalizedWords: Set<String>,
    ): Map<String, Boolean> {
        if (bankedNormalizedWords.isEmpty()) return emptyMap()
        val answeredQuestions = quiz.questions.filter { it.isAnswered }
        if (answeredQuestions.isEmpty()) return emptyMap()

        val normalizedTargets =
            quiz.targetVocabularyWords
                .mapNotNull { VocabularyWordNormalizer.normalizeKey(it) }
                .distinct()
        val targetPhrases = normalizedTargets.filter { it.contains(' ') }
        val outcomes = LinkedHashMap<String, Boolean>()

        answeredQuestions.forEach { question ->
            recordQuestionEncounters(
                question = question,
                bankedNormalizedWords = bankedNormalizedWords,
                targetPhrases = targetPhrases,
                outcomes = outcomes,
            )
        }

        normalizedTargets.forEach { targetKey ->
            if (targetKey in bankedNormalizedWords && targetKey !in outcomes) {
                outcomes[targetKey] = false
            }
        }
        return outcomes
    }

    private fun recordQuestionEncounters(
        question: McqQuestion,
        bankedNormalizedWords: Set<String>,
        targetPhrases: List<String>,
        outcomes: MutableMap<String, Boolean>,
    ) {
        val isCorrect = question.isCorrect
        question.keyVocabulary.forEach { vocab ->
            VocabularyWordNormalizer.normalizeKey(vocab.word)?.let { key ->
                mergeOutcome(outcomes, bankedNormalizedWords, key, isCorrect)
            }
        }

        val combinedText = buildCombinedText(question)
        wordTokenRegex.findAll(combinedText).forEach { match ->
            VocabularyWordNormalizer.normalizeKey(match.value)?.let { tokenKey ->
                mergeOutcome(outcomes, bankedNormalizedWords, tokenKey, isCorrect)
            }
        }

        if (targetPhrases.isNotEmpty()) {
            val lowerText = combinedText.lowercase(Locale.ROOT)
            targetPhrases.forEach { phrase ->
                if (phrase in bankedNormalizedWords && containsPhraseBoundary(lowerText, phrase)) {
                    mergeOutcome(outcomes, bankedNormalizedWords, phrase, isCorrect)
                }
            }
        }
    }

    private fun buildCombinedText(question: McqQuestion): String =
        buildString {
            question.passage?.let {
                append(it)
                append(' ')
            }
            append(question.stem)
            question.options.forEach { option ->
                append(' ')
                append(option)
            }
        }

    private fun containsPhraseBoundary(
        lowerText: String,
        phrase: String,
    ): Boolean {
        val pattern = Regex("(?<![\\p{L}\\p{N}])${Regex.escape(phrase)}(?![\\p{L}\\p{N}])")
        return pattern.containsMatchIn(lowerText)
    }

    private fun mergeOutcome(
        outcomes: MutableMap<String, Boolean>,
        bankedNormalizedWords: Set<String>,
        key: String,
        isCorrect: Boolean,
    ) {
        if (key !in bankedNormalizedWords) return
        val previous = outcomes[key]
        outcomes[key] = if (previous == null) isCorrect else (previous && isCorrect)
    }
}
