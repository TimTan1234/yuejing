package com.yuejing.reader.core.data.telegram

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.SecureRandom

sealed interface TelegramSource {
    val id: Long
    val title: String
}

@Serializable
data class TelegramChannel(
    override val id: Long,
    override val title: String,
    internal val requiresMembership: Boolean = false,
) : TelegramSource

@Serializable
internal class TelegramConfig(
    val apiId: Int,
    val apiHash: String,
    val key: ByteArray,
    val owner: Long = 0,
    val channels: List<TelegramChannel> = emptyList(),
) {
    companion object {
        fun create(id: String, hash: String): TelegramConfig {
            val apiId = id.trim().toIntOrNull()?.takeIf { it > 0 } ?: fail(TelegramProblem.CONFIGURATION)
            if (!Regex("[0-9a-fA-F]{32}").matches(hash.trim())) fail(TelegramProblem.CONFIGURATION)
            return TelegramConfig(apiId, hash.trim().lowercase(), ByteArray(32).also(SecureRandom()::nextBytes))
        }
    }
}

/** The entire tree lives under noBackupFilesDir. Access is serialized by TelegramSession. */
internal class TelegramStore(
    private val root: File,
    private val encrypt: (String) -> String,
    private val decrypt: (String) -> String?,
) {
    val database = File(root, "db")
    val downloads = File(root, "files")
    val staging = File(root, "import")
    private val settings = File(root, "connection")

    fun load(): TelegramConfig? {
        if (!settings.exists()) return null
        val plain = decrypt(settings.readText()) ?: fail(TelegramProblem.STORAGE)
        return Json.decodeFromString<TelegramConfig>(plain)
    }

    fun save(config: TelegramConfig) {
        root.mkdirs()
        val tmp = File(root, "connection.tmp")
        try {
            tmp.writeText(encrypt(Json.encodeToString(config)))
            Files.move(tmp.toPath(), settings.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            tmp.delete()
        }
    }

    fun saveChannels(owner: Long, channels: List<TelegramChannel>) {
        val config = load() ?: fail(TelegramProblem.AUTH_REQUIRED)
        save(TelegramConfig(config.apiId, config.apiHash, config.key, owner, channels))
    }

    fun prepare() {
        // Clean interrupted copies only. TDLib owns the original downloads and database.
        staging.deleteRecursively()
        for (dir in listOf(database, downloads, staging)) {
            if (!dir.mkdirs() && !dir.isDirectory) fail(TelegramProblem.STORAGE)
        }
    }

    fun clear() {
        if (!root.deleteRecursively()) fail(TelegramProblem.STORAGE)
    }
}
