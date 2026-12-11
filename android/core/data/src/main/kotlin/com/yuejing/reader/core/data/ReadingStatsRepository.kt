package com.yuejing.reader.core.data

import androidx.room.withTransaction
import com.yuejing.reader.core.database.BookDao
import com.yuejing.reader.core.database.ReadingSessionDao
import com.yuejing.reader.core.database.ReadingSessionEntity
import com.yuejing.reader.core.database.YueJingDatabase
import com.yuejing.reader.core.datastore.DeviceIdDataSource
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class DayStat(val epochDay: Long, val seconds: Long)

data class ReadingOverview(
    val todaySeconds: Long,
    val totalSeconds: Long,
    val streakDays: Int,
    val last7Days: List<DayStat>,
)

data class BookTime(val bookId: String?, val title: String, val seconds: Long, val lastEpochDay: Long)

class ReadingStatsRepository @Inject constructor(
    private val database: YueJingDatabase,
    private val bookDao: BookDao,
    private val sessionDao: ReadingSessionDao,
    private val deviceId: DeviceIdDataSource,
) {
    /** Adds to the `(bookKey, epochDay, deviceId)` row. The caller splits intervals that cross midnight. */
    suspend fun addReadingTime(bookId: String, seconds: Long, epochDay: Long) {
        if (seconds <= 0) return
        val device = deviceId.get()
        database.withTransaction {
            val book = bookDao.getById(bookId) ?: return@withTransaction
            val now = System.currentTimeMillis()
            val existing = sessionDao.getByKey(book.bookKey, epochDay, device)
            if (existing != null) {
                sessionDao.update(existing.copy(durationSeconds = existing.durationSeconds + seconds, updatedAt = now))
            } else {
                sessionDao.insert(
                    ReadingSessionEntity(
                        id = UUID.randomUUID().toString(),
                        bookKey = book.bookKey,
                        dateEpochDay = epochDay,
                        durationSeconds = seconds,
                        deviceId = device,
                        updatedAt = now,
                    ),
                )
            }
        }
    }

    fun observeOverview(todayEpochDay: Long): Flow<ReadingOverview> = sessionDao.observeDayTotals().map { rows ->
        val byDay = rows.associate { it.dateEpochDay to it.seconds }
        var day = if ((byDay[todayEpochDay] ?: 0) > 0) todayEpochDay else todayEpochDay - 1
        var streak = 0
        while ((byDay[day] ?: 0) > 0) {
            streak++
            day--
        }
        ReadingOverview(
            todaySeconds = byDay[todayEpochDay] ?: 0,
            totalSeconds = byDay.values.sum(),
            streakDays = streak,
            last7Days = filled(byDay, todayEpochDay - 6, todayEpochDay),
        )
    }

    /** One entry per day in `[fromEpochDay, toEpochDay]`, zero for days without reading. */
    fun observeDaily(fromEpochDay: Long, toEpochDay: Long): Flow<List<DayStat>> =
        sessionDao.observeDayTotals().map { rows ->
            filled(rows.associate { it.dateEpochDay to it.seconds }, fromEpochDay, toEpochDay)
        }

    fun observeTopBooks(limit: Int): Flow<List<BookTime>> = sessionDao.observeBookTotals(limit).map { rows ->
        val byKey = bookDao.getAll().associateBy { it.bookKey }
        rows.map {
            val book = byKey[it.bookKey]
            BookTime(book?.id, book?.title ?: UNKNOWN_TITLE, it.seconds, it.lastEpochDay)
        }
    }

    private fun filled(byDay: Map<Long, Long>, from: Long, to: Long): List<DayStat> =
        (from..to).map { DayStat(it, byDay[it] ?: 0) }

    private companion object {
        const val UNKNOWN_TITLE = "未知书籍"
    }
}
