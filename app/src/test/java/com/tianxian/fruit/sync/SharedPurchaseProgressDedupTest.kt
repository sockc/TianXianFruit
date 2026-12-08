package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class SharedPurchaseProgressDedupTest {
    @Test fun matchesServerFixtureAndOnlyLiveParentChildIdentity() {
        val d="00000000-0000-0000-0000-000000000001"
        val s="00000000-0000-0000-0000-000000000002"
        val h="shared-import-v84-31079561426dd9b65b7f54546270aff652643e9885ff7959902b6b82301a"
        val i="shared-import-v84-0f9f26e9999ad37e5c7ebd70f5eedf39abc2a0dcaf87863b7dfe7cf5abf3"
        val p=SharedPurchaseProgressDedup
        assertTrue(p.isAccounted(d,s,"source-order","line-1",mapOf(h to setOf(i))))
        assertTrue(p.matchesMirror(d,s,"source-order","line-1",h,i))
        assertFalse(p.matchesMirror(d,s,"source-order","line-2",h,i))
        assertFalse(p.matchesMirror(d,s,"source-order","line-1","wrong",i))
        assertFalse(p.matchesMirror(s,d,"source-order","line-1",h,i))
        assertFalse(p.isAccounted(d,s,"source-order","line-2",mapOf(h to setOf(i))))
        assertFalse(p.isAccounted(d,s,"source-order","line-1",mapOf("wrong" to setOf(i))))
        assertFalse(p.isAccounted(d,s,"source-order","line-1",mapOf(h to emptySet())))
        assertFalse(p.isAccounted(s,d,"source-order","line-1",mapOf(h to setOf(i))))
        assertFalse(p.isAccounted(d,s,"source-order","line\"1",mapOf(h to setOf(i))))
        assertFalse(p.isAccounted(d,s,"source-order","line-1",emptyMap()))
    }
    @Test fun retriesReserveSlotsForNewOrdersAndPreferUnknown() {
        val p=AtomicPurchaseV92Policy
        val held=(1..12).map { "old$it" }
        assertEquals(held.take(4),p.retryIds(emptyList(),held,8))
        assertEquals(listOf("unknown")+held.take(4),p.retryIds(listOf("unknown"),held,8))
        assertEquals(listOf("unknown","old1"),p.retryIds(listOf("unknown"),held,2))
        assertEquals(emptyList<String>(),p.retryIds(emptyList(),held,0))
    }
}
