package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class PendingMasterIsolationPolicyTest {
    private val p = PendingMasterIsolationPolicy
    private val day = "2026-12-09"
    private val next = "2026-12-10"
    private fun row(table: String,id: String,group: String?,bad: Boolean=false,
                    pending: Boolean=true,date: String?=day) =
        PendingMasterIsolationPolicy.Row(table,id,date,group,bad,pending)
    private val invalid = row("purchase_plan_item","f1","f1",true)
    private val link = row("purchase_collaboration","c1","f1")
    private val good = row("purchase_plan_item","f2","f2")
    private val goodLink = row("purchase_collaboration","c2","f2")
    @Test fun holdsItemAndLinkButAllowsIndependentSameDayItem() {
        assertEquals(listOf(good),p.select(listOf(invalid,link,good,goodLink)))
        assertEquals(listOf(goodLink),p.select(listOf(invalid,link,goodLink)))
    }
    @Test fun headerPrecedesChildren() {
        val header=row("purchase_plan","parent",null)
        assertEquals(listOf(header),p.select(listOf(invalid,link,header,good)))
    }
    @Test fun formalOrAmbiguousDependencyFencesDay() {
        val formal=row("purchase_order","o1",null,pending=false)
        val other=row("purchase_plan_item","f3","f3",date=next)
        assertEquals(listOf(other),p.select(listOf(invalid,link,formal,good,other)))
        assertTrue(p.select(listOf(invalid,link,good,row("purchase_collaboration","unknown",null,pending=false))).isEmpty())
    }
    @Test fun rejectsUnknownDuplicateAndOversized() {
        assertTrue(p.select(listOf(invalid,good,good)).isEmpty())
        assertTrue(p.select(listOf(invalid,good.copy(date=null))).isEmpty())
        assertTrue(p.select(listOf(invalid,good.copy(group=null,invalidMaster=true))).isEmpty())
        assertTrue(p.select(listOf(good,goodLink)).isEmpty())
        assertTrue(p.select(listOf(invalid)+(1..100).map { row("purchase_plan_item","n$it","n$it") }).isEmpty())
    }
}
