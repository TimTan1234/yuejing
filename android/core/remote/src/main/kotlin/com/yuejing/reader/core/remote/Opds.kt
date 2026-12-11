package com.yuejing.reader.core.remote

import java.io.InputStream
import java.net.URLEncoder
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.w3c.dom.Element
import org.w3c.dom.Node

data class OpdsAcquisition(val url: String, val mimeType: String)

data class OpdsEntry(
    val id: String,
    val title: String,
    val author: String?,
    val summary: String?,
    val coverUrl: String?,
    val navigationUrl: String?,
    val acquisitions: List<OpdsAcquisition>,
)

data class OpdsSearch(val url: String, val isTemplate: Boolean)

data class OpdsFeed(
    val title: String,
    val entries: List<OpdsEntry>,
    val nextUrl: String?,
    val search: OpdsSearch?,
)

fun OpdsEntry.preferredAcquisition(): OpdsAcquisition? =
    acquisitions.firstOrNull { it.mimeType.isMime("application/epub+zip") }
        ?: acquisitions.firstOrNull { it.mimeType.isMime("text/plain") }

object OpdsParser {
    fun parseFeed(xml: InputStream, baseUrl: String): OpdsFeed {
        val base = baseUrl.toHttpUrlOrNull() ?: throw RemoteException.Protocol("OPDS 请求地址无效")
        val root = parseRemoteXml(xml, INVALID_FEED)
        if (!root.isElement(ATOM, "feed")) throw RemoteException.Protocol(INVALID_FEED)
        val links = root.links(base)
        return OpdsFeed(
            title = root.childText(ATOM, "title").orEmpty(),
            entries = root.children(ATOM, "entry").map { it.toEntry(base) }.toList(),
            nextUrl = links.firstOrNull { it.rel == "next" }?.url,
            search = links.firstOrNull { it.rel == "search" }?.let {
                OpdsSearch(it.url, SEARCH_TERMS in it.url)
            },
        )
    }

    fun parseOpenSearchTemplate(xml: InputStream, baseUrl: String): String? {
        val base = baseUrl.toHttpUrlOrNull() ?: throw RemoteException.Protocol("OpenSearch 请求地址无效")
        val root = parseRemoteXml(xml, "服务器返回的 OpenSearch 描述无效")
        val namespace = root.namespaceURI
        if (root.localName != "OpenSearchDescription" || namespace !in OPEN_SEARCH_NAMESPACES) return null
        return root.children(requireNotNull(namespace), "Url").firstNotNullOfOrNull { element ->
            if (!element.getAttribute("type").isMime("application/atom+xml")) return@firstNotNullOfOrNull null
            val template = element.getAttribute("template").trim()
            if (template.isEmpty()) null else base.resolveWithSearchTerms(template)
        }
    }

    private fun Element.toEntry(base: HttpUrl): OpdsEntry {
        val links = links(base)
        val acquisitions = links.filter { it.rel.startsWith(ACQUISITION) }.map { OpdsAcquisition(it.url, it.type) }
        val navigation = if (acquisitions.isEmpty()) {
            links.firstOrNull { it.type.isMime("application/atom+xml") && it.rel !in NON_NAVIGATION_RELS }?.url
        } else {
            null
        }
        return OpdsEntry(
            id = childText(ATOM, "id").orEmpty(),
            title = childText(ATOM, "title").orEmpty(),
            author = child(ATOM, "author")?.childText(ATOM, "name"),
            summary = child(ATOM, "summary")?.plainText() ?: child(ATOM, "content")?.plainText(),
            coverUrl = links.firstOrNull { it.rel == "$IMAGE/thumbnail" }?.url
                ?: links.firstOrNull { it.rel == IMAGE }?.url,
            navigationUrl = navigation,
            acquisitions = acquisitions,
        )
    }

    private data class Link(val rel: String, val url: String, val type: String)

    private fun Element.links(base: HttpUrl): List<Link> =
        children(ATOM, "link").mapNotNull { element ->
            val href = element.getAttribute("href").trim()
            if (href.isEmpty()) return@mapNotNull null
            val rel = element.getAttribute("rel")
            val url = if (rel == "search") base.resolveWithSearchTerms(href) else base.resolve(href)?.toString()
            url?.let { Link(rel, it, element.getAttribute("type")) }
        }.toList()

    private fun Element.plainText(): String? {
        val type = getAttribute("type")
        val text = if (type == "xhtml" || firstElementChildExists()) {
            buildString { appendXmlText(this@plainText) }
        } else {
            val source = textContent.orEmpty()
            if (type == "text" || (type.isEmpty() && '<' !in source)) source else {
                val withoutTags = HTML_TAG.replace(HTML_IGNORED.replace(source, "")) { match ->
                    if (match.groupValues[1].lowercase() in BLOCK_TAGS) " " else ""
                }
                HTML_ENTITY.replace(withoutTags) { match -> decodeHtmlEntity(match.groupValues[1]) ?: match.value }
            }
        }
        return WHITESPACE.replace(text, " ").trim().takeIf { it.isNotEmpty() }
    }

    private fun Element.firstElementChildExists(): Boolean {
        var node = firstChild
        while (node != null) {
            if (node is Element) return true
            node = node.nextSibling
        }
        return false
    }

    private fun StringBuilder.appendXmlText(parent: Element) {
        var node = parent.firstChild
        while (node != null) {
            when (node.nodeType) {
                Node.TEXT_NODE, Node.CDATA_SECTION_NODE -> append(node.nodeValue)
                Node.ELEMENT_NODE -> {
                    val element = node as Element
                    when (element.localName) {
                        "script", "style" -> Unit
                        else -> {
                            val isBlock = element.localName in BLOCK_TAGS
                            if (isBlock) append(' ')
                            appendXmlText(element)
                            if (isBlock) append(' ')
                        }
                    }
                }
            }
            node = node.nextSibling
        }
    }

    private fun decodeHtmlEntity(entity: String): String? {
        val codePoint = when {
            entity.startsWith("#x", ignoreCase = true) -> entity.substring(2).toIntOrNull(16)
            entity.startsWith('#') -> entity.substring(1).toIntOrNull()
            else -> return HTML_ENTITIES[entity]
        }
        return codePoint?.takeIf { Character.isValidCodePoint(it) && it !in 0xd800..0xdfff }
            ?.let { String(Character.toChars(it)) }
    }

    private const val ATOM = "http://www.w3.org/2005/Atom"
    private const val ACQUISITION = "http://opds-spec.org/acquisition"
    private const val IMAGE = "http://opds-spec.org/image"
    private const val INVALID_FEED = "服务器返回的 OPDS Atom 目录无效"
    private val OPEN_SEARCH_NAMESPACES = setOf("http://a9.com/-/spec/opensearch/1.1/", "http://a9.com/-/spec/opensearch/1.0/")
    private val NON_NAVIGATION_RELS = setOf("self", "next", "previous", "search", "via", "related")
    private val WHITESPACE = Regex("[\\s\u00a0]+")
    private val HTML_TAG = Regex("""<!--[\s\S]*?-->|</?([A-Za-z][A-Za-z0-9:-]*)(?:[^"'<>]|"[^"]*"|'[^']*')*>""")
    private val HTML_IGNORED = Regex("""(?is)<(script|style)\b[^>]*>.*?</\1\s*>""")
    private val HTML_ENTITY = Regex("""&(#x[0-9a-fA-F]+|#\d+|[A-Za-z]+);""")
    private val HTML_ENTITIES = mapOf("lt" to "<", "gt" to ">", "amp" to "&", "quot" to "\"", "apos" to "'", "nbsp" to " ")
    private val BLOCK_TAGS = setOf("p", "div", "br", "li", "ul", "ol", "blockquote", "h1", "h2", "h3", "h4", "h5", "h6")
}

class OpdsClient(private val client: OkHttpClient) {
    fun fetchFeed(url: String): OpdsFeed {
        val request = Request.Builder().url(httpsUrl(url))
            .header("Accept", "application/atom+xml")
            .build()
        return executeRemote(client, request) { response ->
            val body = response.body ?: throw RemoteException.Protocol("服务器未返回 OPDS 目录")
            OpdsParser.parseFeed(body.byteStream(), response.request.url.toString())
        }
    }

    fun search(search: OpdsSearch, query: String): OpdsFeed {
        val template = if (search.isTemplate) {
            search.url
        } else {
            val request = Request.Builder().url(httpsUrl(search.url))
                .header("Accept", "application/opensearchdescription+xml, application/xml")
                .build()
            executeRemote(client, request) { response ->
                val body = response.body ?: throw RemoteException.Protocol("服务器未返回 OpenSearch 描述")
                OpdsParser.parseOpenSearchTemplate(body.byteStream(), response.request.url.toString())
            } ?: throw RemoteException.Protocol("OpenSearch 描述缺少 Atom 搜索模板")
        }
        if (SEARCH_TERMS !in template) throw RemoteException.Protocol("OpenSearch 模板缺少搜索词参数")
        val encoded = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        return fetchFeed(template.replace(SEARCH_TERMS, encoded))
    }
}

private const val SEARCH_TERMS = "{searchTerms}"

private fun HttpUrl.resolveWithSearchTerms(href: String): String? =
    resolve(href)?.toString()?.replace("%7BsearchTerms%7D", SEARCH_TERMS, ignoreCase = true)

private fun String.isMime(type: String): Boolean = substringBefore(';').trim().equals(type, ignoreCase = true)
