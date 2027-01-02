package com.dailydraft.app.domain.vocab

import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.QuestionCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionWordTokenizerTest {
    @Test
    fun extractsDeduplicatedWordsInOrderOfAppearanceFromPassageStemAndOptions() {
        val question =
            sampleQuestion(
                passage =
                    "Sustainable policies mitigate urban congestion, and urban planners applaud sustainable shifts.",
                stem = "Which strategy helps mitigate severe congestion?",
                options = listOf("Accelerate growth", "Alleviate bottleneck", "Ignore policies", "Mitigate emissions"),
            )

        val result = QuestionWordTokenizer.extractCandidates(question)

        assertEquals(
            listOf(
                "sustainable",
                "policies",
                "mitigate",
                "urban",
                "congestion",
                "planners",
                "applaud",
                "shifts",
                "strategy",
                "helps",
                "severe",
                "accelerate",
                "growth",
                "alleviate",
                "bottleneck",
                "ignore",
                "emissions",
            ),
            result,
        )
    }

    @Test
    fun stripsLeadingAndTrailingPunctuationAndDigitsAndFiltersNonAlphaOrShortTokens() {
        val question =
            sampleQuestion(
                passage = "  \"Pragmatic,\" (2025) 123ubiquitous456! 中文詞彙 經濟growth? ____ a1b CO2 40% e.g. i.e. ",
                stem = "Choose: [resilient]; — 'coherent'.",
                options = listOf("at", "in", "to", "viable."),
            )

        val result = QuestionWordTokenizer.extractCandidates(question)

        assertEquals(
            listOf("pragmatic", "ubiquitous", "choose", "resilient", "coherent", "viable"),
            result,
        )
    }

    @Test
    fun handlesPossessivesHyphenatedWordsAndContractionsSafely() {
        val question =
            sampleQuestion(
                passage =
                    "The government's long-term strategy didn't solve well-being challenges, nor students’ anxiety.",
                stem = "They're evaluating state-of-the-art frameworks; it's a-b test.",
                options = listOf("won't", "can't", "self-efficacy", "policy’s"),
            )

        val result = QuestionWordTokenizer.extractCandidates(question)

        assertEquals(
            listOf(
                "government",
                "long-term",
                "strategy",
                "solve",
                "well-being",
                "challenges",
                "nor",
                "students",
                "anxiety",
                "evaluating",
                "state-of-the-art",
                "frameworks",
                "test",
                "self-efficacy",
                "policy",
            ),
            result,
        )
    }

    @Test
    fun blankPunctuationDigitsAndChineseOnlyInputsReturnEmptyList() {
        val question =
            sampleQuestion(
                passage = "   ... --- !!! 12345 67890 中文測試 沒有英文單字   ",
                stem = "?!（）【】",
                options = listOf("", "   ", "99%", "a b"),
            )

        assertTrue(QuestionWordTokenizer.extractCandidates(question).isEmpty())
    }

    @Test
    fun filtersCaseAndPunctuationDuplicatesAndCommonStopWords() {
        val question =
            sampleQuestion(
                passage = "The THE the, and And. Empirical; empirical! \"EMPIRICAL\" with from this that.",
                stem = "What are the most EMPIRICAL findings?",
                options = listOf("empirical", "is", "are", "findings"),
            )

        assertEquals(listOf("empirical", "findings"), QuestionWordTokenizer.extractCandidates(question))
    }

    @Test
    fun preservesAcronymsWhileLowercasingSentenceStarters() {
        val question =
            sampleQuestion(
                passage = "UNESCO published an unprecedented report on IELTS trends.",
                stem = "Unprecedented demand reshaped GDP forecasts.",
                options = listOf("GDP", "Trends"),
            )

        assertEquals(
            listOf(
                "UNESCO",
                "published",
                "unprecedented",
                "report",
                "IELTS",
                "trends",
                "demand",
                "reshaped",
                "GDP",
                "forecasts",
            ),
            QuestionWordTokenizer.extractCandidates(question),
        )
    }

    @Test
    fun splitsSlashesEmDashesDoubleHyphensAndFiltersMalformedHyphenTokens() {
        val question =
            sampleQuestion(
                passage = "supply/demand—scarcity–surplus--equilibrium -leading trailing- foo--bar",
                stem = "Compare double__underscore.",
                options = listOf("macro-level"),
            )

        assertEquals(
            listOf(
                "supply",
                "demand",
                "scarcity",
                "surplus",
                "equilibrium",
                "leading",
                "trailing",
                "foo",
                "bar",
                "compare",
                "macro-level",
            ),
            QuestionWordTokenizer.extractCandidates(question),
        )
    }

    private fun sampleQuestion(
        passage: String?,
        stem: String,
        options: List<String>,
    ): McqQuestion =
        McqQuestion(
            index = 0,
            category = QuestionCategory.VOCABULARY,
            passage = passage,
            stem = stem,
            options = options,
            correctOptionIndex = 0,
            explanationZh = "解釋",
        )
}
