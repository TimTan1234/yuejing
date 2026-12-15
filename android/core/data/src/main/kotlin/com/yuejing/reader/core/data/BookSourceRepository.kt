package com.yuejing.reader.core.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.yuejing.reader.core.database.BookSourceDao
import com.yuejing.reader.core.database.BookSourceEntity
import com.yuejing.reader.core.database.SourceCheckResultDao
import com.yuejing.reader.core.database.SourceSubscriptionDao
import com.yuejing.reader.core.database.SourceSubscriptionEntity
import com.yuejing.reader.core.database.YueJingDatabase
import com.yuejing.reader.core.datastore.BuiltinSourceDataSource
import com.yuejing.reader.core.model.BookSourceItem
import com.yuejing.reader.core.model.SourceImportResult
import com.yuejing.reader.core.model.SourceSubscription
import com.yuejing.reader.core.source.BookSource
import com.yuejing.reader.core.source.BookSourceJson
import com.yuejing.reader.core.source.hasJs
import com.yuejing.reader.core.source.isSupported
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

private const val BUILTIN_SUBSCRIPTION_ID = "builtin"
private const val BUILTIN_ASSET = "sources/builtin.json"
private const val REFRESH_INTERVAL_MS = 24L * 60 * 60 * 1000
private const val SQL_CHUNK = 500

/** Splits comma-separated source group fields into trimmed, distinct, sorted names. */
internal fun splitGroups(fields: List<String?>): List<String> =
    fields.asSequence()
        .filterNotNull()
        .flatMap { it.split(',', '，') }
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .sorted()
        .toList()

internal enum class SubscriptionImportAction {
    /** 0 条有效书源（空数组 / 全部条目无效）：拒绝写入，不改库、不改刷新时间。 */
    REJECT_NO_VALID,
    /** 部分有效（>= 1 有效且 >= 1 无效）：只导入有效项并更新刷新时间，不移除缺失项。 */
    IMPORT_WITHOUT_PRUNE,
    /** 完整有效（>= 1 有效且 0 无效）：导入有效项、软删除本订阅缺失项并更新刷新时间。 */
    IMPORT_AND_PRUNE,
}

internal fun decideSubscriptionImport(validCount: Int, invalidCount: Int): SubscriptionImportAction = when {
    validCount <= 0 -> SubscriptionImportAction.REJECT_NO_VALID
    invalidCount > 0 -> SubscriptionImportAction.IMPORT_WITHOUT_PRUNE
    else -> SubscriptionImportAction.IMPORT_AND_PRUNE
}

@Singleton
class BookSourceRepository private constructor(
    private val context: Context?,
    private val sourceDao: BookSourceDao,
    private val subscriptionDao: SourceSubscriptionDao,
    private val checkResultDao: SourceCheckResultDao,
    private val builtinStore: BuiltinSourceDataSource?,
    private val client: OkHttpClient,
    private val runInTransaction: suspend (suspend () -> Any?) -> Any?,
) {
    @Inject
    internal constructor(
        @ApplicationContext context: Context,
        database: YueJingDatabase,
        sourceDao: BookSourceDao,
        subscriptionDao: SourceSubscriptionDao,
        checkResultDao: SourceCheckResultDao,
        builtinStore: BuiltinSourceDataSource,
        client: OkHttpClient,
    ) : this(
        context = context,
        sourceDao = sourceDao,
        subscriptionDao = subscriptionDao,
        checkResultDao = checkResultDao,
        builtinStore = builtinStore,
        client = client,
        runInTransaction = { block -> database.withTransaction { block() } },
    )

    internal constructor(
        sourceDao: BookSourceDao,
        subscriptionDao: SourceSubscriptionDao,
        checkResultDao: SourceCheckResultDao,
        client: OkHttpClient,
        runInTransaction: suspend (suspend () -> Any?) -> Any?,
    ) : this(
        context = null,
        sourceDao = sourceDao,
        subscriptionDao = subscriptionDao,
        checkResultDao = checkResultDao,
        builtinStore = null,
        client = client,
        runInTransaction = runInTransaction,
    )

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T> inTransaction(block: suspend () -> T): T = runInTransaction { block() } as T
    private val sourceHashCache = ConcurrentHashMap<String, Pair<String, String>>()

    fun observeSources(): Flow<List<BookSourceItem>> =
        combine(sourceDao.observeActive(), checkResultDao.observeAll()) { sources, results ->
            val bySourceId = results.associateBy { it.sourceId }
            sources.map { entity ->
                val hash = cachedSourceHash(entity.id, entity.rawLegadoJson)
                val checkInfo = bySourceId[entity.id].toCheckInfo(
                    supported = entity.supported,
                    currentSourceHash = hash,
                )
                entity.toItem(checkInfo)
            }
        }.flowOn(Dispatchers.Default)

    fun observeGroups(): Flow<List<String>> =
        sourceDao.observeActive().map { list -> splitGroups(list.map { it.group }) }

    suspend fun importFromText(text: String): SourceImportResult = importText(text, null)

    suspend fun importFromUri(uri: Uri): SourceImportResult {
        val ctx = context ?: throw IOException("无法读取文件")
        val text = withContext(Dispatchers.IO) {
            val input = ctx.contentResolver.openInputStream(uri) ?: throw IOException("无法读取文件")
            input.use { it.readBytes().toString(Charsets.UTF_8) }
        }
        return importText(text, null)
    }

    suspend fun importFromUrl(url: String): SourceImportResult = importText(download(url), null)

    suspend fun setEnabled(ids: Collection<String>, enabled: Boolean) {
        val now = System.currentTimeMillis()
        inTransaction {
            ids.chunked(SQL_CHUNK).forEach { sourceDao.setEnabled(it, enabled, now) }
        }
    }

    suspend fun delete(ids: Collection<String>) {
        val now = System.currentTimeMillis()
        inTransaction {
            ids.chunked(SQL_CHUNK).forEach { chunk ->
                sourceDao.softDelete(chunk, now)
                checkResultDao.deleteBySourceIds(chunk)
            }
        }
        ids.forEach { sourceHashCache.remove(it) }
    }

    suspend fun getSource(id: String): BookSource? = withContext(Dispatchers.IO) {
        val entity = sourceDao.getById(id) ?: return@withContext null
        BookSourceJson.decode(entity.rawLegadoJson).copy(enabled = entity.enabled)
    }

    fun observeSubscriptions(): Flow<List<SourceSubscription>> =
        combine(subscriptionDao.observeActive(), sourceDao.observeCountsBySubscription()) { subs, counts ->
            val byId = counts.associate { it.subscriptionId to it.count }
            subs.map { SourceSubscription(it.id, it.name, it.url, it.lastFetchedAt, byId[it.id] ?: 0) }
        }

    suspend fun addSubscription(name: String, url: String): SourceImportResult {
        val text = download(url)
        val id = UUID.randomUUID().toString()
        val newSub = SourceSubscriptionEntity(
            id = id,
            name = name,
            url = url,
            lastFetchedAt = null,
            updatedAt = 0L,
            isDeleted = false,
        )
        return importSubscriptionText(text = text, subscriptionId = id, newSubscription = newSub)
    }

    suspend fun refreshSubscription(id: String): SourceImportResult {
        val sub = subscriptionDao.getById(id) ?: throw IllegalArgumentException("订阅不存在")
        val text = download(sub.url)
        return importSubscriptionText(text = text, subscriptionId = id, newSubscription = null)
    }

    suspend fun refreshDueSubscriptions() {
        val threshold = System.currentTimeMillis() - REFRESH_INTERVAL_MS
        subscriptionDao.getAllActive()
            .filter { (it.lastFetchedAt ?: 0L) < threshold }
            .forEach { sub ->
                try {
                    refreshSubscription(sub.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // One failing subscription must not block the others.
                }
            }
    }

    suspend fun deleteSubscription(id: String, deleteSources: Boolean) {
        val now = System.currentTimeMillis()
        inTransaction {
            subscriptionDao.softDelete(id, now)
            if (deleteSources) {
                val removedIds = sourceDao.activeIdsBySubscription(id)
                sourceDao.softDeleteBySubscription(id, now)
                removedIds.chunked(SQL_CHUNK).forEach { checkResultDao.deleteBySourceIds(it) }
                removedIds.forEach { sourceHashCache.remove(it) }
            } else {
                sourceDao.detachSubscription(id)
            }
        }
    }

    suspend fun ensureBuiltinSources() {
        val ctx = context ?: return
        val store = builtinStore ?: return
        val bytes = withContext(Dispatchers.IO) {
            try {
                ctx.assets.open(BUILTIN_ASSET).use { it.readBytes() }
            } catch (_: IOException) {
                null
            }
        } ?: return
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        if (store.getHash() == hash) return
        val text = bytes.toString(Charsets.UTF_8)
        val parsed = parse(text)
        if (parsed.sources.isEmpty() && parsed.invalidCount == 0) return
        importText(text, BUILTIN_SUBSCRIPTION_ID)
        store.setHash(hash)
    }

    private fun parse(text: String) = try {
        BookSourceJson.parse(text)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw IllegalArgumentException("不是有效的书源 JSON", e)
    }

    /**
     * Non-subscription import (local file, clipboard, single URL, builtin).
     * [subscriptionId] null keeps each existing source's own subscription.
     */
    private suspend fun importText(text: String, subscriptionId: String?): SourceImportResult {
        val parsed = withContext(Dispatchers.Default) { parse(text) }
        if (parsed.sources.isEmpty() && parsed.invalidCount == 0) {
            throw IllegalArgumentException("不是有效的书源 JSON")
        }
        val rows = withContext(Dispatchers.Default) {
            parsed.sources.associateBy { it.source.bookSourceUrl }.values.toList()
        }
        val now = System.currentTimeMillis()
        return inTransaction {
            val (added, updated, _) = upsertParsedSourcesInTransaction(rows, subscriptionId, now)
            SourceImportResult(added, updated, parsed.invalidCount, 0)
        }
    }

    /**
     * Subscription import (both [addSubscription] and [refreshSubscription]).
     * Parses and validates outside the DB transaction; rejects responses with zero valid sources
     * without touching the database; prunes missing sources only when all entries are valid.
     */
    private suspend fun importSubscriptionText(
        text: String,
        subscriptionId: String,
        newSubscription: SourceSubscriptionEntity?,
    ): SourceImportResult {
        val parsed = withContext(Dispatchers.Default) { parse(text) }
        val action = decideSubscriptionImport(parsed.sources.size, parsed.invalidCount)
        if (action == SubscriptionImportAction.REJECT_NO_VALID) {
            throw IllegalArgumentException("订阅内容无有效书源")
        }
        val rows = withContext(Dispatchers.Default) {
            parsed.sources.associateBy { it.source.bookSourceUrl }.values.toList()
        }
        val now = System.currentTimeMillis()
        return inTransaction {
            val existingSub = if (newSubscription == null) {
                subscriptionDao.getById(subscriptionId) ?: throw IllegalArgumentException("订阅不存在")
            } else {
                null
            }
            if (newSubscription != null) {
                subscriptionDao.upsert(newSubscription.copy(lastFetchedAt = now, updatedAt = now))
            }
            val (added, updated, keptIds) = upsertParsedSourcesInTransaction(rows, subscriptionId, now)
            var removed = 0
            if (action == SubscriptionImportAction.IMPORT_AND_PRUNE) {
                val gone = sourceDao.activeIdsBySubscription(subscriptionId).filter { it !in keptIds }
                gone.chunked(SQL_CHUNK).forEach { chunk ->
                    sourceDao.softDelete(chunk, now)
                    checkResultDao.deleteBySourceIds(chunk)
                }
                gone.forEach { sourceHashCache.remove(it) }
                removed = gone.size
            }
            if (existingSub != null) {
                subscriptionDao.upsert(existingSub.copy(lastFetchedAt = now, updatedAt = now))
            }
            SourceImportResult(added, updated, parsed.invalidCount, removed)
        }
    }

    private suspend fun upsertParsedSourcesInTransaction(
        rows: List<com.yuejing.reader.core.source.ParsedSource>,
        subscriptionId: String?,
        now: Long,
    ): Triple<Int, Int, Set<String>> {
        val existing = sourceDao.getAllIncludingDeleted().associateBy { it.url }
        var added = 0
        var updated = 0
        val invalidatedCheckIds = ArrayList<String>()
        val entities = rows.map { (source, raw) ->
            val old = existing[source.bookSourceUrl]
            if (old == null) added++ else updated++
            val id = old?.id ?: UUID.randomUUID().toString()
            if (old != null && (old.isDeleted || old.rawLegadoJson != raw)) {
                invalidatedCheckIds.add(id)
            }
            BookSourceEntity(
                id = id,
                name = source.bookSourceName,
                url = source.bookSourceUrl,
                group = source.bookSourceGroup,
                enabled = old?.enabled ?: source.enabled,
                rawLegadoJson = raw,
                weight = source.weight,
                subscriptionId = subscriptionId ?: old?.subscriptionId,
                updatedAt = now,
                isDeleted = false,
                supported = source.isSupported(),
                hasJs = source.hasJs(),
            )
        }
        sourceDao.upsertAll(entities)
        invalidatedCheckIds.chunked(SQL_CHUNK).forEach { checkResultDao.deleteBySourceIds(it) }
        invalidatedCheckIds.forEach { sourceHashCache.remove(it) }
        return Triple(added, updated, entities.map { it.id }.toSet())
    }

    private suspend fun download(url: String): String {
        val httpUrl = url.trim().toHttpUrlOrNull() ?: throw IllegalArgumentException("网址无效")
        return runInterruptible(Dispatchers.IO) {
            try {
                client.newCall(Request.Builder().url(httpUrl).build()).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("下载失败：HTTP ${response.code}")
                    response.body?.string() ?: throw IOException("下载失败：响应为空")
                }
            } catch (e: IOException) {
                if (e.message?.startsWith("下载失败") == true) throw e
                throw IOException("网络请求失败：${e.message ?: e.javaClass.simpleName}", e)
            }
        }
    }

    private fun cachedSourceHash(sourceId: String, rawJson: String): String {
        val cached = sourceHashCache[sourceId]
        if (cached != null && cached.first == rawJson) return cached.second
        val computed = sha256Hex(rawJson)
        sourceHashCache[sourceId] = rawJson to computed
        return computed
    }

    private fun BookSourceEntity.toItem(checkInfo: com.yuejing.reader.core.model.SourceCheckInfo) = BookSourceItem(
        id = id, name = name, url = url, group = group, enabled = enabled,
        supported = supported, hasJs = hasJs, subscriptionId = subscriptionId, weight = weight,
        checkInfo = checkInfo,
    )
}
