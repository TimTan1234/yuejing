package com.yuejing.reader.core.model

enum class RemoteProtocol { WEBDAV, OPDS }

data class RemoteLibrary(
    val id: String,
    val name: String,
    val protocol: RemoteProtocol,
    val baseUrl: String,
    val username: String?,
    val hasPassword: Boolean,
    val trustedCertSha256: String?,
    val lastSyncAt: Long?,
)
