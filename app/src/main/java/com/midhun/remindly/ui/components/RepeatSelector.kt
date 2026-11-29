package com.midhun.remindly.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.midhun.remindly.data.Recurrence
import com.midhun.remindly.data.Reminder
import com.midhun.remindly.data.nextOccurrence
import com.midhun.remindly.util.dayLabel
import com.midhun.remindly.util.formatTime
import com.midhun.remindly.util.toEpochMillis
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale

/**
 * Repeat options in the add/edit sheet. The selected [Recurrence] is the single source of truth:
 * choosing another kind replaces it (so old weekday selections are dropped), and toggling a day
 * produces a new [Recurrence.Weekly] value.
 */
@Composable
fun RepeatSelector(
    recurrence: Recurrence,
    dateTime: LocalDateTime,
    now: Long,
    onSelect: (Recurrence) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val labels = listOf("Does not repeat", "Daily", "Weekly", "Monthly")

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(colors.surfaceVariant)
                .padding(4.dp)
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            labels.forEachIndexed { index, label ->
                val selected = when (recurrence) {
                    Recurrence.None -> index == 0
                    Recurrence.Daily -> index == 1
                    is Recurrence.Weekly -> index == 2
                    is Recurrence.Monthly -> index == 3
                }
                val container by animateColorAsState(
                    targetValue = if (selected) colors.primary else Color.Transparent,
                    label = "repeatOption"
                )
                val content = if (selected) colors.onPrimary else colors.onSurface

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(container)
                        .selectable(
                            selected = selected,
                            role = Role.RadioButton,
                            onClick = {
                                onSelect(
                                    when (index) {
                                        1 -> Recurrence.Daily
                                        // Keep the existing weekdays when re-selecting Weekly.
                                        2 -> (recurrence as? Recurrence.Weekly)
                                            ?: Recurrence.Weekly(emptySet())
                                        3 -> Recurrence.Monthly(dateTime.dayOfMonth)
                                        else -> Recurrence.None
                                    }
                                )
                            }
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(label, style = MaterialTheme.typography.labelLarge, color = content)
                }
            }
        }

        when (recurrence) {
            is Recurrence.Weekly -> {
                Text(
                    text = "Repeat on",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    DayOfWeek.entries.forEach { day ->
                        val selected = day in recurrence.daysOfWeek
                        val container by animateColorAsState(
                            targetValue = if (selected) colors.primary else colors.surfaceVariant,
                            label = "weekdayOption"
                        )
                        val content = if (selected) colors.onPrimary else colors.onSurfaceVariant
                        val shortName = day.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(container)
                                .selectable(
                                    selected = selected,
                                    role = Role.Checkbox,
                                    onClick = {
                                        val days = recurrence.daysOfWeek
                                        onSelect(
                                            Recurrence.Weekly(
                                                if (day in days) days - day else days + day
                                            )
                                        )
                                    }
                                )
                                .height(36.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = shortName,
                                style = MaterialTheme.typography.labelSmall,
                                color = content
                            )
                        }
                    }
                }
            }

            Recurrence.Daily -> Text(
                text = "Repeats every day at ${formatTime(dateTime)}.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )

            is Recurrence.Monthly -> Text(
                text = "Repeats monthly on day ${dateTime.dayOfMonth}, at ${formatTime(dateTime)}.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )

            Recurrence.None -> Unit
        }

        // Read-only preview from the Step 2 calculation; nothing is scheduled here.
        if (recurrence != Recurrence.None) {
            val preview = Reminder(
                title = "",
                triggerAtMillis = dateTime.toEpochMillis(),
                recurrence = when (recurrence) {
                    // Keep the displayed day in step with a changed date.
                    is Recurrence.Monthly -> Recurrence.Monthly(dateTime.dayOfMonth)
                    else -> recurrence
                }
            ).nextOccurrence(now)
            if (preview != null) {
                Text(
                    text = "Next: ${dayLabel(preview, now)}, ${formatTime(preview)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
        }
    }
}
