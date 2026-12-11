package com.yuejing.reader.core.remote

import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class RemoteHttpTest {
    @get:Rule
    val files = TemporaryFolder()

    @Test
    fun untrustedCertificateReportsLeafFingerprintAndMetadata() = withServer { server ->
        val error = assertFailsWith<RemoteException.UntrustedCertificate> {
            WebDavClient(client(pin = null)).list(server.url("/dav").toString())
        }
        assertEquals(fingerprint, error.certificate.sha256)
        assertEquals(certificate.certificate.subjectX500Principal.name, error.certificate.subject)
        assertEquals(certificate.certificate.issuerX500Principal.name, error.certificate.issuer)
        assertEquals(certificate.certificate.notBefore.time, error.certificate.notBefore)
        assertEquals(certificate.certificate.notAfter.time, error.certificate.notAfter)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun approvedFingerprintAllowsSelfSignedWrongHostAndPropfindSortsDirectoriesFirst() = withServer { server ->
        server.enqueue(MockResponse().setResponseCode(207).setBody(davXml(
            davRow("/dav/A.txt"),
            davRow("/dav/b-dir") { "<d:resourcetype><d:collection/></d:resourcetype>" },
            davRow("/dav/a-dir") { "<d:resourcetype><d:collection/></d:resourcetype>" },
            davRow("/dav/"),
        )))
        val base = OkHttpClient()
        val derived = RemoteHttp.createClient(base, null, fingerprint)
        assertSame(base.connectionPool, derived.connectionPool)
        val files = WebDavClient(derived).list(server.url("/dav").toString())
        assertEquals(listOf("a-dir", "b-dir", "A.txt"), files.map { it.name })
        val request = assertNotNull(server.takeRequest(1, TimeUnit.SECONDS))
        assertEquals("PROPFIND", request.method)
        assertEquals("1", request.getHeader("Depth"))
        assertEquals("/dav/", request.path)
        assertTrue("getlastmodified" in request.body.readUtf8())
    }

    @Test
    fun changedCertificateReportsTheActualNewFingerprint() = withServer { server ->
        val error = assertFailsWith<RemoteException.CertificateChanged> {
            WebDavClient(client(pin = "00".repeat(32))).list(server.url("/dav/").toString())
        }
        assertEquals(fingerprint, error.certificate.sha256)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun basicCredentialsAreOnlySentAfterAChallenge() = withServer { server ->
        server.enqueue(challenge())
        server.enqueue(MockResponse().setResponseCode(207).setBody(davXml(davRow("/dav/book.txt"))))
        val result = WebDavClient(client(credentials = RemoteCredentials("reader", "secret"))).list(server.url("/dav/").toString())
        assertEquals(listOf("book.txt"), result.map { it.name })
        assertNull(assertNotNull(server.takeRequest(1, TimeUnit.SECONDS)).getHeader("Authorization"))
        assertEquals(Credentials.basic("reader", "secret"), assertNotNull(server.takeRequest(1, TimeUnit.SECONDS)).getHeader("Authorization"))
    }

    @Test
    fun wrongPasswordIsUnauthorizedAndDoesNotLoop() = withServer { server ->
        server.enqueue(challenge())
        server.enqueue(challenge())
        assertFailsWith<RemoteException.Unauthorized> {
            WebDavClient(client(credentials = RemoteCredentials("reader", "wrong"))).list(server.url("/dav/").toString())
        }
        assertEquals(2, server.requestCount)
        assertNull(server.takeRequest().getHeader("Authorization"))
        assertEquals(Credentials.basic("reader", "wrong"), server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun emptyCredentialsAndNonBasicChallengeDoNotRetry() = withServer { server ->
        server.enqueue(challenge())
        server.enqueue(MockResponse().setResponseCode(401).addHeader("WWW-Authenticate", """Digest realm="NAS", nonce="test""""))
        val url = server.url("/dav/").toString()
        assertFailsWith<RemoteException.Unauthorized> {
            WebDavClient(client(credentials = RemoteCredentials("", ""))).list(url)
        }
        assertFailsWith<RemoteException.Unauthorized> {
            WebDavClient(client(credentials = RemoteCredentials("reader", "password"))).list(url)
        }
        assertEquals(2, server.requestCount)
        repeat(2) { assertNull(server.takeRequest().getHeader("Authorization")) }
    }

    @Test
    fun credentialsDoNotCrossLibraryOrigins() = withServer { library ->
        withServer { other ->
            library.enqueue(MockResponse().setResponseCode(207).setBody(davXml()))
            other.enqueue(challenge())
            val dav = WebDavClient(client(credentials = RemoteCredentials("reader", "secret")))
            dav.list(library.url("/dav/").toString())
            assertFailsWith<RemoteException.Unauthorized> { dav.list(other.url("/dav/").toString()) }
            assertEquals(1, other.requestCount)
            assertNull(other.takeRequest().getHeader("Authorization"))
        }
    }

    @Test
    fun downloadStreamsTheResponseAndReportsProgress() = withServer { server ->
        val text = "阅境\n".repeat(10_000)
        server.enqueue(MockResponse().setBody(text))
        val target = File(files.root, "complete.txt")
        val progress = mutableListOf<Pair<Long, Long?>>()
        RemoteHttp.download(client(), server.url("/books/book.txt").toString(), target) { bytes, total ->
            progress.add(bytes to total)
        }
        val size = text.toByteArray().size.toLong()
        assertEquals(text, target.readText())
        assertEquals(0L to size, progress.first())
        assertEquals(size to size, progress.last())
        assertTrue(progress.zipWithNext().all { (left, right) -> left.first < right.first })
    }

    @Test
    fun interruptedDownloadDeletesThePartialFile() = withServer { server ->
        server.enqueue(MockResponse().setBody("x".repeat(64 * 1024)).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
        val target = File(files.root, "partial.txt")
        assertFailsWith<RemoteException.Network> {
            RemoteHttp.download(client(), server.url("/books/book.txt").toString(), target)
        }
        assertFalse(target.exists())
    }

    @Test
    fun webDavAndDownloadDistinguishHttpErrorsAndInvalidSuccessfulDavResponses() = withServer { server ->
        server.enqueue(MockResponse().setResponseCode(200).setBody(davXml()))
        server.enqueue(MockResponse().setResponseCode(404))
        val dav = WebDavClient(client())
        assertFailsWith<RemoteException.Protocol> { dav.list(server.url("/dav/").toString()) }
        val target = File(files.root, "missing")
        val failure = assertFailsWith<RemoteException.Http> {
            RemoteHttp.download(client(), server.url("/missing").toString(), target)
        }
        assertEquals(404, failure.code)
        assertFalse(target.exists())
        assertFailsWith<RemoteException.Protocol> { dav.list("http://localhost/dav/") }
        assertEquals(2, server.requestCount)
    }

    @Test
    fun opdsSearchSupportsDescriptionAndDirectTemplatesWithEncodedQueries() = withServer { server ->
        server.enqueue(MockResponse().setBody("""
            <OpenSearchDescription xmlns="http://a9.com/-/spec/opensearch/1.1/">
                <Url type="application/atom+xml" template="results?q={searchTerms}"/>
            </OpenSearchDescription>
        """.trimIndent()))
        repeat(2) { server.enqueue(MockResponse().setBody(atomFeed("<title>Search results</title>"))) }
        val opds = OpdsClient(client())
        val description = OpdsSearch(server.url("/opds/opensearch").toString(), false)
        assertEquals("Search results", opds.search(description, "阅 境+&?").title)
        val template = OpdsSearch(server.url("/opds/").toString() + "{searchTerms}/results", true)
        assertEquals("Search results", opds.search(template, "a/b").title)
        assertEquals("/opds/opensearch", server.takeRequest().path)
        assertEquals("/opds/results?q=%E9%98%85%20%E5%A2%83%2B%26%3F", server.takeRequest().path)
        assertEquals("/opds/a%2Fb/results", server.takeRequest().path)
    }

    private fun client(pin: String? = fingerprint, credentials: RemoteCredentials? = null): OkHttpClient =
        RemoteHttp.createClient(OkHttpClient(), credentials, pin)

    private fun challenge() = MockResponse().setResponseCode(401).addHeader("WWW-Authenticate", """Basic realm="NAS"""")

    private fun withServer(block: (MockWebServer) -> Unit) {
        MockWebServer().use { server ->
            server.useHttps(tls.sslSocketFactory(), false)
            server.start()
            block(server)
        }
    }

    private companion object {
        val certificate = HeldCertificate.Builder().commonName("wrong-host.example").addSubjectAlternativeName("wrong-host.example").build()
        val tls = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val fingerprint = MessageDigest.getInstance("SHA-256").digest(certificate.certificate.encoded)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
