package com.yuejing.reader.feature.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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

internal data class ChartSummary(
    val totalSeconds: Long,
    val peakDay: DayStat?,
    val activeDays: Int,
)

internal fun summarizeChartStats(days: List<DayStat>): ChartSummary {
    var total = 0L
    var peak: DayStat? = null
    var active = 0
    for (day in days) {
        val sec = day.seconds.coerceAtLeast(0L)
        total += sec
        if (sec > 0L) {
            active++
            if (peak == null || sec > peak.seconds) {
                peak = day
            }
        }
    }
    return ChartSummary(totalSeconds = total, peakDay = peak, activeDays = active)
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
 * 近 7 天柱状图：支持点选查看准确日期和时长、顶部摘要以及完整无障碍语义。
 */
@Composable
internal fun SevenDayBarChart(
    days: List<DayStat>,
    todayEpochDay: Long,
    modifier: Modifier = Modifier,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val selectedColor = YueJingThemeTokens.extendedColors.goldAccent
    val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
    val baselineColor = YueJingThemeTokens.extendedColors.divider

    val displayDays = remember(days, todayEpochDay) {
        if (days.size == 7) {
            days
        } else {
            val byDay = days.associateBy { it.epochDay }
            (0..6).map { offset ->
                val d = todayEpochDay - (6 - offset)
                byDay[d] ?: DayStat(d, 0L)
            }
        }
    }
    val summary = remember(displayDays) { summarizeChartStats(displayDays) }
    val maxSeconds = displayDays.maxOfOrNull { it.seconds }?.coerceAtLeast(1L) ?: 1L
    var selectedIdx by remember(todayEpochDay) { mutableStateOf<Int?>(null) }
    val dateFmt = remember { DateTimeFormatter.ofPattern("MM-dd") }

    val startLabel = LocalDate.ofEpochDay(displayDays.first().epochDay).format(dateFmt)
    val endLabel = LocalDate.ofEpochDay(displayDays.last().epochDay).format(dateFmt)
    val a11yDescription = if (summary.totalSeconds > 0L && summary.peakDay != null) {
        val peakDate = LocalDate.ofEpochDay(summary.peakDay.epochDay).format(dateFmt)
        stringResource(
            R.string.mine_chart_a11y_summary,
            startLabel,
            endLabel,
            formatReadingDuration(summary.totalSeconds),
            formatReadingDuration(summary.peakDay.seconds),
            peakDate,
        )
    } else {
        stringResource(R.string.mine_chart_a11y_empty, startLabel, endLabel)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = a11yDescription
            },
    ) {
        ChartSummaryStrip(
            displayDays = displayDays,
            selectedIdx = selectedIdx,
            summary = summary,
            dateFmt = dateFmt,
        )

        Spacer(modifier = Modifier.height(6.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(84.dp)
                .pointerInput(displayDays) {
                    detectTapGestures { offset ->
                        if (size.width > 0 && displayDays.isNotEmpty()) {
                            val idx = ((offset.x / size.width) * displayDays.size)
                                .toInt()
                                .coerceIn(0, displayDays.lastIndex)
                            selectedIdx = if (selectedIdx == idx) null else idx
                        }
                    }
                },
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
                val isSelected = selectedIdx == idx
                val ratio = (stat.seconds.toFloat() / maxSeconds.toFloat()).coerceIn(0f, 1f)
                val barHeight = if (stat.seconds > 0L) {
                    (maxBarHeight * ratio).coerceAtLeast(minBarHeight)
                } else {
                    minBarHeight
                }
                val left = idx * slotWidth + (slotWidth - barWidth) / 2f
                val top = size.height - barHeight
                val barColor = when {
                    isSelected -> selectedColor
                    isToday -> primaryColor
                    else -> inactiveColor
                }
                drawRoundRect(
                    color = barColor,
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
            displayDays.forEachIndexed { idx, stat ->
                val isToday = stat.epochDay == todayEpochDay
                val isSelected = selectedIdx == idx
                val label = weekdayLabel(LocalDate.ofEpochDay(stat.epochDay).dayOfWeek)
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isToday || isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = when {
                        isSelected -> MaterialTheme.colorScheme.onSurface
                        isToday -> primaryColor
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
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
 * 近 30 天柱状图（支持点选单日查看准确日期/时长 + 顶部摘要 + 无障碍语义）。
 */
@Composable
internal fun ThirtyDayBarChart(
    days: List<DayStat>,
    todayEpochDay: Long,
    modifier: Modifier = Modifier,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val selectedColor = YueJingThemeTokens.extendedColors.goldAccent
    val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
    val baselineColor = YueJingThemeTokens.extendedColors.divider

    val displayDays = remember(days, todayEpochDay) {
        if (days.size == 30) {
            days
        } else {
            val byDay = days.associateBy { it.epochDay }
            (0..29).map { offset ->
                val d = todayEpochDay - (29 - offset)
                byDay[d] ?: DayStat(d, 0L)
            }
        }
    }
    val summary = remember(displayDays) { summarizeChartStats(displayDays) }
    val maxSeconds = displayDays.maxOfOrNull { it.seconds }?.coerceAtLeast(1L) ?: 1L
    var selectedIdx by remember(todayEpochDay) { mutableStateOf<Int?>(null) }
    val dateFmt = remember { DateTimeFormatter.ofPattern("MM-dd") }

    val startDate = LocalDate.ofEpochDay(displayDays.first().epochDay).format(dateFmt)
    val midDate = LocalDate.ofEpochDay(displayDays[14].epochDay).format(dateFmt)
    val endDate = LocalDate.ofEpochDay(displayDays.last().epochDay).format(dateFmt)
    val a11yDescription = if (summary.totalSeconds > 0L && summary.peakDay != null) {
        val peakDate = LocalDate.ofEpochDay(summary.peakDay.epochDay).format(dateFmt)
        stringResource(
            R.string.mine_chart_a11y_summary,
            startDate,
            endDate,
            formatReadingDuration(summary.totalSeconds),
            formatReadingDuration(summary.peakDay.seconds),
            peakDate,
        )
    } else {
        stringResource(R.string.mine_chart_a11y_empty, startDate, endDate)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = a11yDescription
            },
    ) {
        ChartSummaryStrip(
            displayDays = displayDays,
            selectedIdx = selectedIdx,
            summary = summary,
            dateFmt = dateFmt,
        )

        Spacer(modifier = Modifier.height(6.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(128.dp)
                .pointerInput(displayDays) {
                    detectTapGestures { offset ->
                        if (size.width > 0 && displayDays.isNotEmpty()) {
                            val idx = ((offset.x / size.width) * displayDays.size)
                                .toInt()
                                .coerceIn(0, displayDays.lastIndex)
                            selectedIdx = if (selectedIdx == idx) null else idx
                        }
                    }
                },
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
                val isSelected = selectedIdx == idx
                val ratio = (stat.seconds.toFloat() / maxSeconds.toFloat()).coerceIn(0f, 1f)
                val barHeight = if (stat.seconds > 0L) {
                    (maxBarHeight * ratio).coerceAtLeast(minBarHeight)
                } else {
                    minBarHeight
                }
                val left = idx * slotWidth + (slotWidth - barWidth) / 2f
                val top = size.height - barHeight
                val barColor = when {
                    isSelected -> selectedColor
                    isToday -> primaryColor
                    else -> inactiveColor
                }
                drawRoundRect(
                    color = barColor,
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
private fun ChartSummaryStrip(
    displayDays: List<DayStat>,
    selectedIdx: Int?,
    summary: ChartSummary,
    dateFmt: DateTimeFormatter,
) {
    val selectedStat = selectedIdx?.let { displayDays.getOrNull(it) }
    val summaryText = when {
        selectedStat != null -> {
            val dateLabel = LocalDate.ofEpochDay(selectedStat.epochDay).format(dateFmt)
            stringResource(
                R.string.mine_chart_selected_day,
                dateLabel,
                formatReadingDuration(selectedStat.seconds),
            )
        }
        summary.totalSeconds > 0L && summary.peakDay != null -> {
            stringResource(
                R.string.mine_chart_summary,
                formatReadingDuration(summary.totalSeconds),
                formatReadingDuration(summary.peakDay.seconds),
            )
        }
        else -> stringResource(R.string.mine_chart_zero)
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = summaryText,
            style = MaterialTheme.typography.labelSmall,
            color = if (selectedStat != null) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            fontWeight = if (selectedStat != null) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
