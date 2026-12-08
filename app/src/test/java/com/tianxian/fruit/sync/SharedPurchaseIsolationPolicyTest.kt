package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class SharedPurchaseIsolationPolicyTest {
    private val today = "2026-12-08"
    private val tomorrow = "2026-12-09"
    private val later = "2026-12-10"
    private fun row(table: String,id: String,day: String?,pending: Boolean = true) =
        SharedPurchaseIsolationPolicy.Row(table,id,day,pending)
    @Test fun onlyIndependentPendingPlansMayProceed() {
        val rows = listOf(row("purchase_collaboration","a",today),
            row("purchase_order","b",today,false),row("purchase_plan_item","c",tomorrow),
            row("purchase_plan","d",tomorrow),row("purchase_item","e",later,false),
            row("purchase_plan","f",later))
        assertEquals(listOf("d"),SharedPurchaseIsolationPolicy.select(rows,setOf(today),false,false).map { it.id })
        assertEquals(listOf("c"),SharedPurchaseIsolationPolicy.select(rows.filter { it.id!="d" },setOf(today),false,false).map { it.id })
    }
    @Test fun ambiguousDatesMasterEditsAndFinanceConflictsFailClosed() {
        val good = listOf(row("purchase_plan","x",tomorrow))
        assertTrue(SharedPurchaseIsolationPolicy.select(good,setOf(today),true,false).isEmpty())
        assertTrue(SharedPurchaseIsolationPolicy.select(good,setOf(today),false,true).isEmpty())
        assertTrue(SharedPurchaseIsolationPolicy.select(good,emptySet(),false,false).isEmpty())
        assertTrue(SharedPurchaseIsolationPolicy.select(good+row("purchase_item","unknown",null,false),setOf(today),false,false).isEmpty())
        assertTrue(SharedPurchaseIsolationPolicy.select(good+row("store_daily_record","money",tomorrow,false),setOf(today),false,false).isEmpty())
        assertTrue(SharedPurchaseIsolationPolicy.select(good+row("purchase_plan_item","completed",tomorrow,false),setOf(today),false,false).isEmpty())
        assertTrue(SharedPurchaseIsolationPolicy.select(good+good,setOf(today),false,false).isEmpty())
    }
    @Test fun onlyExactCollaborationResetPermitsDateIsolation() {
        val guard = SharedPurchaseCollisionPolicy.liveOrderGuard
        assertTrue(SharedPurchaseIsolationPolicy.canIsolate(409,"purchase_collaboration",guard))
        assertFalse(SharedPurchaseIsolationPolicy.canIsolate(409,"purchase_order",guard))
        assertFalse(SharedPurchaseIsolationPolicy.canIsolate(409,"purchase_item",guard))
        assertFalse(SharedPurchaseIsolationPolicy.canIsolate(409,"purchase_collaboration","其他版本冲突"))
        assertFalse(SharedPurchaseIsolationPolicy.canIsolate(403,"purchase_collaboration",guard))
    }
    @Test fun boundedPlanSelection() {
        val rows = (1..55).map { row("purchase_plan_item",it.toString(),tomorrow) }
        assertEquals(50,SharedPurchaseIsolationPolicy.select(rows,setOf(today),false,false).size)
        assertTrue(SharedPurchaseIsolationPolicy.select((1..101).map { row("purchase_plan_item",it.toString(),tomorrow) },setOf(today),false,false).isEmpty())
    }
    @Test fun pagedOrderCursorIsBoundedAndStrictlyMonotonic() {
        val p = SharedImportOrderPagePolicy
        val ids = (1..8).map { "o$it" }
        assertTrue(p.validPage(ids,null,"o8"))
        assertFalse(p.validPage(ids,"o1","o8"))
        assertFalse(p.validPage(ids,"o0","o7"))
        assertFalse(p.validPage(ids.take(2),null,"o2"))
        assertFalse(p.validPage(ids.reversed(),null,null))
        assertFalse(p.validPage(ids+listOf("o9"),null,null))
        assertFalse(p.validPage(listOf("a","a"),null,null))
        assertTrue(p.validPage(listOf("\uE000","\uD83D\uDE00"),null,null))
        assertTrue(p.validPage(emptyList(),"o8",null))
        assertFalse(p.validPage(emptyList(),null,"o8"))
    }
    @Test fun singletonRecoveryRequiresSameExactOrderLinkDateAndVersions() {
        val p = SharedRecoveryOrderPolicy
        val proof = SharedRecoveryOrderPolicy.Identity("link", 2,
            "collab-v73-order-12345678-1234-1234-1234-123456789abc", 3, today)
        assertTrue(p.matches(proof,proof.copy()))
        assertFalse(p.matches(proof,null))
        assertFalse(p.matches(proof,proof.copy(linkVersion=3)))
        assertFalse(p.matches(proof,proof.copy(orderVersion=4)))
        assertFalse(p.matches(proof,proof.copy(linkId="other")))
        assertFalse(p.matches(proof,proof.copy(day=tomorrow)))
        assertFalse(p.matches(proof,proof.copy(orderId="collab-v73-order-12345678-1234-1234-1234-123456789abd")))
        val ordinary = proof.copy(orderId="ordinary-order")
        assertFalse(p.matches(ordinary,ordinary))
        assertEquals(8,p.maxDispatches)
    }
    @Test fun deltaOnlySelectsNewOrChangedSourcesAndForcesPeriodicFullSweep() {
        val p = SharedImportDeltaPolicy()
        val initial = mapOf("a" to "1", "b" to "1")
        assertNull(p.changedSources("book",initial,1000))
        p.completeQuiet("book",initial,1000,full=true)
        assertEquals(emptySet<String>(),p.changedSources("book",initial,2000))
        val changed = mapOf("a" to "2","b" to "1","c" to "1")
        assertEquals(setOf("a","c"),p.changedSources("book",changed,3000))
        assertEquals(setOf("a","c"),p.changedSources("book",changed,4000))
        p.completeQuiet("book",changed,5000,full=false)
        assertEquals(emptySet<String>(),p.changedSources("book",changed,6000))
        assertNull(p.changedSources("another",changed,6000))
        assertNull(p.changedSources("book",changed,301000))
    }
    @Test fun interruptedOrRejectedDeltaCannotEstablishBaseline() {
        val p = SharedImportDeltaPolicy()
        p.completeQuiet("book",mapOf("a" to "1"),1000,full=false)
        assertNull(p.changedSources("book",mapOf("a" to "1"),2000))
        p.completeQuiet("book",mapOf("a" to "1"),3000,full=true)
        p.forget("book")
        assertNull(p.changedSources("book",mapOf("a" to "1"),4000))
    }
    @Test fun quietSweepCooldownExpiresAndNewCursorOrSessionBypassesIt() {
        val policy = SharedImportQuietSweepPolicy()
        assertFalse(policy.shouldDefer("a",10,1000))
        policy.markQuiet("a",10,1000)
        assertTrue(policy.shouldDefer("a",10,30999))
        assertFalse(policy.shouldDefer("b",10,2000))
        assertFalse(policy.shouldDefer("a",10,31000))
        policy.markQuiet("a",10,32000)
        assertFalse(policy.shouldDefer("a",11,32001))
        assertFalse(policy.shouldDefer("a",10,32002))
        policy.markQuiet("a",11,34000)
        assertFalse(policy.shouldDefer("a",11,33000))
    }
    @Test fun uncertainReadbackIsBoundedAndIndependentByBook() {
        val limiter = SharedImportReadbackLimiter()
        assertTrue(limiter.allow("a", 1000))
        assertFalse(limiter.allow("a", 30999))
        assertTrue(limiter.allow("b", 2000))
        assertTrue(limiter.allow("a", 31000))
        limiter.clear()
        assertTrue(limiter.allow("a", 31001))
    }
    @Test fun transientImportErrorsRequireReadbackOnlyAfterDispatch() {
        for (status in listOf(408,429,500,502,503,599)) assertTrue(SharedImportScanPolicy.transientStatus(status))
        for (status in listOf(401,403,409,410,422)) assertFalse(SharedImportScanPolicy.transientStatus(status))
    }
    @Test fun scanResumesRemainingExactIdsAndDoesNotSkipNetworkFailures() {
        assertEquals(listOf("b","c"),SharedImportScanPolicy.remaining(listOf("c","a","b","b"),"a"))
        assertEquals(emptyList<String>(),SharedImportScanPolicy.remaining(listOf("a","b"),"z"))
        assertEquals(listOf("a","b"),SharedImportScanPolicy.remaining(listOf("b","a"),null))
        assertTrue(SharedImportScanPolicy.maySkipScope(403))
        assertFalse(SharedImportScanPolicy.maySkipScope(500))
        assertFalse(SharedImportScanPolicy.maySkipScope(401))
        assertTrue(SharedImportScanPolicy.mustReadBack(409,"本账本云端已有新记录，请先同步后再入账"))
        assertFalse(SharedImportScanPolicy.mustReadBack(409,"其他冲突"))
    }
}
