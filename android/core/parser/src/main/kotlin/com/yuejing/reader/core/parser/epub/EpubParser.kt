package com.yuejing.reader.core.parser.epub

import com.yuejing.reader.core.model.SourceType
import com.yuejing.reader.core.parser.ParagraphBlock
import com.yuejing.reader.core.parser.ParseException
import com.yuejing.reader.core.parser.ParsedBook
import com.yuejing.reader.core.parser.ParsedChapter
import com.yuejing.reader.core.parser.StyleSpan
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import java.io.File
import java.io.IOException
import java.util.zip.ZipException
import java.util.zip.ZipFile

object EpubParser {

    private const val CONTAINER_PATH = "META-INF/container.xml"
    private const val NCX_MEDIA_TYPE = "application/x-dtbncx+xml"

    fun parse(file: File): ParsedBook {
        if (!file.exists() || !file.isFile || file.length() == 0L) {
            throw ParseException("EPUB 文件不存在或为空")
        }

        val zip = openZip(file)
        return zip.use { zf ->
            val opfPath = parseContainerOpfPath(zf)
            val opfDoc = readXmlDocument(zf, opfPath, "EPUB 缺少 OPF 清单文件")

            val metadataElement = opfDoc.allElements.firstOrNull { localName(it) == "metadata" }
            val rawTitle = metadataElement?.allElements
                ?.firstOrNull { localName(it) == "title" && it.text().isNotBlank() }
                ?.text()?.trim()
            val bookTitle = rawTitle?.takeIf { it.isNotEmpty() }
                ?: file.nameWithoutExtension.ifBlank { "未命名书籍" }

            val author = metadataElement?.allElements
                ?.firstOrNull { localName(it) == "creator" && it.text().isNotBlank() }
                ?.text()?.trim()
                ?: ""

            val manifestById = LinkedHashMap<String, ManifestItem>()
            val manifestItems = mutableListOf<ManifestItem>()
            val manifestElement = opfDoc.allElements.firstOrNull { localName(it) == "manifest" }
            manifestElement?.children()?.filter { localName(it) == "item" }?.forEach { itemEl ->
                val id = itemEl.attr("id").trim()
                val rawHref = itemEl.attr("href").trim()
                if (id.isNotEmpty() && rawHref.isNotEmpty()) {
                    val resolvedHref = EpubPathUtils.resolvePath(opfPath, rawHref)
                    val mediaType = itemEl.attr("media-type").trim().lowercase()
                    val props = itemEl.attr("properties")
                        .trim()
                        .split(Regex("\\s+"))
                        .filter { it.isNotEmpty() }
                        .toSet()
                    val item = ManifestItem(id, resolvedHref, mediaType, props)
                    manifestById[id] = item
                    manifestItems += item
                }
            }

            val (coverBytes, coverExt) = extractCover(zf, opfPath, metadataElement, manifestById, manifestItems)

            val spineElement = opfDoc.allElements.firstOrNull { localName(it) == "spine" }
                ?: throw ParseException("EPUB 缺少 spine 目录结构")

            val tocByHref = parseTocMap(zf, spineElement, manifestById, manifestItems)

            val chapters = mutableListOf<ParsedChapter>()
            var lastTitle: String? = null
            var lastVolumeTitle: String? = null
            var chapterIndex = 0

            spineElement.children()
                .filter { localName(it) == "itemref" }
                .forEach { itemRef ->
                    val linear = itemRef.attr("linear").trim()
                    if (linear.equals("no", ignoreCase = true)) {
                        return@forEach
                    }
                    val idref = itemRef.attr("idref").trim()
                    val manifestItem = manifestById[idref] ?: return@forEach
                    val tocMatch = tocByHref[manifestItem.href]
                    val title = tocMatch?.title?.takeIf { it.isNotBlank() }
                        ?: lastTitle
                        ?: bookTitle
                    val volumeTitle = if (tocMatch != null) tocMatch.volumeTitle else lastVolumeTitle

                    chapters += ParsedChapter(
                        index = chapterIndex++,
                        title = title,
                        volumeTitle = volumeTitle,
                        byteStart = null,
                        byteEnd = null,
                        globalCharStart = null,
                        href = manifestItem.href,
                    )
                    lastTitle = title
                    lastVolumeTitle = volumeTitle
                }

            if (chapters.isEmpty()) {
                throw ParseException("EPUB 不包含可读章节")
            }

            ParsedBook(
                title = bookTitle,
                author = author,
                sourceType = SourceType.LOCAL_EPUB,
                charset = null,
                chapters = chapters,
                coverImage = coverBytes,
                coverExtension = coverExt,
            )
        }
    }

    fun readChapter(file: File, href: String): List<ParagraphBlock> {
        if (!file.exists() || !file.isFile || file.length() == 0L) {
            throw ParseException("EPUB 文件不存在或为空")
        }
        val normalizedHref = EpubPathUtils.normalizeZipPath(href)
        val zip = openZip(file)
        return zip.use { zf ->
            val entry = EpubPathUtils.findEntry(zf, normalizedHref)
                ?: throw ParseException("章节文件不存在：$normalizedHref")
            val doc = try {
                zf.getInputStream(entry).use { input ->
                    Jsoup.parse(input, null, "")
                }
            } catch (e: IOException) {
                throw ParseException("读取章节内容失败", e)
            }

            doc.select("script, style, noscript, head").remove()
            val root = doc.body() ?: doc
            val blocks = mutableListOf<ParagraphBlock>()
            val extractor = ChapterBlockExtractor(normalizedHref, blocks)
            extractor.extractChildren(root)
            extractor.flushInline()
            blocks
        }
    }

    fun readResource(file: File, zipPath: String): ByteArray? {
        if (!file.exists() || !file.isFile || file.length() == 0L) return null
        val normalized = EpubPathUtils.normalizeZipPath(zipPath)
        if (normalized.isEmpty()) return null
        return try {
            ZipFile(file).use { zf ->
                val entry = EpubPathUtils.findEntry(zf, normalized) ?: return null
                zf.getInputStream(entry).use { it.readBytes() }
            }
        } catch (_: IOException) {
            null
        }
    }

    private fun openZip(file: File): ZipFile = try {
        ZipFile(file)
    } catch (e: ZipException) {
        throw ParseException("EPUB 文件已损坏或格式无效", e)
    } catch (e: IOException) {
        throw ParseException("无法打开 EPUB 文件", e)
    }

    private fun parseContainerOpfPath(zip: ZipFile): String {
        val doc = readXmlDocument(zip, CONTAINER_PATH, "EPUB 缺少 container.xml")
        val fullPath = doc.allElements
            .firstOrNull { localName(it) == "rootfile" && it.hasAttr("full-path") }
            ?.attr("full-path")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: throw ParseException("EPUB container.xml 缺少 OPF 路径")
        return EpubPathUtils.normalizeZipPath(fullPath)
    }

    private fun readXmlDocument(zip: ZipFile, path: String, missingMessage: String): Document {
        val entry = EpubPathUtils.findEntry(zip, path) ?: throw ParseException(missingMessage)
        return try {
            zip.getInputStream(entry).use { input ->
                Jsoup.parse(input, null, "", Parser.xmlParser())
            }
        } catch (e: IOException) {
            throw ParseException("解析 EPUB 元数据失败", e)
        }
    }

    private fun extractCover(
        zip: ZipFile,
        opfPath: String,
        metadata: Element?,
        manifestById: Map<String, ManifestItem>,
        manifestItems: List<ManifestItem>,
    ): Pair<ByteArray?, String?> {
        // 1. 优先 EPUB3 properties="cover-image"
        val epub3Cover = manifestItems.firstOrNull { "cover-image" in it.properties }
        if (epub3Cover != null) {
            val bytes = readEntryBytes(zip, epub3Cover.href)
            if (bytes != null) {
                return bytes to inferImageExtension(epub3Cover.mediaType, epub3Cover.href)
            }
        }

        // 2. 回退 EPUB2 <meta name="cover" content="..."/>
        val coverMetaContent = metadata?.allElements
            ?.firstOrNull {
                localName(it) == "meta" && it.attr("name").trim().equals("cover", ignoreCase = true)
            }
            ?.attr("content")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return null to null

        val manifestCover = manifestById[coverMetaContent]
        val coverHref = manifestCover?.href ?: EpubPathUtils.resolvePath(opfPath, coverMetaContent)
        val bytes = readEntryBytes(zip, coverHref) ?: return null to null
        val ext = inferImageExtension(manifestCover?.mediaType.orEmpty(), coverHref)
        return bytes to ext
    }

    private fun readEntryBytes(zip: ZipFile, path: String): ByteArray? {
        val entry = EpubPathUtils.findEntry(zip, path) ?: return null
        return try {
            zip.getInputStream(entry).use { it.readBytes() }
        } catch (_: IOException) {
            null
        }
    }

    private fun inferImageExtension(mediaType: String, href: String): String {
        return when (mediaType.lowercase()) {
            "image/jpeg", "image/jpg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "image/svg+xml" -> "svg"
            else -> {
                val rawExt = href.substringAfterLast('.', "").lowercase()
                when (rawExt) {
                    "jpeg" -> "jpg"
                    "" -> "jpg"
                    else -> rawExt
                }
            }
        }
    }

    private fun parseTocMap(
        zip: ZipFile,
        spineElement: Element,
        manifestById: Map<String, ManifestItem>,
        manifestItems: List<ManifestItem>,
    ): Map<String, TocMatch> {
        // 1. 优先 EPUB3 nav.xhtml
        val navItem = manifestItems.firstOrNull { "nav" in it.properties }
        if (navItem != null) {
            val navNodes = parseEpub3Nav(zip, navItem.href)
            if (navNodes.isNotEmpty()) {
                return flattenTocNodes(navNodes)
            }
        }

        // 2. 回退 EPUB2 toc.ncx
        val tocId = spineElement.attr("toc").trim()
        val ncxItem = manifestById[tocId]
            ?: manifestItems.firstOrNull { it.mediaType == NCX_MEDIA_TYPE }
            ?: manifestItems.firstOrNull { it.href.endsWith(".ncx", ignoreCase = true) }

        if (ncxItem != null) {
            val ncxNodes = parseEpub2Ncx(zip, ncxItem.href)
            if (ncxNodes.isNotEmpty()) {
                return flattenTocNodes(ncxNodes)
            }
        }

        return emptyMap()
    }

    private fun parseEpub3Nav(zip: ZipFile, navHref: String): List<TocNode> {
        val entry = EpubPathUtils.findEntry(zip, navHref) ?: return emptyList()
        val doc = try {
            zip.getInputStream(entry).use { Jsoup.parse(it, null, "") }
        } catch (_: IOException) {
            return emptyList()
        }

        val tocNav = doc.select("nav").firstOrNull { nav ->
            val epubType = nav.attr("epub:type").ifBlank { nav.attr("type") }
            epubType.split(Regex("\\s+")).any { it.equals("toc", ignoreCase = true) }
        } ?: doc.select("nav").firstOrNull() ?: return emptyList()

        val rootList = tocNav.children().firstOrNull { it.tagName().equals("ol", ignoreCase = true) }
            ?: tocNav.selectFirst("ol")
            ?: return emptyList()

        return parseNavList(rootList, navHref)
    }

    private fun parseNavList(ol: Element, navHref: String): List<TocNode> {
        val nodes = mutableListOf<TocNode>()
        for (li in ol.children()) {
            if (!li.tagName().equals("li", ignoreCase = true)) continue
            val directAnchor = li.children().firstOrNull { it.tagName().equals("a", ignoreCase = true) }
            val directSpan = li.children().firstOrNull { it.tagName().equals("span", ignoreCase = true) }
            val title = (directAnchor?.text() ?: directSpan?.text() ?: "").trim()
            val rawHref = directAnchor?.attr("href")?.trim()?.takeIf { it.isNotEmpty() }
            val resolvedHref = rawHref?.let { EpubPathUtils.resolvePath(navHref, it) }
            val childOl = li.children().firstOrNull { it.tagName().equals("ol", ignoreCase = true) }
            val children = childOl?.let { parseNavList(it, navHref) }.orEmpty()
            if (title.isNotEmpty() || children.isNotEmpty()) {
                nodes += TocNode(title = title, resolvedHref = resolvedHref, children = children)
            }
        }
        return nodes
    }

    private fun parseEpub2Ncx(zip: ZipFile, ncxHref: String): List<TocNode> {
        val entry = EpubPathUtils.findEntry(zip, ncxHref) ?: return emptyList()
        val doc = try {
            zip.getInputStream(entry).use { Jsoup.parse(it, null, "", Parser.xmlParser()) }
        } catch (_: IOException) {
            return emptyList()
        }

        val navMap = doc.allElements.firstOrNull { localName(it) == "navmap" } ?: return emptyList()
        return parseNcxNavPoints(navMap, ncxHref)
    }

    private fun parseNcxNavPoints(parent: Element, ncxHref: String): List<TocNode> {
        val nodes = mutableListOf<TocNode>()
        for (child in parent.children()) {
            if (localName(child) != "navpoint") continue
            val navLabel = child.children().firstOrNull { localName(it) == "navlabel" }
            val textEl = navLabel?.children()?.firstOrNull { localName(it) == "text" }
            val title = textEl?.text()?.trim().orEmpty()
            val contentEl = child.children().firstOrNull { localName(it) == "content" }
            val rawSrc = contentEl?.attr("src")?.trim()?.takeIf { it.isNotEmpty() }
            val resolvedHref = rawSrc?.let { EpubPathUtils.resolvePath(ncxHref, it) }
            val children = parseNcxNavPoints(child, ncxHref)
            if (title.isNotEmpty() || children.isNotEmpty()) {
                nodes += TocNode(title = title, resolvedHref = resolvedHref, children = children)
            }
        }
        return nodes
    }

    /**
     * 将目录树扁平化为 `resolvedHref -> TocMatch`（同一文件多个目录项取第一个）。
     * 有子项的父节点标题作为其子项对应章节的 `volumeTitle`；
     * 若父节点与某个子项指向同一文件，优先由子项提供章节标题与所属卷名。
     */
    private fun flattenTocNodes(nodes: List<TocNode>): Map<String, TocMatch> {
        val result = LinkedHashMap<String, TocMatch>()

        fun visit(node: TocNode, parentVolume: String?) {
            val hasChildren = node.children.isNotEmpty()
            val href = node.resolvedHref
            val childVolume = if (hasChildren && node.title.isNotEmpty()) node.title else parentVolume
            val childMatchesSameHref = hasChildren && href != null && node.children.any { it.resolvedHref == href }

            if (href != null && node.title.isNotEmpty() && !childMatchesSameHref) {
                result.putIfAbsent(href, TocMatch(title = node.title, volumeTitle = parentVolume))
            }

            for (child in node.children) {
                visit(child, childVolume)
            }

            if (href != null && node.title.isNotEmpty() && childMatchesSameHref) {
                result.putIfAbsent(href, TocMatch(title = node.title, volumeTitle = parentVolume))
            }
        }

        for (node in nodes) {
            visit(node, null)
        }
        return result
    }

    private fun localName(element: Element): String {
        val tag = element.tagName()
        return tag.substringAfter(':').lowercase()
    }

    private data class ManifestItem(
        val id: String,
        val href: String,
        val mediaType: String,
        val properties: Set<String>,
    )

    private data class TocNode(
        val title: String,
        val resolvedHref: String?,
        val children: List<TocNode>,
    )

    private data class TocMatch(
        val title: String,
        val volumeTitle: String?,
    )
}

private class ChapterBlockExtractor(
    private val chapterHref: String,
    private val blocks: MutableList<ParagraphBlock>,
) {
    private val inlineBuffer = StringBuilder()
    private val inlineSpans = mutableListOf<StyleSpan>()
    private var boldDepth = 0
    private var italicDepth = 0

    fun extractChildren(parent: Element) {
        for (node in parent.childNodes()) {
            visitNode(node)
        }
    }

    fun flushInline() {
        if (inlineBuffer.isEmpty()) return
        val raw = inlineBuffer.toString()
        val trimmedStartIndex = raw.indexOfFirst { !it.isWhitespace() }
        if (trimmedStartIndex < 0) {
            clearInline()
            return
        }
        val trimmedEndExclusive = raw.indexOfLast { !it.isWhitespace() } + 1
        val trimmedText = raw.substring(trimmedStartIndex, trimmedEndExclusive)
        if (trimmedText.isNotEmpty()) {
            val adjustedSpans = adjustAndMergeSpans(
                spans = inlineSpans,
                offset = trimmedStartIndex,
                maxLength = trimmedText.length,
            )
            blocks += ParagraphBlock.Text(text = trimmedText, spans = adjustedSpans)
        }
        clearInline()
    }

    private fun clearInline() {
        inlineBuffer.setLength(0)
        inlineSpans.clear()
    }

    private fun visitNode(node: Node) {
        when (node) {
            is TextNode -> appendText(node.text())
            is Element -> visitElement(node)
        }
    }

    private fun visitElement(element: Element) {
        val tag = element.tagName().substringAfter(':').lowercase()
        when (tag) {
            "script", "style", "noscript", "head" -> return

            "h1", "h2", "h3", "h4", "h5", "h6" -> {
                flushInline()
                val level = tag[1] - '0'
                val text = normalizeWhitespace(element.text()).trim()
                if (text.isNotEmpty()) {
                    blocks += ParagraphBlock.Title(text = text, level = level)
                }
                extractEmbeddedImages(element)
            }

            "img" -> {
                flushInline()
                val src = element.attr("src").trim()
                if (src.isNotEmpty()) {
                    blocks += ParagraphBlock.Image(EpubPathUtils.resolvePath(chapterHref, src))
                }
            }

            "svg" -> {
                flushInline()
                extractSvgImages(element)
            }

            "image" -> {
                flushInline()
                val src = element.attr("xlink:href").ifBlank { element.attr("href") }.trim()
                if (src.isNotEmpty()) {
                    blocks += ParagraphBlock.Image(EpubPathUtils.resolvePath(chapterHref, src))
                }
            }

            "br" -> {
                flushInline()
            }

            "b", "strong" -> {
                boldDepth++
                extractChildren(element)
                boldDepth--
            }

            "i", "em" -> {
                italicDepth++
                extractChildren(element)
                italicDepth--
            }

            in BLOCK_TAGS -> {
                flushInline()
                extractChildren(element)
                flushInline()
            }

            else -> {
                extractChildren(element)
            }
        }
    }

    private fun extractEmbeddedImages(container: Element) {
        for (img in container.select("img")) {
            val src = img.attr("src").trim()
            if (src.isNotEmpty()) {
                blocks += ParagraphBlock.Image(EpubPathUtils.resolvePath(chapterHref, src))
            }
        }
        for (svg in container.select("svg")) {
            extractSvgImages(svg)
        }
    }

    private fun extractSvgImages(svg: Element) {
        for (el in svg.allElements) {
            val local = el.tagName().substringAfter(':').lowercase()
            if (local == "image") {
                val src = el.attr("xlink:href").ifBlank { el.attr("href") }.trim()
                if (src.isNotEmpty()) {
                    blocks += ParagraphBlock.Image(EpubPathUtils.resolvePath(chapterHref, src))
                }
            }
        }
    }

    private fun appendText(rawText: String) {
        val normalized = normalizeWhitespace(rawText)
        if (normalized.isEmpty()) return
        // 避免相邻文本节点拼接出多余重复空格
        val textToAppend = if (
            normalized.startsWith(" ") &&
            (inlineBuffer.isEmpty() || inlineBuffer.last().isWhitespace())
        ) {
            normalized.substring(1)
        } else {
            normalized
        }
        if (textToAppend.isEmpty()) return

        val start = inlineBuffer.length
        inlineBuffer.append(textToAppend)
        val end = inlineBuffer.length
        if (boldDepth > 0) {
            inlineSpans += StyleSpan(start, end, StyleSpan.Style.BOLD)
        }
        if (italicDepth > 0) {
            inlineSpans += StyleSpan(start, end, StyleSpan.Style.ITALIC)
        }
    }

    private fun normalizeWhitespace(text: String): String {
        if (text.isEmpty()) return ""
        val sb = StringBuilder(text.length)
        var lastWasSpace = false
        for (ch in text) {
            // 保留全角空格 \u3000 之外的常规 ASCII/换行空白折叠为单个空格
            if (ch == ' ' || ch == '\t' || ch == '\n' || ch == '\r') {
                if (!lastWasSpace) {
                    sb.append(' ')
                    lastWasSpace = true
                }
            } else {
                sb.append(ch)
                lastWasSpace = false
            }
        }
        return sb.toString()
    }

    private fun adjustAndMergeSpans(
        spans: List<StyleSpan>,
        offset: Int,
        maxLength: Int,
    ): List<StyleSpan> {
        if (spans.isEmpty()) return emptyList()
        val byStyle = LinkedHashMap<StyleSpan.Style, MutableList<StyleSpan>>()
        for (span in spans) {
            val s = (span.start - offset).coerceIn(0, maxLength)
            val e = (span.end - offset).coerceIn(0, maxLength)
            if (s < e) {
                byStyle.getOrPut(span.style) { mutableListOf() }.add(StyleSpan(s, e, span.style))
            }
        }
        val merged = mutableListOf<StyleSpan>()
        for ((style, list) in byStyle) {
            list.sortBy { it.start }
            var current = list.first()
            for (i in 1 until list.size) {
                val next = list[i]
                if (next.start <= current.end) {
                    current = StyleSpan(current.start, maxOf(current.end, next.end), style)
                } else {
                    merged += current
                    current = next
                }
            }
            merged += current
        }
        merged.sortWith(compareBy<StyleSpan> { it.start }.thenBy { it.end }.thenBy { it.style.ordinal })
        return merged
    }

    private companion object {
        val BLOCK_TAGS = setOf(
            "p", "div", "blockquote", "section", "article", "main", "aside",
            "header", "footer", "ul", "ol", "li", "dl", "dt", "dd", "pre",
            "figure", "figcaption", "table", "tr", "hr",
        )
    }
}
