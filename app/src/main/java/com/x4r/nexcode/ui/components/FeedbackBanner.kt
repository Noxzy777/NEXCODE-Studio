package com.x4r.nexcode.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.x4r.nexcode.ui.icons.NexcodeIcon
import com.x4r.nexcode.ui.icons.NexcodeIconKind
import com.x4r.nexcode.ui.theme.NexcodePalette

/**
 * The single feedback component (REDESIGN.md P1): one implementation, three
 * severities, used by Workspace, Explorer, Search and Settings. Errors never
 * disappear on their own and always carry a recovery action when one exists.
 */
enum class FeedbackSeverity { ERROR, WARNING, SUCCESS }

@Composable
fun FeedbackBanner(
    message: String,
    severity: FeedbackSeverity,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val color = when (severity) {
        FeedbackSeverity.ERROR -> NexcodePalette.Error
        FeedbackSeverity.WARNING -> NexcodePalette.Warning
        FeedbackSeverity.SUCCESS -> NexcodePalette.Success
    }
    val icon = when (severity) {
        FeedbackSeverity.ERROR -> NexcodeIconKind.ERROR
        FeedbackSeverity.WARNING -> NexcodeIconKind.WARNING
        FeedbackSeverity.SUCCESS -> NexcodeIconKind.CHECK
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(NexcodePalette.Surface)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NexcodeIcon(icon, modifier = Modifier.size(20.dp), tint = color)
        Text(
            message,
            color = NexcodePalette.TextPrimary,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            modifier = Modifier
                .weight(1f)
                .padding(start = 10.dp)
        )
        if (actionLabel != null && onAction != null) {
            Text(
                actionLabel.uppercase(),
                color = NexcodePalette.Accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clickable(onClick = onAction)
                    .padding(horizontal = 8.dp, vertical = 12.dp)
            )
        }
        NexcodeIcon(
            NexcodeIconKind.CLOSE,
            modifier = Modifier
                .size(48.dp)
                .clickable(onClick = onDismiss)
                .padding(14.dp),
            tint = NexcodePalette.TextSecondary
        )
    }
}
