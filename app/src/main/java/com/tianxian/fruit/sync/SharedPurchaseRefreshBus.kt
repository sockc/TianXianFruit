package com.tianxian.fruit.sync

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Lossy wakeups are sufficient: durable journal and periodic authenticated
 * reads remain authoritative, including after process death. */
internal object SharedPurchaseRefreshBus {
    private val signals = MutableSharedFlow<SharedPurchaseRefreshHint>(
        extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val events = signals.asSharedFlow()

    fun publish(session: CloudSession, bookId: String? = null, date: String? = null) {
        signals.tryEmit(SharedPurchaseRefreshHint(session.baseUrl, session.username, bookId, date))
    }
}
