package com.tianxian.fruit.sync

import org.junit.Test

class SharedInventoryReadCacheTest {
    private val a = SharedInventoryReadCache.Scope("account-a","local-a","cloud-a","2026-12-16")

    @Test fun expiresAndRejectsBackwardClock() {
        val c = SharedInventoryReadCache<String>()
        val t = c.begin(a)
        check(c.store(t,"stock",100L))
        check(c.read(t,15_099L)?.value == "stock")
        check(c.read(t,15_100L) == null)
        check(c.store(t,"stock",200L))
        check(c.read(t,199L) == null)
    }

    @Test fun revocationCannotBeOverwrittenByOldResponse() {
        val c = SharedInventoryReadCache<String>()
        val t = c.begin(a)
        c.invalidate()
        val next = c.begin(a)
        check(!c.store(t,"old",100L))
        check(c.read(next,100L) == null)
        check(c.store(next,"new",101L))
        c.discard(t)
        check(c.read(next,102L)?.value == "new")
    }

    @Test fun allScopeChangesDiscardPreviousData() {
        val variants = listOf(a.copy(identity="account-b"),a.copy(localBook="local-b"),
            a.copy(cloudBook="cloud-b"),a.copy(day="2026-12-17"))
        for (scope in variants) {
            val c = SharedInventoryReadCache<String>()
            val old = c.begin(a)
            check(c.store(old,"private",100L))
            val next = c.begin(scope)
            check(c.read(next,101L) == null)
            check(!c.store(old,"late",102L))
            check(c.read(c.begin(a),103L) == null)
        }
    }

    @Test fun sameScopeReusesFreshData() {
        val c = SharedInventoryReadCache<String>()
        val t = c.begin(a)
        check(c.store(t,"stock",100L))
        check(c.read(c.begin(a),101L)?.value == "stock")
    }
}
