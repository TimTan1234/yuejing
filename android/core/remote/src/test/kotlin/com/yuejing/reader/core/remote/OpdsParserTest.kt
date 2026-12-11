package com.yuejing.reader.core.remote

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class OpdsParserTest {
    @Test
    fun parsesCalibreNavigationRelativeUrlsAndSearch() {
        val xml = atomFeed("""
            <title>Calibre-Web</title>
            <link rel="search" type="application/opensearchdescription+xml" href="opensearch"/>
            <link rel="next" href="?page=2"/>
            <entry>
                <id>urn:category:authors</id><title>Authors</title>
                <link rel="self" type="application/atom+xml" href="index"/>
                <link rel="subsection" type="application/atom+xml;profile=opds-catalog" href="./authors"/>
            </entry>
        """)
        val result = OpdsParser.parseFeed(xml.byteInputStream(), "https://books.test/opds/index")
        assertEquals("Calibre-Web", result.title)
        assertEquals("https://books.test/opds/index?page=2", result.nextUrl)
        assertEquals(OpdsSearch("https://books.test/opds/opensearch", false), result.search)
        assertEquals("https://books.test/opds/authors", result.entries.single().navigationUrl)
    }

    @Test
    fun parsesBooksCoversAuthorsSynopsisAndAcquisitions() {
        val xml = atomFeed("""
            <title>Books</title>
            <link rel="search" type="application/atom+xml" href="../search/{searchTerms}"/>
            <entry>
                <id>urn:book:1</id><title>小说</title>
                <author><name>第一作者</name></author><author><name>第二作者</name></author>
                <summary type="html">&lt;p&gt;开&lt;b&gt;头&lt;/b&gt;&lt;/p&gt;&lt;p&gt;结尾 &amp;amp; 附注&lt;/p&gt;</summary>
                <link rel="http://opds-spec.org/image" href="/static/large.jpg"/>
                <link rel="http://opds-spec.org/image/thumbnail" href="../thumb.jpg"/>
                <link rel="http://opds-spec.org/acquisition" type="text/plain; charset=utf-8" href="1.txt"/>
                <link rel="http://opds-spec.org/acquisition/open-access" type="application/epub+zip" href="1.epub"/>
                <link type="application/atom+xml" href="related"/>
            </entry>
            <entry>
                <id>urn:book:2</id><title>次篇</title>
                <content type="xhtml"><div xmlns="http://www.w3.org/1999/xhtml"><p>第一段</p><p>第二段</p></div></content>
                <link rel="http://opds-spec.org/image" href="/static/second.jpg"/>
            </entry>
        """)
        val feed = OpdsParser.parseFeed(xml.byteInputStream(), "https://books.test/opds/list/index")
        val (book, second) = feed.entries
        assertEquals("urn:book:1", book.id)
        assertEquals("小说", book.title)
        assertEquals("第一作者", book.author)
        assertEquals("开头 结尾 & 附注", book.summary)
        assertEquals("https://books.test/opds/thumb.jpg", book.coverUrl)
        assertEquals("https://books.test/static/second.jpg", second.coverUrl)
        assertEquals("第一段 第二段", second.summary)
        assertNull(book.navigationUrl)
        assertEquals(OpdsSearch("https://books.test/opds/search/{searchTerms}", true), feed.search)
        assertEquals(
            listOf(
                OpdsAcquisition("https://books.test/opds/list/1.txt", "text/plain; charset=utf-8"),
                OpdsAcquisition("https://books.test/opds/list/1.epub", "application/epub+zip"),
            ),
            book.acquisitions,
        )
        assertEquals(book.acquisitions[1], book.preferredAcquisition())
        assertEquals(book.acquisitions[0], book.copy(acquisitions = book.acquisitions.take(1)).preferredAcquisition())
        assertNull(book.copy(acquisitions = listOf(OpdsAcquisition("https://books.test/book.pdf", "application/pdf"))).preferredAcquisition())
    }

    @Test
    fun parsesFirstAtomOpenSearchTemplateAndResolvesRelativeAddress() {
        val xml = """
            <os:OpenSearchDescription xmlns:os="http://a9.com/-/spec/opensearch/1.1/">
                <os:Url type="text/html" template="html?q={searchTerms}"/>
                <os:Url type="application/atom+xml;profile=opds-catalog" template="../search?q={searchTerms}&amp;page=1"/>
            </os:OpenSearchDescription>
        """.trimIndent()
        assertEquals(
            "https://books.test/opds/search?q={searchTerms}&page=1",
            OpdsParser.parseOpenSearchTemplate(xml.byteInputStream(), "https://books.test/opds/catalog/opensearch"),
        )
        assertNull(OpdsParser.parseOpenSearchTemplate(xml.replace("application/atom+xml", "application/json").byteInputStream(), "https://books.test/"))
    }

    @Test
    fun rejectsNonAtomFeed() {
        assertFailsWith<RemoteException.Protocol> {
            OpdsParser.parseFeed("<feed xmlns='not-atom'/>".byteInputStream(), "https://books.test/")
        }
    }
}

internal fun atomFeed(body: String) = """<feed xmlns="http://www.w3.org/2005/Atom">$body</feed>"""
