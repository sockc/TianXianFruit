package com.tianxian.fruit.sync

import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.NoRouteToHostException

/** Bounded retry only for transport failures. Auth, conflicts and validation remain manual. */
internal object AutoSyncRetryPolicy {
    fun delayMillis(error: Throwable, attempt: Int): Long? {
        if (attempt !in 0..1) return null
        if (error !is ConnectException && error !is SocketTimeoutException &&
            error !is UnknownHostException && error !is NoRouteToHostException) return null
        return if (attempt == 0) 3_000L else 12_000L
    }
}
