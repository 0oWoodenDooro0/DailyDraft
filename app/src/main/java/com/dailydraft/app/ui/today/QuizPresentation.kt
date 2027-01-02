package com.dailydraft.app.ui.today

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.TranslationVerdict
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

internal fun QuestionCategory.displayLabel(): String =
    when (this) {
        QuestionCategory.VOCABULARY -> "Vocabulary"
        QuestionCategory.GRAMMAR -> "Grammar"
        QuestionCategory.PARAPHRASING -> "Paraphrasing"
        QuestionCategory.READING -> "Reading"
    }

internal fun TranslationVerdict.displayLabel(): String =
    when (this) {
        TranslationVerdict.PASS -> "Pass"
        TranslationVerdict.CLOSE -> "Close"
        TranslationVerdict.NEEDS_WORK -> "Needs work"
    }

internal fun optionLetter(index: Int): String =
    when (index) {
        0 -> "A"
        1 -> "B"
        2 -> "C"
        3 -> "D"
        else -> (index + 1).toString()
    }

internal fun formatQuizDateLabel(dateKey: String): String =
    try {
        val date = LocalDate.parse(dateKey)
        date.format(DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.getDefault()))
    } catch (_: DateTimeParseException) {
        dateKey
    }

internal fun DailyQuiz.translationStatusLabel(): String =
    when {
        translationEvaluation != null -> translationEvaluation.verdict.displayLabel()
        selfChecked -> "Self-checked"
        else -> "Pending"
    }

@Composable
internal fun CategoryBadge(
    category: QuestionCategory,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = category.displayLabel(),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
internal fun TargetBandBadge(
    label: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
internal fun VerdictBadge(
    verdict: TranslationVerdict,
    modifier: Modifier = Modifier,
) {
    val containerColor =
        when (verdict) {
            TranslationVerdict.PASS -> MaterialTheme.colorScheme.primaryContainer
            TranslationVerdict.CLOSE -> MaterialTheme.colorScheme.secondaryContainer
            TranslationVerdict.NEEDS_WORK -> MaterialTheme.colorScheme.errorContainer
        }
    val contentColor =
        when (verdict) {
            TranslationVerdict.PASS -> MaterialTheme.colorScheme.onPrimaryContainer
            TranslationVerdict.CLOSE -> MaterialTheme.colorScheme.onSecondaryContainer
            TranslationVerdict.NEEDS_WORK -> MaterialTheme.colorScheme.error
        }
    Surface(
        modifier = modifier,
        color = containerColor,
        contentColor = contentColor,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = verdict.displayLabel(),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
internal fun QuizStatusBadge(
    label: String,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
) {
    val containerColor =
        if (highlighted) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        }
    val contentColor =
        if (highlighted) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
    Surface(
        modifier = modifier,
        color = containerColor,
        contentColor = contentColor,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
