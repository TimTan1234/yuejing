package com.yuejing.reader.core.data.backup

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class BackupManifest(
    val format: String,
    val version: Int,
    val createdAt: Long,
    val deviceId: String,
    val appVersion: String,
    val includesBookFiles: Boolean,
    val includesFonts: Boolean,
    val counts: Map<String, Int>,
)

object BackupJson {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
}
