package com.yuejing.reader.core.parser.epub

import com.yuejing.reader.core.model.SourceType
import com.yuejing.reader.core.parser.ParagraphBlock
import com.yuejing.reader.core.parser.ParseException
import com.yuejing.reader.core.parser.StyleSpan
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EpubParserTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun parseEpub2Ncx_metadataCoverVolumesLinearAndFallbackTitles() {
        val coverBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val epub = createZip(
            "epub2.epub",
            mapOf(
                "META-INF/container.xml" to CONTAINER_XML_OEBPS.toByteArray(StandardCharsets.UTF_8),
                "OEBPS/content.opf" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <package xmlns="http://www.idpf.org/2007/opf" version="2.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>山海异闻录</dc:title>
                        <dc:creator>青衣客</dc:creator>
                        <meta name="cover" content="cover-img"/>
                      </metadata>
                      <manifest>
                        <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                        <item id="cover-img" href="images/cover.jpeg" media-type="image/jpeg"/>
                        <item id="cover-page" href="text/cover.xhtml" media-type="application/xhtml+xml"/>
                        <item id="preface" href="text/preface.xhtml" media-type="application/xhtml+xml"/>
                        <item id="ch1" href="text/ch1.xhtml" media-type="application/xhtml+xml"/>
                        <item id="ch1b" href="text/ch1b.xhtml" media-type="application/xhtml+xml"/>
                        <item id="ch2" href="text/ch2.xhtml" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine toc="ncx">
                        <itemref idref="cover-page" linear="no"/>
                        <itemref idref="preface"/>
                        <itemref idref="ch1"/>
                        <itemref idref="ch1b"/>
                        <itemref idref="ch2"/>
                      </spine>
                    </package>
                """.trimIndent().toByteArray(StandardCharsets.UTF_8),
                "OEBPS/toc.ncx" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
                      <navMap>
                        <navPoint id="vol1" playOrder="1">
                          <navLabel><text>第一卷 初入山海</text></navLabel>
                          <content src="text/ch1.xhtml"/>
                          <navPoint id="np1" playOrder="2">
                            <navLabel><text>第一章 迷雾</text></navLabel>
                            <content src="text/ch1.xhtml#sec1"/>
                          </navPoint>
                          <navPoint id="np1dup" playOrder="3">
                            <navLabel><text>第一章 重复锚点</text></navLabel>
                            <content src="text/ch1.xhtml#sec2"/>
                          </navPoint>
                          <navPoint id="np2" playOrder="4">
                            <navLabel><text>第二章 古道</text></navLabel>
                            <content src="text/ch2.xhtml"/>
                          </navPoint>
                        </navPoint>
                      </navMap>
                    </ncx>
                """.trimIndent().toByteArray(StandardCharsets.UTF_8),
                "OEBPS/images/cover.jpeg" to coverBytes,
                "OEBPS/text/cover.xhtml" to "<html><body><p>封面页</p></body></html>".toByteArray(),
                "OEBPS/text/preface.xhtml" to "<html><body><p>前言正文</p></body></html>".toByteArray(),
                "OEBPS/text/ch1.xhtml" to "<html><body><p>第一章正文</p></body></html>".toByteArray(),
                "OEBPS/text/ch1b.xhtml" to "<html><body><p>第一章续页</p></body></html>".toByteArray(),
                "OEBPS/text/ch2.xhtml" to "<html><body><p>第二章正文</p></body></html>".toByteArray(),
            ),
        )

        val parsed = EpubParser.parse(epub)
        assertEquals("山海异闻录", parsed.title)
        assertEquals("青衣客", parsed.author)
        assertEquals(SourceType.LOCAL_EPUB, parsed.sourceType)
        assertNull(parsed.charset)
        assertEquals("jpg", parsed.coverExtension)
        assertNotNull(parsed.coverImage)
        assertContentEquals(coverBytes, parsed.coverImage)

        // linear="no" 的 cover-page 应被跳过，剩余 4 个章节连续编号 0..3
        assertEquals(4, parsed.chapters.size)

        // 第 0 章无目录项且无前章 -> 回退为书名
        assertEquals(0, parsed.chapters[0].index)
        assertEquals("山海异闻录", parsed.chapters[0].title)
        assertNull(parsed.chapters[0].volumeTitle)
        assertEquals("OEBPS/text/preface.xhtml", parsed.chapters[0].href)

        // 第 1 章：同一文件多个目录项取第一个，卷名取父 navPoint
        assertEquals(1, parsed.chapters[1].index)
        assertEquals("第一章 迷雾", parsed.chapters[1].title)
        assertEquals("第一卷 初入山海", parsed.chapters[1].volumeTitle)
        assertEquals("OEBPS/text/ch1.xhtml", parsed.chapters[1].href)

        // 第 2 章：无目录项 -> 沿用前章标题与卷名
        assertEquals(2, parsed.chapters[2].index)
        assertEquals("第一章 迷雾", parsed.chapters[2].title)
        assertEquals("第一卷 初入山海", parsed.chapters[2].volumeTitle)
        assertEquals("OEBPS/text/ch1b.xhtml", parsed.chapters[2].href)

        // 第 3 章
        assertEquals(3, parsed.chapters[3].index)
        assertEquals("第二章 古道", parsed.chapters[3].title)
        assertEquals("第一卷 初入山海", parsed.chapters[3].volumeTitle)
        assertEquals("OEBPS/text/ch2.xhtml", parsed.chapters[3].href)

        // readResource 验证
        assertContentEquals(coverBytes, EpubParser.readResource(epub, "OEBPS/text/../images/cover.jpeg"))
        assertNull(EpubParser.readResource(epub, "OEBPS/images/missing.png"))
    }

    @Test
    fun parseEpub3Nav_andReadChapterBlocksStylesAndImages() {
        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
        val imgBytes = byteArrayOf(1, 2, 3, 4)
        val chapterHtml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <html xmlns="http://www.w3.org/1999/xhtml" xmlns:xlink="http://www.w3.org/1999/xlink">
              <head>
                <title>第一章</title>
                <style>p { color: red; }</style>
                <script>console.log("ignore");</script>
              </head>
              <body>
                <h1>第一章 星海启航</h1>
                <p>   </p>
                <p>普通文字与<strong>粗体</strong>以及<em>斜体</em>还有<b><i>粗斜体</i></b>。</p>
                <div>
                  <p>嵌套段落一</p>
                  <img src="../images/fig%201.png" alt="插图一"/>
                  <svg xmlns="http://www.w3.org/2000/svg">
                    <image xlink:href="../images/svg%20pic.png"/>
                  </svg>
                </div>
                <div>纯文本块</div>
              </body>
            </html>
        """.trimIndent()

        val epub = createZip(
            "epub3.epub",
            mapOf(
                "META-INF/container.xml" to CONTAINER_XML_OEBPS.toByteArray(StandardCharsets.UTF_8),
                "OEBPS/content.opf" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>星海行纪</dc:title>
                      </metadata>
                      <manifest>
                        <item id="nav" href="nav/toc.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                        <item id="cover" href="images/cover.png" media-type="image/png" properties="cover-image"/>
                        <item id="ch1" href="text/ch%201.xhtml" media-type="application/xhtml+xml"/>
                        <item id="img1" href="images/fig%201.png" media-type="image/png"/>
                      </manifest>
                      <spine>
                        <itemref idref="ch1"/>
                      </spine>
                    </package>
                """.trimIndent().toByteArray(StandardCharsets.UTF_8),
                "OEBPS/nav/toc.xhtml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
                      <body>
                        <nav epub:type="toc">
                          <ol>
                            <li>
                              <span>正文卷</span>
                              <ol>
                                <li><a href="../text/ch%201.xhtml">第一章 星海启航</a></li>
                              </ol>
                            </li>
                          </ol>
                        </nav>
                      </body>
                    </html>
                """.trimIndent().toByteArray(StandardCharsets.UTF_8),
                "OEBPS/images/cover.png" to pngBytes,
                "OEBPS/images/fig 1.png" to imgBytes,
                "OEBPS/text/ch 1.xhtml" to chapterHtml.toByteArray(StandardCharsets.UTF_8),
            ),
        )

        val parsed = EpubParser.parse(epub)
        assertEquals("星海行纪", parsed.title)
        assertEquals("", parsed.author)
        assertEquals("png", parsed.coverExtension)
        assertContentEquals(pngBytes, parsed.coverImage)
        assertEquals(1, parsed.chapters.size)
        assertEquals("第一章 星海启航", parsed.chapters[0].title)
        assertEquals("正文卷", parsed.chapters[0].volumeTitle)
        assertEquals("OEBPS/text/ch 1.xhtml", parsed.chapters[0].href)

        val blocks = EpubParser.readChapter(epub, parsed.chapters[0].href!!)
        assertEquals(6, blocks.size)

        // 0: h1 标题
        assertEquals(ParagraphBlock.Title("第一章 星海启航", 1), blocks[0])

        // 1: 含粗体、斜体、粗斜体（空 <p> 已被丢弃）
        val styled = blocks[1] as ParagraphBlock.Text
        assertEquals("普通文字与粗体以及斜体还有粗斜体。", styled.text)
        assertTrue(styled.spans.contains(StyleSpan(5, 7, StyleSpan.Style.BOLD)))
        assertTrue(styled.spans.contains(StyleSpan(9, 11, StyleSpan.Style.ITALIC)))
        assertTrue(styled.spans.contains(StyleSpan(13, 16, StyleSpan.Style.BOLD)))
        assertTrue(styled.spans.contains(StyleSpan(13, 16, StyleSpan.Style.ITALIC)))

        // 2: 嵌套段落
        assertEquals(ParagraphBlock.Text("嵌套段落一", emptyList()), blocks[2])

        // 3: img 相对路径规范化 + URL 解码
        assertEquals(ParagraphBlock.Image("OEBPS/images/fig 1.png"), blocks[3])
        assertContentEquals(imgBytes, EpubParser.readResource(epub, "OEBPS/images/fig 1.png"))

        // 4: svg image 相对路径规范化 + URL 解码
        assertEquals(ParagraphBlock.Image("OEBPS/images/svg pic.png"), blocks[4])

        // 5: div 纯文本块
        assertEquals(ParagraphBlock.Text("纯文本块", emptyList()), blocks[5])
    }

    @Test
    fun parseInvalidFiles_throwsParseException() {
        val emptyFile = tempFolder.newFile("empty.epub")
        assertFailsWith<ParseException> { EpubParser.parse(emptyFile) }

        val brokenZip = tempFolder.newFile("broken.epub").apply {
            writeText("not a zip archive")
        }
        assertFailsWith<ParseException> { EpubParser.parse(brokenZip) }

        val missingContainer = createZip(
            "no-container.epub",
            mapOf("dummy.txt" to "hello".toByteArray()),
        )
        assertFailsWith<ParseException> { EpubParser.parse(missingContainer) }
    }

    private fun createZip(name: String, entries: Map<String, ByteArray>): File {
        val file = tempFolder.newFile(name)
        ZipOutputStream(FileOutputStream(file)).use { zos ->
            for ((path, content) in entries) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(content)
                zos.closeEntry()
            }
        }
        return file
    }

    private companion object {
        val CONTAINER_XML_OEBPS = """
            <?xml version="1.0" encoding="UTF-8"?>
            <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
              <rootfiles>
                <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
              </rootfiles>
            </container>
        """.trimIndent()
    }
}
