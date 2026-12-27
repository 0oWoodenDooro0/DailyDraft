package com.dailydraft.app.domain.text

object WordCounter {
    private val WORD_TOKEN = Regex("""[\p{L}\p{N}]+(?:['’-][\p{L}\p{N}]+)*""")

    fun count(text: String): Int {
        if (text.isBlank()) return 0
        return WORD_TOKEN.findAll(text).count()
    }

    fun isBlankDraft(text: String): Boolean = text.isBlank()
}
