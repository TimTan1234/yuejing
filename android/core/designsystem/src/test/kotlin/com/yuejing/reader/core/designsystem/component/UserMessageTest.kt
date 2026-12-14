package com.yuejing.reader.core.designsystem.component

import com.yuejing.reader.core.designsystem.R
import java.io.FileNotFoundException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertEquals
import org.junit.Test

class UserMessageTest {
    @Test fun wrappedNetworkErrorsKeepActionableReason() {
        assertEquals(R.string.yj_timeout, IOException(SocketTimeoutException()).errorResource())
        assertEquals(R.string.yj_network, IOException(UnknownHostException()).errorResource())
        assertEquals(R.string.yj_tls, SSLHandshakeException("certificate expired").errorResource())
    }

    @Test fun localErrorsHaveDistinctMessages() {
        assertEquals(R.string.yj_permission, SecurityException().errorResource())
        assertEquals(R.string.yj_file, FileNotFoundException().errorResource())
        assertEquals(R.string.yj_format, IllegalArgumentException().errorResource())
        assertEquals(R.string.yj_failed, Exception("secret query").errorResource())
    }
}
