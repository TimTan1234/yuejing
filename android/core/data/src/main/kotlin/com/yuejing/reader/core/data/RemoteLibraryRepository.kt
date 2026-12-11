package com.yuejing.reader.core.data

import android.content.Context
import com.yuejing.reader.core.database.RemoteLibraryDao
import com.yuejing.reader.core.database.RemoteLibraryEntity
import com.yuejing.reader.core.model.RemoteLibrary
import com.yuejing.reader.core.model.RemoteProtocol
import com.yuejing.reader.core.remote.DavEntry
import com.yuejing.reader.core.remote.OpdsClient
import com.yuejing.reader.core.remote.OpdsFeed
import com.yuejing.reader.core.remote.OpdsSearch
import com.yuejing.reader.core.remote.RemoteCredentials
import com.yuejing.reader.core.remote.RemoteException
import com.yuejing.reader.core.remote.RemoteHttp
import com.yuejing.reader.core.remote.WebDavClient
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** fileName includes the .txt / .epub extension; it is the fallback title during import. */
data class RemoteBookRef(val url: String, val fileName: String)

data class DownloadProgress(
    val index: Int,
    val total: Int,
    val fileName: String,
    val bytes: Long,
    val totalBytes: Long?,
)

@Module
@InstallIn(SingletonComponent::class)
internal object RemoteHttpModule {
    @Provides
    @Singleton
    fun provideBaseHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
}

@Singleton
class RemoteLibraryRepository @Inject internal constructor(
    @ApplicationContext private val context: Context,
    private val dao: RemoteLibraryDao,
    private val cipher: CredentialCipher,
    private val baseClient: OkHttpClient,
    private val importer: BookImportRepository,
) {
    private val clients = ConcurrentHashMap<String, OkHttpClient>()

    fun observeAll(): Flow<List<RemoteLibrary>> = dao.observeAll().map { list -> list.map { it.toModel() } }

    suspend fun get(id: String): RemoteLibrary? = dao.getById(id)?.toModel()

    /** [password] null keeps the stored password; empty clears it. Returns the library id. */
    suspend fun save(
        id: String?,
        name: String,
        protocol: RemoteProtocol,
        baseUrl: String,
        username: String?,
        password: String?,
        trustedCertSha256: String?,
    ): String = withContext(Dispatchers.IO) {
        val existing = id?.let { dao.getById(it) }
        val encrypted = when {
            password == null -> existing?.encryptedPassword
            password.isEmpty() -> null
            else -> cipher.encrypt(password)
        }
        val entity = RemoteLibraryEntity(
            id = existing?.id ?: id ?: UUID.randomUUID().toString(),
            name = name,
            protocol = protocol,
            baseUrl = baseUrl,
            username = username,
            encryptedPassword = encrypted,
            trustedCertSha256 = trustedCertSha256,
            lastSyncAt = existing?.lastSyncAt,
            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
        )
        dao.upsert(entity)
        clients.remove(entity.id)
        entity.id
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        dao.deleteById(id)
        clients.remove(id)
        Unit
    }

    /** Tests unsaved form values. A null [password] with [existingId] uses the stored password. Throws [RemoteException]. */
    suspend fun testConnection(
        protocol: RemoteProtocol,
        baseUrl: String,
        username: String?,
        password: String?,
        trustedCertSha256: String?,
        existingId: String? = null,
    ) = withContext(Dispatchers.IO) {
        val plain = password
            ?: existingId?.let { dao.getById(it)?.encryptedPassword }?.let { cipher.decrypt(it) }
        val client = RemoteHttp.createClient(baseClient, credentials(username, plain), trustedCertSha256)
        when (protocol) {
            RemoteProtocol.WEBDAV -> WebDavClient(client).list(baseUrl)
            RemoteProtocol.OPDS -> OpdsClient(client).fetchFeed(baseUrl)
        }
        Unit
    }

    /** Stores only the fingerprint of a certificate the user has just confirmed. */
    suspend fun trustCertificate(id: String, sha256: String) = withContext(Dispatchers.IO) {
        dao.getById(id)?.let { dao.upsert(it.copy(trustedCertSha256 = sha256)) }
        clients.remove(id)
        Unit
    }

    suspend fun listWebDav(id: String, directoryUrl: String? = null): List<DavEntry> = withContext(Dispatchers.IO) {
        val (entity, client) = clientFor(id)
        WebDavClient(client).list(directoryUrl ?: entity.baseUrl)
    }

    suspend fun fetchOpds(id: String, url: String? = null): OpdsFeed = withContext(Dispatchers.IO) {
        val (entity, client) = clientFor(id)
        OpdsClient(client).fetchFeed(url ?: entity.baseUrl)
    }

    suspend fun searchOpds(id: String, search: OpdsSearch, query: String): OpdsFeed = withContext(Dispatchers.IO) {
        OpdsClient(clientFor(id).second).search(search, query)
    }

    /** Client with this library's auth and certificate rules, for image loading. */
    suspend fun httpClient(id: String): OkHttpClient = withContext(Dispatchers.IO) { clientFor(id).second }

    /** Downloads and imports [books] one by one; a failed book does not stop the others. */
    suspend fun downloadAndImport(
        id: String,
        books: List<RemoteBookRef>,
        onProgress: (DownloadProgress) -> Unit,
    ): ImportResult = withContext(Dispatchers.IO) {
        val (entity, client) = clientFor(id)
        val dir = File(context.cacheDir, "remote").apply { mkdirs() }
        var imported = 0
        val reusedTitles = mutableListOf<String>()
        val failures = mutableListOf<ImportFailure>()
        books.forEachIndexed { index, book ->
            val tmp = File(dir, "${UUID.randomUUID()}.tmp")
            try {
                // Blocking OkHttp call: runInterruptible lets leaving the screen abort the transfer.
                runInterruptible {
                    RemoteHttp.download(client, book.url, tmp) { bytes, total ->
                        onProgress(DownloadProgress(index + 1, books.size, book.fileName, bytes, total))
                    }
                }
                val reusedTitle = importer.importLocalFile(tmp, book.fileName)
                if (reusedTitle == null) imported++ else reusedTitles += reusedTitle
            } catch (e: CancellationException) {
                throw e
            } catch (e: RemoteException) {
                failures += ImportFailure(book.fileName, e.message ?: "下载失败")
            } catch (e: Exception) {
                failures += importer.classifyFailure(book.fileName, e)
            } finally {
                tmp.delete()
            }
        }
        dao.getById(entity.id)?.let { dao.upsert(it.copy(lastSyncAt = System.currentTimeMillis())) }
        ImportResult(imported, reusedTitles.size, failures, reusedTitles)
    }

    private suspend fun clientFor(id: String): Pair<RemoteLibraryEntity, OkHttpClient> {
        val entity = dao.getById(id) ?: throw RemoteException.Protocol("书库不存在")
        val client = clients.getOrPut(id) {
            val plain = entity.encryptedPassword?.let { cipher.decrypt(it) }
            RemoteHttp.createClient(baseClient, credentials(entity.username, plain), entity.trustedCertSha256)
        }
        return entity to client
    }

    private fun credentials(username: String?, password: String?): RemoteCredentials? =
        if (username.isNullOrEmpty() && password.isNullOrEmpty()) null
        else RemoteCredentials(username.orEmpty(), password.orEmpty())

    private fun RemoteLibraryEntity.toModel() = RemoteLibrary(
        id = id,
        name = name,
        protocol = protocol,
        baseUrl = baseUrl,
        username = username,
        hasPassword = encryptedPassword != null,
        trustedCertSha256 = trustedCertSha256,
        lastSyncAt = lastSyncAt,
    )
}
