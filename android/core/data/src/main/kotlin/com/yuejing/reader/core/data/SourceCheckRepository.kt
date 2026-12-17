package com.yuejing.reader.core.data

import androidx.room.withTransaction
import com.yuejing.reader.core.database.BookSourceDao
import com.yuejing.reader.core.database.BookSourceEntity
import com.yuejing.reader.core.database.SourceCheckResultDao
import com.yuejing.reader.core.database.SourceCheckResultEntity
import com.yuejing.reader.core.database.YueJingDatabase
import com.yuejing.reader.core.model.SourceCheckErrorCode
import com.yuejing.reader.core.model.SourceCheckStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

const val SOURCE_CHECK_GLOBAL_CONCURRENCY = 5
private const val SOURCE_CHECK_SQL_CHUNK = 500

data class SourceBatchCheckProgress(
    val completed: Int,
    val total: Int,
    val abnormalCount: Int,
    val internalErrorCount: Int = 0,
    val networkSkipped: Int = 0,
)

internal interface SourceCheckStorage {
    suspend fun previousResult(id: String): SourceCheckResultEntity? = null
    suspend fun getActiveSource(id: String): BookSourceEntity?
    suspend fun commitCheckResult(
        sourceId: String,
        checkedHash: String,
        outcome: SourceCheckOutcome,
        checkedAt: Long,
    ): SourceCheckResultEntity?

    suspend fun disableVerifiedInvalidSources(
        candidateIds: List<String>,
        now: Long,
    ): Int
}

internal class RoomSourceCheckStorage(
    private val database: YueJingDatabase,
    private val sourceDao: BookSourceDao,
    private val checkResultDao: SourceCheckResultDao,
) : SourceCheckStorage {
    override suspend fun previousResult(id: String) = checkResultDao.getBySourceId(id)

    override suspend fun getActiveSource(id: String): BookSourceEntity? = sourceDao.getById(id)

    override suspend fun commitCheckResult(
        sourceId: String,
        checkedHash: String,
        outcome: SourceCheckOutcome,
        checkedAt: Long,
    ): SourceCheckResultEntity? = database.withTransaction {
        val current = sourceDao.getById(sourceId) ?: return@withTransaction null
        if (sha256Hex(current.rawLegadoJson) != checkedHash) return@withTransaction null
        val previous = checkResultDao.getBySourceId(sourceId)
            ?.takeIf { it.sourceHash == checkedHash }
        if (previous != null && previous.checkedAt > checkedAt) return@withTransaction null
        val next = SourceCheckEvaluator.evaluate(
            sourceId = sourceId,
            sourceHash = checkedHash,
            outcome = outcome,
            previous = previous,
            checkedAt = checkedAt,
        )
        checkResultDao.upsert(next)
        next
    }

    override suspend fun disableVerifiedInvalidSources(
        candidateIds: List<String>,
        now: Long,
    ): Int {
        val uniqueIds = candidateIds.distinct()
        if (uniqueIds.isEmpty()) return 0
        return database.withTransaction {
            val recordsById = uniqueIds.chunked(SOURCE_CHECK_SQL_CHUNK)
                .flatMap { checkResultDao.getBySourceIds(it) }
                .associateBy { it.sourceId }
            val validToDisable = ArrayList<String>()
            for (id in uniqueIds) {
                val entity = sourceDao.getById(id) ?: continue
                if (!entity.enabled || !entity.supported) continue
                val record = recordsById[id] ?: continue
                if (record.status != SourceCheckStatus.INVALID.name) continue
                if (record.sourceHash != sha256Hex(entity.rawLegadoJson)) continue
                validToDisable.add(id)
            }
            validToDisable.chunked(SOURCE_CHECK_SQL_CHUNK).forEach { chunk ->
                sourceDao.setEnabled(chunk, enabled = false, now = now)
            }
            validToDisable.size
        }
    }
}

@Singleton
class SourceCheckRepository internal constructor(
    private val storage: SourceCheckStorage,
    private val sourceChecker: SourceChecker,
    private val clock: SourceCheckClock = SystemSourceCheckClock,
    private val workerDispatcher: CoroutineDispatcher = Dispatchers.IO,
    maxGlobalConcurrency: Int = SOURCE_CHECK_GLOBAL_CONCURRENCY,
    private val singleSourceTimeoutMs: Long = DEFAULT_SINGLE_SOURCE_TIMEOUT_MS,
    private val offline: () -> Boolean = { false },
) {
    @Inject
    internal constructor(
        @dagger.hilt.android.qualifiers.ApplicationContext context: android.content.Context,
        database: YueJingDatabase,
        sourceDao: BookSourceDao,
        checkResultDao: SourceCheckResultDao,
        sourceChecker: SourceChecker,
    ) : this(
        offline = {
            context.getSystemService(android.net.ConnectivityManager::class.java)?.activeNetwork == null
        },
        storage = RoomSourceCheckStorage(database, sourceDao, checkResultDao),
        sourceChecker = sourceChecker,
        clock = SystemSourceCheckClock,
        workerDispatcher = Dispatchers.IO,
    )

    // Repository-scoped concurrency limits ensure overlapping calls can never exceed global/host caps.
    private val globalSemaphore = Semaphore(maxGlobalConcurrency)
    private val hostMutexes = ConcurrentHashMap<String, Mutex>()

    /**
     * Checks a fixed, deduplicated list of source IDs with global concurrency [SOURCE_CHECK_GLOBAL_CONCURRENCY]
     * and per-entry-host concurrency 1. Per-source read/init/check/commit errors are isolated so one bad item
     * never crashes or aborts the batch, and progress is monotonically emitted at most once per item.
     */
    suspend fun checkSources(
        sourceIds: List<String>,
        onProgress: (SourceBatchCheckProgress) -> Unit = {},
    ): SourceBatchCheckProgress {
        val targets = sourceIds.distinct()
        val total = targets.size
        if (total == 0) {
            return SourceBatchCheckProgress(completed = 0, total = 0, abnormalCount = 0, internalErrorCount = 0)
        }

        if (offline()) return SourceBatchCheckProgress(0, total, 0, networkSkipped = total)
        val pending = java.util.concurrent.ConcurrentLinkedQueue<suspend (Boolean) -> Unit>()
        val attempted = java.util.concurrent.atomic.AtomicInteger()
        val progressLock = Any()
        var completed = 0
        var abnormal = 0
        var internalErrors = 0

        fun settleAndEmit(isAbnormal: Boolean, isInternalError: Boolean, isCallerActive: Boolean) {
            val snapshot = synchronized(progressLock) {
                completed++
                if (isAbnormal) abnormal++
                if (isInternalError) internalErrors++
                SourceBatchCheckProgress(
                    completed = completed,
                    total = total,
                    abnormalCount = abnormal,
                    internalErrorCount = internalErrors,
                )
            }
            if (isCallerActive) {
                onProgress(snapshot)
            }
        }

        onProgress(SourceBatchCheckProgress(completed = 0, total = total, abnormalCount = 0, internalErrorCount = 0))

        supervisorScope {
            val jobs = targets.map { sourceId ->
                async(workerDispatcher) {
                    currentCoroutineContext().ensureActive()
                    var settled = false
                    try {
                        val snapshot = storage.getActiveSource(sourceId)
                        if (snapshot == null) {
                            settled = true
                            settleAndEmit(
                                isAbnormal = false,
                                isInternalError = false,
                                isCallerActive = currentCoroutineContext().isActive,
                            )
                            return@async
                        }
                        val sourceHash = sha256Hex(snapshot.rawLegadoJson)
                        val hostKey = normalizedEntryHost(snapshot.url)
                        val hostMutex = hostMutexes.computeIfAbsent(hostKey) { Mutex() }

                        val outcome = if (!snapshot.supported) {
                            SourceCheckOutcome.Unsupported
                        } else {
                            // Acquire host mutex before global semaphore so one slow host never starves others.
                            hostMutex.withLock {
                                currentCoroutineContext().ensureActive()
                                globalSemaphore.withPermit {
                                    currentCoroutineContext().ensureActive()
                                    val prior = storage.previousResult(sourceId)?.takeIf { it.sourceHash == sourceHash }
                                    sourceChecker.check(
                                        rawLegadoJson = snapshot.rawLegadoJson,
                                        timeoutMs = checkBudget(singleSourceTimeoutMs, prior),
                                    )
                                }
                            }
                        }

                        currentCoroutineContext().ensureActive()
                        if (outcome is SourceCheckOutcome.InternalError) {
                            settled = true
                            settleAndEmit(
                                isAbnormal = false,
                                isInternalError = true,
                                isCallerActive = currentCoroutineContext().isActive,
                            )
                            return@async
                        }

                        val checkedAt = clock.currentTimeMillis()
                        if (snapshot.supported) attempted.incrementAndGet()
                        suspend fun commit(skip: Boolean) {
                            currentCoroutineContext().ensureActive()
                            val saved = if (skip) null else storage.commitCheckResult(
                                sourceId, sourceHash, outcome, checkedAt,
                            )
                            settled = true
                            settleAndEmit(saved != null && isAbnormalStatus(saved.status), false, currentCoroutineContext().isActive)
                        }
                        // Wait for the batch denominator before writing even the first network failure.
                        if (outcome is SourceCheckOutcome.Failed &&
                            (outcome.errorCode == SourceCheckErrorCode.NETWORK_ERROR ||
                                outcome.errorCode == SourceCheckErrorCode.NETWORK_TIMEOUT)
                        ) {
                            pending.add { skip ->
                                try {
                                    commit(skip)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    if (!settled) settleAndEmit(false, true, currentCoroutineContext().isActive)
                                }
                            }
                        } else commit(false)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Isolate per-source read/init/check/storage exceptions:
                        // never mark source INVALID, never overwrite previous valid record, settle at most once.
                        if (!settled) {
                            settled = true
                            settleAndEmit(
                                isAbnormal = false,
                                isInternalError = true,
                                isCallerActive = currentCoroutineContext().isActive,
                            )
                        }
                    }
                }
            }
            try {
                jobs.awaitAll()
            } catch (e: CancellationException) {
                jobs.forEach { it.cancel() }
                jobs.forEach { runCatching { it.cancelAndJoin() } }
                throw e
            } catch (e: Exception) {
                jobs.forEach { it.cancel() }
                jobs.forEach { runCatching { it.cancelAndJoin() } }
                throw e
            }
        }

        val skipped = if (pending.isNotEmpty() &&
            (offline() || (pending.size >= 3 && pending.size * 2 >= attempted.get()))
        ) pending.size else 0
        pending.forEach { it(skipped > 0) }
        return synchronized(progressLock) {
            SourceBatchCheckProgress(
                completed = completed,
                total = total,
                abnormalCount = abnormal,
                internalErrorCount = internalErrors,
                networkSkipped = skipped,
            )
        }
    }

    /**
     * Re-verifies candidate IDs inside a transaction and disables only those that are still active,
     * enabled, supported, rule-unchanged, and in INVALID state. Returns the actual disabled count.
     */
    suspend fun disableInvalidSources(candidateIds: Collection<String>): Int =
        storage.disableVerifiedInvalidSources(
            candidateIds = candidateIds.distinct(),
            now = clock.currentTimeMillis(),
        )

    private fun isAbnormalStatus(status: String): Boolean =
        status == SourceCheckStatus.TEMPORARY.name || status == SourceCheckStatus.RESTRICTED.name ||
            status == SourceCheckStatus.PARTIAL.name ||
            status == SourceCheckStatus.SUSPECT.name ||
            status == SourceCheckStatus.INVALID.name
}

internal fun checkBudget(base: Long, prior: SourceCheckResultEntity?): Long {
    val slow = prior?.errorCode == SourceCheckErrorCode.NETWORK_TIMEOUT.name ||
        (prior?.totalLatencyMs ?: 0) >= base * 4 / 5
    return if (slow) base + base / 2 else base
}
