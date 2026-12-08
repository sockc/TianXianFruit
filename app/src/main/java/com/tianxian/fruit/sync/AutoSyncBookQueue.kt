package com.tianxian.fruit.sync

internal data class AutoSyncBookKey(val baseUrl: String, val username: String, val bookId: String)
internal data class AutoSyncBookRequest<T>(val key: AutoSyncBookKey, val value: T, val readyAt: Long, val retryAttempt: Int = 0, val purchasePriority: Boolean = false)

/** Caller serializes access. Delayed retry must not replace a newer local edit. */
internal class AutoSyncBookQueue<T> {
    private val pending = linkedMapOf<AutoSyncBookKey, AutoSyncBookRequest<T>>()
    fun offer(key: AutoSyncBookKey, value: T, readyAt: Long, purchasePriority: Boolean = false) {
        val existing = pending[key]
        pending[key] = AutoSyncBookRequest(key, value, minOf(existing?.readyAt ?: readyAt, readyAt),
            purchasePriority = purchasePriority || existing?.purchasePriority == true)
    }
    fun retry(request: AutoSyncBookRequest<T>, readyAt: Long) {
        val newer = pending[request.key]
        if (newer == null) {
            pending[request.key] = request.copy(readyAt = readyAt, retryAttempt = request.retryAttempt + 1)
        } else if (request.purchasePriority && !newer.purchasePriority) {
            // Keep the new edit and its deadline, but do not drop a pending purchase request.
            pending[request.key] = newer.copy(purchasePriority = true)
        }
    }
    fun pollReady(now: Long): AutoSyncBookRequest<T>? {
        val request = pending.values.firstOrNull { it.readyAt <= now } ?: return null
        pending.remove(request.key)
        return request
    }
    fun delayUntilNext(now: Long): Long? = pending.values.minOfOrNull { it.readyAt }?.let { (it - now).coerceAtLeast(0L) }
    fun isEmpty(): Boolean = pending.isEmpty()
    fun clear() = pending.clear()
}
