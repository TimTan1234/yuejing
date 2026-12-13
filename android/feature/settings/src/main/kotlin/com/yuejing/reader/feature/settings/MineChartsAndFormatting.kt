package com.yuejing.reader.feature.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yuejing.reader.core.data.DayStat
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal sealed interface ReadingDurationPart {
    data object UnderOneMinute : ReadingDurationPart
    data class Minutes(val minutes: Long) : ReadingDurationPart
    data class HoursMinutes(val hours: Long, val minutes: Long) : ReadingDurationPart
}

internal fun classifyReadingDuration(seconds: Long): ReadingDurationPart {
    val safeSeconds = seconds.coerceAtLeast(0L)
    if (safeSeconds in 1L..59L) {
        return ReadingDurationPart.UnderOneMinute
    }
    val totalMinutes = safeSeconds / 60L
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return if (hours > 0L) {
        ReadingDurationPart.HoursMinutes(hours = hours, minutes = minutes)
    } else {
        ReadingDurationPart.Minutes(minutes = minutes)
    }
}

@Composable
internal fun formatReadingDuration(seconds: Long): String = when (val part = classifyReadingDuration(seconds)) {
    ReadingDurationPart.UnderOneMinute -> stringResource(R.string.mine_duration_under_minute)
    is ReadingDurationPart.HoursMinutes -> stringResource(
        R.string.mine_duration_hours_minutes,
        part.hours,
        part.minutes,
    )
    is ReadingDurationPart.Minutes -> stringResource(R.string.mine_duration_minutes, part.minutes)
}

internal fun formatFileSize(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe < 1024L -> "$safe B"
        safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
        safe < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
        else -> String.format(Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
    }
}

/**
 * 近 7 天柱状图：每天一根圆角柱，今天用朱砂红（primary），其余中性灰，柱下标「一」到「日」。
 */
@Composable
internal fun SevenDayBarChart(
    days: List<DayStat>,
    todayEpochDay: Long,
    modifier: Modifier = Modifier,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
    val baselineColor = YueJingThemeTokens.extendedColors.divider

    val displayDays = if (days.size == 7) {
        days
    } else {
        val byDay = days.associateBy { it.epochDay }
        (0..6).map { offset ->
            val d = todayEpochDay - (6 - offset)
            byDay[d] ?: DayStat(d, 0L)
        }
    }
    val maxSeconds = displayDays.maxOfOrNull { it.seconds }?.coerceAtLeast(1L) ?: 1L

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(84.dp),
        ) {
            val count = displayDays.size
            val slotWidth = size.width / count
            val barWidth = (slotWidth * 0.42f).coerceAtMost(24.dp.toPx())
            val maxBarHeight = size.height - 6.dp.toPx()
            val minBarHeight = 3.dp.toPx()
            val corner = CornerRadius(4.dp.toPx(), 4.dp.toPx())

            drawLine(
                color = baselineColor,
                start = Offset(0f, size.height - 1f),
                end = Offset(size.width, size.height - 1f),
                strokeWidth = 1f,
            )

            displayDays.forEachIndexed { idx, stat ->
                val isToday = stat.epochDay == todayEpochDay
                val ratio = (stat.seconds.toFloat() / maxSeconds.toFloat()).coerceIn(0f, 1f)
                val barHeight = if (stat.seconds > 0L) {
                    (maxBarHeight * ratio).coerceAtLeast(minBarHeight)
                } else {
                    minBarHeight
                }
                val left = idx * slotWidth + (slotWidth - barWidth) / 2f
                val top = size.height - barHeight
                drawRoundRect(
                    color = if (isToday) primaryColor else inactiveColor,
                    topLeft = Offset(left, top),
                    size = Size(barWidth, barHeight),
                    cornerRadius = corner,
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            for (stat in displayDays) {
                val isToday = stat.epochDay == todayEpochDay
                val label = weekdayLabel(LocalDate.ofEpochDay(stat.epochDay).dayOfWeek)
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isToday) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/**
 * 近 30 天柱状图（Compose Canvas 自绘）。
 */
@Composable
internal fun ThirtyDayBarChart(
    days: List<DayStat>,
    todayEpochDay: Long,
    modifier: Modifier = Modifier,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
    val baselineColor = YueJingThemeTokens.extendedColors.divider

    val displayDays = if (days.size == 30) {
        days
    } else {
        val byDay = days.associateBy { it.epochDay }
        (0..29).map { offset ->
            val d = todayEpochDay - (29 - offset)
            byDay[d] ?: DayStat(d, 0L)
        }
    }
    val maxSeconds = displayDays.maxOfOrNull { it.seconds }?.coerceAtLeast(1L) ?: 1L
    val dateFmt = DateTimeFormatter.ofPattern("MM-dd")

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(128.dp),
        ) {
            val count = displayDays.size
            val slotWidth = size.width / count
            val barWidth = (slotWidth * 0.58f).coerceAtLeast(2.dp.toPx())
            val maxBarHeight = size.height - 6.dp.toPx()
            val minBarHeight = 2.dp.toPx()
            val corner = CornerRadius(2.dp.toPx(), 2.dp.toPx())

            drawLine(
                color = baselineColor,
                start = Offset(0f, size.height - 1f),
                end = Offset(size.width, size.height - 1f),
                strokeWidth = 1f,
            )

            displayDays.forEachIndexed { idx, stat ->
                val isToday = stat.epochDay == todayEpochDay
                val ratio = (stat.seconds.toFloat() / maxSeconds.toFloat()).coerceIn(0f, 1f)
                val barHeight = if (stat.seconds > 0L) {
                    (maxBarHeight * ratio).coerceAtLeast(minBarHeight)
                } else {
                    minBarHeight
                }
                val left = idx * slotWidth + (slotWidth - barWidth) / 2f
                val top = size.height - barHeight
                drawRoundRect(
                    color = if (isToday) primaryColor else inactiveColor,
                    topLeft = Offset(left, top),
                    size = Size(barWidth, barHeight),
                    cornerRadius = corner,
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val startDate = LocalDate.ofEpochDay(displayDays.first().epochDay).format(dateFmt)
            val midDate = LocalDate.ofEpochDay(displayDays[14].epochDay).format(dateFmt)
            val endDate = LocalDate.ofEpochDay(displayDays.last().epochDay).format(dateFmt)
            Text(
                text = startDate,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = midDate,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = endDate,
                style = MaterialTheme.typography.labelSmall,
                color = primaryColor,
            )
        }
    }
}

@Composable
private fun weekdayLabel(dayOfWeek: DayOfWeek): String = when (dayOfWeek) {
    DayOfWeek.MONDAY -> stringResource(R.string.mine_weekday_mon)
    DayOfWeek.TUESDAY -> stringResource(R.string.mine_weekday_tue)
    DayOfWeek.WEDNESDAY -> stringResource(R.string.mine_weekday_wed)
    DayOfWeek.THURSDAY -> stringResource(R.string.mine_weekday_thu)
    DayOfWeek.FRIDAY -> stringResource(R.string.mine_weekday_fri)
    DayOfWeek.SATURDAY -> stringResource(R.string.mine_weekday_sat)
    DayOfWeek.SUNDAY -> stringResource(R.string.mine_weekday_sun)
}
