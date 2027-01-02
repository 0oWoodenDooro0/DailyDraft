package com.dailydraft.app.ui.vocab

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dailydraft.app.domain.model.FlashcardRating
import com.dailydraft.app.domain.model.LookupStatus
import com.dailydraft.app.domain.model.VocabularyEntry

@Composable
internal fun FlashcardReviewContent(
    session: FlashcardSessionState,
    onReveal: () -> Unit,
    onRate: (FlashcardRating) -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (session.isCompleted) {
        FlashcardSummaryCard(session = session, onDone = onExit, modifier = modifier)
        return
    }
    val entry = session.currentEntry ?: return
    val progress =
        if (session.totalCount > 0) {
            session.currentIndex.toFloat() / session.totalCount.toFloat()
        } else {
            0f
        }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (session.isPracticeMode) "Practice Review" else "Flashcard Review",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "${session.currentIndex + 1} / ${session.totalCount}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        FlashcardBody(
            entry = entry,
            isRevealed = session.isRevealed,
            onReveal = onReveal,
            modifier = Modifier.weight(1f),
        )

        if (session.isRevealed) {
            RatingButtonsRow(
                enabled = !session.isSubmitting,
                onRate = onRate,
            )
        } else {
            Button(
                onClick = onReveal,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Show Meaning")
            }
        }
    }
}

@Composable
private fun FlashcardBody(
    entry: VocabularyEntry,
    isRevealed: Boolean,
    onReveal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(enabled = !isRevealed, onClick = onReveal),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            MasteryBadge(masteryState = entry.masteryState)
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = entry.displayWord,
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            if (entry.partOfSpeech.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = entry.partOfSpeech,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            entry.sourceContextSentence?.takeIf { it.isNotBlank() }?.let { sentence ->
                Spacer(modifier = Modifier.height(16.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = sentence,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
            if (isRevealed) {
                FlashcardAnswerSection(entry = entry)
            } else {
                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    text = "Tap card to reveal definition",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun FlashcardAnswerSection(entry: VocabularyEntry) {
    Spacer(modifier = Modifier.height(20.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Spacer(modifier = Modifier.height(20.dp))
    if (entry.lookupStatus == LookupStatus.PENDING || entry.meaningZh.isBlank()) {
        PendingLookupBadge()
    } else {
        Text(
            text = entry.meaningZh,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
        )
    }
    if (entry.collocationOrExample.isNotBlank()) {
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = entry.collocationOrExample,
            style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun RatingButtonsRow(
    enabled: Boolean,
    onRate: (FlashcardRating) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(
            onClick = { onRate(FlashcardRating.AGAIN) },
            enabled = enabled,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.weight(1f),
        ) {
            Text("不熟\nAgain", textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
        }
        OutlinedButton(
            onClick = { onRate(FlashcardRating.HARD) },
            enabled = enabled,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.secondary),
            modifier = Modifier.weight(1f),
        ) {
            Text("模糊\nHard", textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
        }
        Button(
            onClick = { onRate(FlashcardRating.GOOD) },
            enabled = enabled,
            modifier = Modifier.weight(1f),
        ) {
            Text("熟記\nGood", textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun FlashcardSummaryCard(
    session: FlashcardSessionState,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(16.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Review Complete",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Reviewed ${session.reviewedCount} words offline.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    SummaryStatColumn("不熟", session.againCount.toString())
                    SummaryStatColumn("模糊", session.hardCount.toString())
                    SummaryStatColumn("熟記", session.goodCount.toString())
                }
                Spacer(modifier = Modifier.height(4.dp))
                Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
                    Text("Back to Vocabulary Bank")
                }
            }
        }
    }
}

@Composable
private fun SummaryStatColumn(
    label: String,
    value: String,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
