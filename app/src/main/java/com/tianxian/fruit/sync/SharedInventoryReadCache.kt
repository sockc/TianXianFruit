package com.tianxian.fruit.sync

/** Memory only, one exact read scope. Never use it as purchase-import authorization. */
internal class SharedInventoryReadCache<T>(private val ttlMillis: Long = 15_000L) {
    data class Scope(val identity: String, val localBook: String, val cloudBook: String, val day: String)
    data class Ticket internal constructor(val scope: Scope, val epoch: Long)
    data class Entry<T>(val value: T, val receivedAt: Long)
    private var scope: Scope? = null
    private var epoch = 0L
    private var entry: Entry<T>? = null

    init { require(ttlMillis > 0) }

    @Synchronized fun invalidate() {
        epoch += 1
        scope = null
        entry = null
    }

    @Synchronized fun begin(wanted: Scope): Ticket {
        if (scope != wanted) {
            invalidate()
            scope = wanted
        }
        return Ticket(wanted, epoch)
    }

    @Synchronized fun isCurrent(ticket: Ticket): Boolean =
        scope == ticket.scope && epoch == ticket.epoch

    @Synchronized fun read(ticket: Ticket, now: Long): Entry<T>? {
        if (!isCurrent(ticket)) return null
        val saved = entry ?: return null
        if (now < saved.receivedAt || now - saved.receivedAt >= ttlMillis) {
            entry = null
            return null
        }
        return saved
    }

    @Synchronized fun store(ticket: Ticket, value: T, now: Long): Boolean {
        if (!isCurrent(ticket) || now < 0L) return false
        entry = Entry(value, now)
        return true
    }

    /** Freshness is bounded by request start, not slow response arrival. */
    @Synchronized fun storeFetched(ticket: Ticket, value: T, startedAt: Long, now: Long): Boolean {
        if (startedAt < 0L || now < startedAt || now - startedAt >= ttlMillis) return false
        return store(ticket, value, startedAt)
    }

    @Synchronized fun discard(ticket: Ticket) {
        if (isCurrent(ticket)) invalidate()
    }
}
