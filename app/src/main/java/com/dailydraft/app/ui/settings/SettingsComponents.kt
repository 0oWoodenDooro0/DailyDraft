package com.dailydraft.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

@Composable
internal fun SettingsCardHeader(
    icon: ImageVector,
    title: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

@Composable
internal fun SettingsFeedbackBanner(feedback: SettingsFeedback) {
    val containerColor =
        when (feedback.tone) {
            FeedbackTone.SUCCESS -> MaterialTheme.colorScheme.primaryContainer
            FeedbackTone.ERROR -> MaterialTheme.colorScheme.errorContainer
        }
    val contentColor =
        when (feedback.tone) {
            FeedbackTone.SUCCESS -> MaterialTheme.colorScheme.onPrimaryContainer
            FeedbackTone.ERROR -> MaterialTheme.colorScheme.error
        }
    val icon =
        when (feedback.tone) {
            FeedbackTone.SUCCESS -> Icons.Outlined.CheckCircle
            FeedbackTone.ERROR -> Icons.Outlined.ErrorOutline
        }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = containerColor,
        contentColor = contentColor,
        shape = MaterialTheme.shapes.small,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = feedback.message,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
