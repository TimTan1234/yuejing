package com.yuejing.reader.core.remote

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WebDavParserTest {
    @Test
    fun parsesSynologyStyleEntriesAndDecodesNames() {
        val xml = davXml(
            davRow("/书库/") { "<d:resourcetype><d:collection/></d:resourcetype>" },
            davRow("/%E4%B9%A6%E5%BA%93/%E5%B0%8F%E8%AF%B4") { "<d:resourcetype><d:collection/></d:resourcetype>" },
            davRow("%E9%98%85%E8%AF%BB+1.EPUB") {
                "<d:resourcetype/><d:getcontentlength>2048</d:getcontentlength>" +
                    "<d:getlastmodified>Wed, 10 Dec 2025 10:00:00 GMT</d:getlastmodified>"
            },
        )
        val result = WebDavParser.parseMultistatus(xml.byteInputStream(), "https://nas.test/书库/")
        assertEquals(listOf("小说", "阅读+1.EPUB"), result.map { it.name })
        assertEquals("https://nas.test/%E4%B9%A6%E5%BA%93/%E5%B0%8F%E8%AF%B4/", result.first().url)
        assertTrue(result.first().isDirectory)
        assertFalse(result.first().isSupportedBook())
        assertTrue(result.last().isSupportedBook())
        assertEquals(2048L, result.last().size)
        assertEquals(Instant.parse("2025-12-10T10:00:00Z").toEpochMilli(), result.last().lastModified)
    }

    @Test
    fun omitsRequestedDirectoryAcrossHrefAndTrailingSlashVariants() {
        for (base in listOf("https://nas.test/dav", "https://nas.test/dav/")) {
            for (self in listOf("/dav", "/dav/", "https://nas.test/dav", "https://nas.test:443/dav/")) {
                val xml = davXml(davRow(self) { "<d:resourcetype><d:collection/></d:resourcetype>" }, davRow("one.txt"))
                assertEquals(listOf("one.txt"), WebDavParser.parseMultistatus(xml.byteInputStream(), base).map { it.name })
            }
        }
    }

    @Test
    fun malformedOrNonDavXmlAndDoctypeAreProtocolErrors() {
        for (xml in listOf("<broken", "<foo/>", """<!DOCTYPE d:multistatus [<!ENTITY a "bad">]><d:multistatus xmlns:d="DAV:"/>""")) {
            assertFailsWith<RemoteException.Protocol> {
                WebDavParser.parseMultistatus(xml.byteInputStream(), "https://nas.test/dav/")
            }
        }
    }
}

internal fun davXml(vararg rows: String): String =
    """<?xml version="1.0" encoding="utf-8"?><d:multistatus xmlns:d="DAV:">${rows.joinToString("")}</d:multistatus>"""

internal fun davRow(href: String, properties: () -> String = { "<d:resourcetype/>" }): String =
    """<d:response><d:href>$href</d:href><d:propstat><d:prop>${properties()}</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"""
