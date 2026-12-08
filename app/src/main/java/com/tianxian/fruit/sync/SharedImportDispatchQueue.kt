package com.tianxian.fruit.sync

/** Coalesces pending scans by book and revokes an older admission even while
 * it is running. Tickets are process-local, never persisted as authority. */
internal class SharedImportDispatchQueue<T> {
    class Generation internal constructor(val bookId: String)
    class Entry<T>(val generation: Generation, val value: T)
    private val latest = mutableMapOf<String, Generation>()
    private val pending = linkedMapOf<String, Entry<T>>()

    @Synchronized fun offer(bookId: String, build: (Generation) -> T) {
        val generation = Generation(bookId)
        latest[bookId] = generation
        pending[bookId] = Entry(generation, build(generation))
    }

    @Synchronized fun invalidate(bookId: String) {
        latest.remove(bookId)
        pending.remove(bookId)
    }

    @Synchronized fun isCurrent(generation: Generation): Boolean =
        latest[generation.bookId] === generation

    @Synchronized fun poll(): Entry<T>? {
        val key = pending.keys.firstOrNull() ?: return null
        return pending.remove(key)
    }

    @Synchronized fun finish(entry: Entry<T>) {
        if (isCurrent(entry.generation)) latest.remove(entry.generation.bookId)
    }

    @Synchronized fun hasPending(): Boolean = pending.isNotEmpty()

    @Synchronized fun clear() {
        latest.clear()
        pending.clear()
    }
}
