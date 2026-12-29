package com.dailydraft.app.domain.backup

import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.Review
import com.dailydraft.app.domain.model.latestReviewByEntryId
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object PlainTextDiaryExporter {
    private val entryDateFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)

    fun format(
        entries: List<DiaryEntry>,
        reviews: List<Review>,
        zoneId: ZoneId,
        exportedAtMillis: Long? = null,
    ): String {
        val sortedEntries = entries.sortedWith(compareBy<DiaryEntry> { it.createdAt }.thenBy { it.id })
        val latestReviewByEntryId = reviews.latestReviewByEntryId()

        return buildString {
            appendLine("DailyDraft Diary Export")
            if (exportedAtMillis != null) {
                val exportedText =
                    Instant
                        .ofEpochMilli(exportedAtMillis)
                        .atZone(zoneId)
                        .format(entryDateFormatter)
                appendLine("Exported: $exportedText")
            }
            appendLine("Entries: ${sortedEntries.size}")
            appendLine()

            if (sortedEntries.isEmpty()) {
                append("No diary entries yet.")
                return@buildString
            }

            sortedEntries.forEachIndexed { index, entry ->
                if (index > 0) {
                    appendLine()
                    appendLine("---")
                    appendLine()
                }
                val dateText =
                    Instant
                        .ofEpochMilli(entry.createdAt)
                        .atZone(zoneId)
                        .format(entryDateFormatter)
                val wordLabel = if (entry.wordCount == 1) "1 word" else "${entry.wordCount} words"
                appendLine("$dateText ($wordLabel)")

                val latestReview = latestReviewByEntryId[entry.id]
                if (latestReview != null) {
                    val grammar = String.format(Locale.US, "%.1f", latestReview.grammarBand)
                    val lexical = String.format(Locale.US, "%.1f", latestReview.lexicalBand)
                    appendLine("Grammar Band: $grammar | Lexical Band: $lexical")
                }

                appendLine()
                append(entry.body)
                appendLine()
            }
        }.trimEnd()
    }
}
