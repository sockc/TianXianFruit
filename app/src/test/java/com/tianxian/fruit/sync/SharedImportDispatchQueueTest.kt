package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class SharedImportDispatchQueueTest {
    @Test fun coalescesSameBookWithoutStarvingOtherBook() {
        val q = SharedImportDispatchQueue<Int>()
        q.offer("a") { 1 }
        q.offer("b") { 2 }
        q.offer("a") { 3 }
        assertEquals(3, q.poll()!!.value)
        assertEquals(2, q.poll()!!.value)
        assertFalse(q.hasPending())
    }

    @Test fun newerSyncRevokesRunningTicketAndOldFinishCannotRevokeNew() {
        val q = SharedImportDispatchQueue<Int>()
        q.offer("a") { 1 }
        val old = q.poll()!!
        assertTrue(q.isCurrent(old.generation))
        q.invalidate("a")
        assertFalse(q.isCurrent(old.generation))
        q.offer("a") { 2 }
        val next = q.poll()!!
        q.finish(old)
        assertTrue(q.isCurrent(next.generation))
        q.finish(next)
        assertFalse(q.isCurrent(next.generation))
    }

    @Test fun clearRevokesRunningAndPendingAcrossAccountSwitch() {
        val q = SharedImportDispatchQueue<Int>()
        q.offer("a") { 1 }
        val old = q.poll()!!
        q.offer("b") { 2 }
        q.clear()
        assertFalse(q.isCurrent(old.generation))
        assertNull(q.poll())
    }
}
