package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class AutoSyncBookQueueTest {
    private val a = AutoSyncBookKey("server", "owner", "A")
    private val b = a.copy(bookId = "B")
    @Test fun eachLedgerAndAccountHasOwnRequest() {
        val q = AutoSyncBookQueue<String>()
        q.offer(a, "A", 100)
        q.offer(b, "B", 100)
        q.offer(a.copy(username="other"), "other", 100)
        assertEquals("A", q.pollReady(100)?.value)
        assertEquals("B", q.pollReady(100)?.value)
        assertEquals("other", q.pollReady(100)?.value)
        assertTrue(q.isEmpty())
    }
    @Test fun delayedRetryDoesNotBlockAnotherBook() {
        val q = AutoSyncBookQueue<String>()
        q.offer(a, "A", 0)
        q.retry(requireNotNull(q.pollReady(0)), 3000)
        q.offer(b, "B", 1)
        assertEquals(b, q.pollReady(1)?.key)
        assertNull(q.pollReady(2999))
        assertEquals(1, q.pollReady(3000)?.retryAttempt)
    }
    @Test fun newEditWinsOverRetryAndDuplicateRequestsCoalesce() {
        val q = AutoSyncBookQueue<String>()
        q.offer(a, "old", 0)
        val request = requireNotNull(q.pollReady(0))
        q.offer(a, "new", 10)
        q.offer(a, "latest", 20)
        q.retry(request, 3000)
        assertEquals("latest", q.pollReady(10)?.value)
        assertTrue(q.isEmpty())
    }

    @Test fun purchasePrioritySurvivesCoalescingAndRetryWithoutChangingAnotherLedger() {
        val q = AutoSyncBookQueue<String>()
        q.offer(a, "purchase", 0, purchasePriority = true)
        q.offer(a, "ordinary", 10)
        q.offer(b, "unrelated", 0)
        val first = requireNotNull(q.pollReady(0))
        assertTrue(first.purchasePriority)
        assertEquals("ordinary", first.value)
        assertFalse(requireNotNull(q.pollReady(0)).purchasePriority)
        q.retry(first, 3000)
        val retry = requireNotNull(q.pollReady(3000))
        assertTrue(retry.purchasePriority)
        q.offer(a, "newer", 3001)
        q.retry(retry, 6000)
        val next = requireNotNull(q.pollReady(3001))
        assertEquals("newer", next.value)
        assertTrue(next.purchasePriority)
    }
}
