package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class SharedImportRecoveryPolicyTest {
    @Test fun wakeupIdentitySeparatesServerAccountBookAndLoginEpoch() {
        val p = SharedImportRecoveryPolicy
        val original = p.scope("https://a","owner","epoch1","book1")
        assertEquals(64, original.length)
        assertEquals(original,p.scope("https://a","owner","epoch1","book1"))
        assertNotEquals(original,p.scope("https://b","owner","epoch1","book1"))
        assertNotEquals(original,p.scope("https://a","other","epoch1","book1"))
        assertNotEquals(original,p.scope("https://a","owner","epoch2","book1"))
        assertNotEquals(original,p.scope("https://a","owner","epoch1","book2"))
        assertNotEquals(p.scope("ab","c","e","b"),p.scope("a","bc","e","b"))
    }
    @Test fun retryIsBoundedAndDoesNotPermitInvalidCounters() {
        val p = SharedImportRecoveryPolicy
        assertFalse(p.canRetry(-1))
        assertTrue(p.canRetry(0))
        assertTrue(p.canRetry(22))
        assertFalse(p.canRetry(23))
        assertFalse(p.canRetry(Int.MAX_VALUE))
    }
}
