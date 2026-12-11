package com.yuejing.reader.core.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.yuejing.reader.core.database.BookSourceDao
import com.yuejing.reader.core.database.BookSourceEntity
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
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

@Singleton
class BookSourceRepository @Inject internal constructor(
    @ApplicationContext private val context: Context,
    private val database: YueJingDatabase,
    private val sourceDao: BookSourceDao,
    private val subscriptionDao: SourceSubscriptionDao,
    private val builtinStore: BuiltinSourceDataSource,
    private val client: OkHttpClient,
) {
    fun observeSources(): Flow<List<BookSourceItem>> =
        sourceDao.observeActive().map { list -> list.map { it.toItem() } }

    fun observeGroups(): Flow<List<String>> =
        sourceDao.observeActive().map { list -> splitGroups(list.map { it.group }) }

    suspend fun importFromText(text: String): SourceImportResult = importText(text, null, false)

    suspend fun importFromUri(uri: Uri): SourceImportResult {
        val text = withContext(Dispatchers.IO) {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("无法读取文件")
            input.use { it.readBytes().toString(Charsets.UTF_8) }
        }
        return importText(text, null, false)
    }

    suspend fun importFromUrl(url: String): SourceImportResult = importText(download(url), null, false)

    suspend fun setEnabled(ids: Collection<String>, enabled: Boolean) {
        val now = System.currentTimeMillis()
        database.withTransaction {
            ids.chunked(SQL_CHUNK).forEach { sourceDao.setEnabled(it, enabled, now) }
        }
    }

    suspend fun delete(ids: Collection<String>) {
        val now = System.currentTimeMillis()
        database.withTransaction {
            ids.chunked(SQL_CHUNK).forEach { sourceDao.softDelete(it, now) }
        }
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
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        subscriptionDao.upsert(SourceSubscriptionEntity(id, name, url, null, now, false))
        return refreshSubscription(id)
    }

    suspend fun refreshSubscription(id: String): SourceImportResult {
        val sub = subscriptionDao.getById(id) ?: throw IllegalArgumentException("订阅不存在")
        return importText(download(sub.url), id, true)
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
        database.withTransaction {
            subscriptionDao.softDelete(id, now)
            if (deleteSources) sourceDao.softDeleteBySubscription(id, now) else sourceDao.detachSubscription(id)
        }
    }

    suspend fun ensureBuiltinSources() {
        val bytes = withContext(Dispatchers.IO) {
            try {
                context.assets.open(BUILTIN_ASSET).use { it.readBytes() }
            } catch (_: IOException) {
                null
            }
        } ?: return
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        if (builtinStore.getHash() == hash) return
        val text = bytes.toString(Charsets.UTF_8)
        val parsed = parse(text)
        if (parsed.sources.isEmpty() && parsed.invalidCount == 0) return
        importText(text, BUILTIN_SUBSCRIPTION_ID, false)
        builtinStore.setHash(hash)
    }

    private fun parse(text: String) = try {
        BookSourceJson.parse(text)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw IllegalArgumentException("不是有效的书源 JSON", e)
    }

    /**
     * [subscriptionId] null keeps each existing source's own subscription. [prune] soft-deletes the
     * subscription's sources missing from [text] and stamps its lastFetchedAt.
     */
    private suspend fun importText(text: String, subscriptionId: String?, prune: Boolean): SourceImportResult {
        val parsed = withContext(Dispatchers.Default) { parse(text) }
        if (parsed.sources.isEmpty() && parsed.invalidCount == 0) {
            throw IllegalArgumentException("不是有效的书源 JSON")
        }
        val rows = withContext(Dispatchers.Default) {
            parsed.sources.associateBy { it.source.bookSourceUrl }.values.toList()
        }
        val now = System.currentTimeMillis()
        return database.withTransaction {
            val existing = sourceDao.getAllIncludingDeleted().associateBy { it.url }
            var added = 0
            var updated = 0
            val entities = rows.map { (source, raw) ->
                val old = existing[source.bookSourceUrl]
                if (old == null) added++ else updated++
                BookSourceEntity(
                    id = old?.id ?: UUID.randomUUID().toString(),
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
            var removed = 0
            if (prune && subscriptionId != null) {
                val kept = entities.map { it.id }.toSet()
                val gone = sourceDao.activeIdsBySubscription(subscriptionId).filter { it !in kept }
                gone.chunked(SQL_CHUNK).forEach { sourceDao.softDelete(it, now) }
                removed = gone.size
                subscriptionDao.getById(subscriptionId)?.let {
                    subscriptionDao.upsert(it.copy(lastFetchedAt = now, updatedAt = now))
                }
            }
            SourceImportResult(added, updated, parsed.invalidCount, removed)
        }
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

    private fun BookSourceEntity.toItem() = BookSourceItem(
        id = id, name = name, url = url, group = group, enabled = enabled,
        supported = supported, hasJs = hasJs, subscriptionId = subscriptionId, weight = weight,
    )
}
