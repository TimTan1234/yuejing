package com.yuejing.reader.feature.library

import com.yuejing.reader.core.model.DiscoveryPlatform
import com.yuejing.reader.core.model.RankedBook
import java.net.URI

/** Never launch an arbitrary URL supplied by a scraped ranking. */
internal fun RankedBook.safePlatformUrl(): String? = runCatching {
    val uri = URI(resolvedUrl)
    val domain = if (platform == DiscoveryPlatform.JJWXC) "jjwxc.net" else "qidian.com"
    val host = uri.host?.lowercase() ?: return null
    resolvedUrl.takeIf {
        uri.scheme == "https" && uri.userInfo == null &&
            (host == domain || host.endsWith(".$domain")) &&
            uri.port in listOf(-1, 443) && id.isNotBlank()
    }
}.getOrNull()

@androidx.annotation.StringRes
internal fun RankedBook.platformReadLabel(): Int = when (platform) {
    DiscoveryPlatform.QIDIAN -> R.string.discovery_read_on_qidian
    DiscoveryPlatform.JJWXC -> R.string.discovery_read_on_jjwxc
}
