package com.yuejing.reader.feature.library

import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException

internal object DiscoveryBoardDatePolicy {
    private val BEIJING_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
    internal const val MAX_FRESH_AGE_DAYS: Long = 2L

    fun isHistorical(
        boardDate: String,
        todayBeijing: LocalDate = LocalDate.now(BEIJING_ZONE),
    ): Boolean {
        val parsed = try {
            LocalDate.parse(boardDate)
        } catch (_: DateTimeParseException) {
            return false
        }
        return parsed.isBefore(todayBeijing.minusDays(MAX_FRESH_AGE_DAYS))
    }

    fun isFuture(
        boardDate: String,
        todayBeijing: LocalDate = LocalDate.now(BEIJING_ZONE),
    ): Boolean {
        val parsed = try {
            LocalDate.parse(boardDate)
        } catch (_: DateTimeParseException) {
            return false
        }
        return parsed.isAfter(todayBeijing)
    }
}
