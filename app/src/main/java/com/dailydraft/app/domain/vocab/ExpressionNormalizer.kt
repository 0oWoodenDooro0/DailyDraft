package com.dailydraft.app.domain.vocab

import java.util.Locale

object ExpressionNormalizer {
    private val WHITESPACE_REGEX = Regex("\\s+")

    fun normalize(raw: String): String =
        raw.trim().replace(WHITESPACE_REGEX, " ").lowercase(Locale.US)

    fun display(raw: String): String =
        raw.trim().replace(WHITESPACE_REGEX, " ")
}
