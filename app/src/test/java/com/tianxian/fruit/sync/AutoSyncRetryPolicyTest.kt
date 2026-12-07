package com.tianxian.fruit.sync

import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.*
import org.junit.Test

class AutoSyncRetryPolicyTest {
    @Test fun boundedTransportRetries() {
        assertEquals(3000L, AutoSyncRetryPolicy.delayMillis(ConnectException(), 0))
        assertEquals(12000L, AutoSyncRetryPolicy.delayMillis(SocketTimeoutException(), 1))
        assertNull(AutoSyncRetryPolicy.delayMillis(UnknownHostException(), 2))
    }
    @Test fun conflictsAndSecurityFailuresNeverRetry() {
        listOf(401, 403, 409, 422, 500).forEach {
            assertNull(AutoSyncRetryPolicy.delayMillis(CloudApiException(it, "rejected"), 0))
        }
        assertNull(AutoSyncRetryPolicy.delayMillis(SSLHandshakeException("certificate"), 0))
        assertNull(AutoSyncRetryPolicy.delayMillis(IllegalStateException("protected finance"), 0))
    }
}
