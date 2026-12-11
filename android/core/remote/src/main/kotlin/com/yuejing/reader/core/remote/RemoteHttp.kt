package com.yuejing.reader.core.remote

import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import okhttp3.Authenticator
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

data class RemoteCredentials(val username: String, val password: String)

data class CertificateInfo(
    val sha256: String,
    val subject: String,
    val issuer: String,
    val notBefore: Long,
    val notAfter: Long,
)

sealed class RemoteException(message: String, cause: Throwable? = null) : IOException(message, cause) {
    class Unauthorized : RemoteException("用户名或密码错误")
    class UntrustedCertificate(val certificate: CertificateInfo) : RemoteException("服务器证书不受信任")
    class CertificateChanged(val certificate: CertificateInfo) : RemoteException("服务器证书与之前信任的不一致")
    class Http(val code: Int) : RemoteException("服务器返回错误 $code")
    class Protocol(message: String) : RemoteException(message)
    class Network(cause: IOException) : RemoteException("网络连接失败", cause)
}

object RemoteHttp {
    fun createClient(
        base: OkHttpClient,
        credentials: RemoteCredentials?,
        trustedCertSha256: String?,
    ): OkHttpClient {
        val policy = CertificatePolicy(trustedCertSha256)
        val trust = object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = systemTrust.acceptedIssuers

            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) =
                systemTrust.checkClientTrusted(chain, authType)

            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                try {
                    systemTrust.checkServerTrusted(chain, authType)
                } catch (failure: CertificateException) {
                    val leaf = chain.firstOrNull() ?: throw failure
                    val rejection = policy.rejection(leaf)
                    if (rejection != null) throw CertificateException(rejection)
                }
            }
        }
        val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
        // A library client can also be used for third-party OPDS covers. Only its own origin gets credentials.
        val libraryOrigin = AtomicReference<HttpUrl>()
        val authenticator = Authenticator { _, response ->
            val request = response.request
            val origin = libraryOrigin.get()
            if (credentials == null || (credentials.username.isEmpty() && credentials.password.isEmpty()) ||
                origin == null || !request.url.sameOrigin(origin) || request.header("Authorization") != null
            ) {
                null
            } else {
                val basic = response.challenges().firstOrNull { it.scheme.equals("Basic", ignoreCase = true) }
                    ?: return@Authenticator null
                request.newBuilder().header(
                    "Authorization",
                    Credentials.basic(credentials.username, credentials.password, basic.charset),
                ).build()
            }
        }

        return base.newBuilder()
            .sslSocketFactory(tls.socketFactory, trust)
            .hostnameVerifier { hostname, session ->
                if (systemHostnameVerifier.verify(hostname, session)) {
                    true
                } else {
                    val leaf = session.peerCertificates.firstOrNull() as? X509Certificate
                    if (leaf == null) false else {
                        policy.rejection(leaf)?.let { throw it }
                        true
                    }
                }
            }
            .followSslRedirects(false)
            .addInterceptor { chain ->
                val request = chain.request()
                if (!request.url.isHttps) throw RemoteException.Protocol("仅支持 https 地址")
                if (credentials != null) libraryOrigin.compareAndSet(null, request.url)
                try {
                    val response = chain.proceed(request)
                    if (response.code == 401) {
                        response.close()
                        throw RemoteException.Unauthorized()
                    }
                    response
                } catch (failure: IOException) {
                    throw failure.toRemoteException()
                }
            }
            .authenticator(authenticator)
            .build()
    }

    fun download(
        client: OkHttpClient,
        url: String,
        dest: File,
        onProgress: (downloaded: Long, total: Long?) -> Unit = { _, _ -> },
    ) {
        var complete = false
        try {
            executeRemote(client, Request.Builder().url(httpsUrl(url)).build()) { response ->
                val body = response.body ?: throw RemoteException.Protocol("服务器未返回下载内容")
                val total = body.contentLength().takeIf { it >= 0 }
                var downloaded = 0L
                body.byteStream().use { input ->
                    dest.outputStream().use { output ->
                        onProgress(0, total)
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            val count = input.read(buffer)
                            if (count == -1) break
                            output.write(buffer, 0, count)
                            downloaded += count
                            onProgress(downloaded, total)
                        }
                    }
                }
                if (total != null && downloaded != total) throw IOException("下载内容长度与响应不符")
            }
            complete = true
        } finally {
            if (!complete) dest.delete()
        }
    }

    private val systemTrust: X509TrustManager by lazy {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as KeyStore?)
        factory.trustManagers.filterIsInstance<X509TrustManager>().single()
    }

    private val systemHostnameVerifier by lazy { OkHttpClient().hostnameVerifier }
}

private class CertificatePolicy(private val trustedSha256: String?) {
    fun rejection(certificate: X509Certificate): RemoteException? {
        val digest = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
        val sha256 = buildString(64) {
            for (byte in digest) {
                val value = byte.toInt() and 0xff
                append(HEX[value ushr 4])
                append(HEX[value and 0xf])
            }
        }
        if (trustedSha256.equals(sha256, ignoreCase = true)) return null
        val info = CertificateInfo(
            sha256, certificate.subjectX500Principal.name, certificate.issuerX500Principal.name,
            certificate.notBefore.time, certificate.notAfter.time,
        )
        return if (trustedSha256 == null) {
            RemoteException.UntrustedCertificate(info)
        } else {
            RemoteException.CertificateChanged(info)
        }
    }

    private companion object {
        const val HEX = "0123456789abcdef"
    }
}

private fun HttpUrl.sameOrigin(other: HttpUrl): Boolean =
    scheme == other.scheme && host == other.host && port == other.port

internal fun httpsUrl(url: String): HttpUrl {
    val parsed = url.toHttpUrlOrNull() ?: throw RemoteException.Protocol("服务器地址无效")
    if (!parsed.isHttps) throw RemoteException.Protocol("仅支持 https 地址")
    return parsed
}

internal fun <T> executeRemote(client: OkHttpClient, request: Request, read: (Response) -> T): T {
    try {
        client.newCall(request).execute().use { response ->
            if (response.code == 401) throw RemoteException.Unauthorized()
            if (!response.isSuccessful) throw RemoteException.Http(response.code)
            return read(response)
        }
    } catch (failure: IOException) {
        throw failure.toRemoteException()
    }
}

private fun IOException.toRemoteException(): RemoteException {
    var error: Throwable? = this
    while (error != null) {
        if (error is RemoteException) return error
        error = error.cause
    }
    return RemoteException.Network(this)
}
