package com.yuejing.reader.core.remote

import java.io.InputStream
import java.text.Collator
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class DavEntry(
    val url: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long?,
    val lastModified: Long?,
)

fun DavEntry.isSupportedBook(): Boolean =
    !isDirectory && (name.endsWith(".txt", ignoreCase = true) || name.endsWith(".epub", ignoreCase = true))

object WebDavParser {
    fun parseMultistatus(xml: InputStream, requestUrl: String): List<DavEntry> {
        val requested = requestUrl.toHttpUrlOrNull() ?: throw RemoteException.Protocol("WebDAV 请求地址无效")
        val base = requested.asDirectory()
        val root = parseRemoteXml(xml, "服务器返回的 WebDAV 列表无效")
        if (!root.isElement(DAV, "multistatus")) throw RemoteException.Protocol("服务器返回的 WebDAV 列表无效")
        return root.children(DAV, "response").mapNotNull { response ->
            val href = response.childText(DAV, "href") ?: return@mapNotNull null
            val target = base.resolve(href) ?: return@mapNotNull null
            if (target.scheme == base.scheme && target.host == base.host && target.port == base.port &&
                target.resourceSegments() == base.resourceSegments()
            ) return@mapNotNull null

            val status = response.childText(DAV, "status")
            if (status != null && !status.isSuccessStatus()) return@mapNotNull null
            val properties = response.children(DAV, "propstat")
                .filter { it.childText(DAV, "status")?.isSuccessStatus() == true }
                .mapNotNull { it.child(DAV, "prop") }
                .toList()
            if (properties.isEmpty()) return@mapNotNull null
            val isDirectory = properties.any {
                it.child(DAV, "resourcetype")?.child(DAV, "collection") != null
            }
            DavEntry(
                url = (if (isDirectory) target.asDirectory() else target).toString(),
                name = target.resourceSegments().lastOrNull() ?: return@mapNotNull null,
                isDirectory = isDirectory,
                size = properties.firstNotNullOfOrNull { it.childText(DAV, "getcontentlength")?.toLongOrNull() },
                lastModified = properties.firstNotNullOfOrNull {
                    it.childText(DAV, "getlastmodified")?.let(::parseHttpDate)
                },
            )
        }.toList()
    }

    private fun String.isSuccessStatus(): Boolean = STATUS_CODE.find(this)?.groupValues?.get(1)?.toIntOrNull()?.let { it in 200..299 } == true

    private fun parseHttpDate(value: String): Long? = try {
        ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
    } catch (_: DateTimeParseException) {
        null
    }

    private val STATUS_CODE = Regex("^HTTP/\\S+\\s+(\\d{3})(?:\\s|$)")
    private const val DAV = "DAV:"
}

class WebDavClient(private val client: OkHttpClient) {
    fun list(directoryUrl: String): List<DavEntry> {
        val url = httpsUrl(directoryUrl).asDirectory()
        val request = Request.Builder().url(url)
            .header("Depth", "1")
            .method("PROPFIND", PROPERTIES.toRequestBody("application/xml; charset=utf-8".toMediaType()))
            .build()
        return executeRemote(client, request) { response ->
            if (response.code != 207) throw RemoteException.Protocol("服务器未返回 WebDAV 207 列表")
            val body = response.body ?: throw RemoteException.Protocol("服务器未返回 WebDAV 列表")
            val collator = Collator.getInstance(Locale.CHINA)
            WebDavParser.parseMultistatus(body.byteStream(), response.request.url.toString())
                .sortedWith(compareByDescending<DavEntry> { it.isDirectory }
                    .thenComparator { left, right -> collator.compare(left.name, right.name) }
                    .thenBy { it.url })
        }
    }

    private companion object {
        const val PROPERTIES = """<?xml version="1.0" encoding="utf-8"?>
<d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop></d:propfind>"""
    }
}

private fun HttpUrl.asDirectory(): HttpUrl =
    if (encodedPath.endsWith('/')) this else newBuilder().addPathSegment("").build()

private fun HttpUrl.resourceSegments(): List<String> = pathSegments.dropLastWhile { it.isEmpty() }
