package com.tianxian.fruit.data

import org.junit.Assert.*
import org.junit.Test
import com.tianxian.fruit.data.EffectiveBusinessV114 as E

class EffectiveBusinessV114Test {
    private val scope=E.Scope("zilin","2026-12-11")
    private val key=E.SourceKey("admin","tailing")
    private val ownMoney=E.Amounts(30000,20000,0,0,null,listOf(E.Split("zilin",30000,20000,0)))
    private val own=E.Native(scope,"local","summer",ownMoney)
    private val old=E.Amounts(30000,30000,30000,0,null,listOf(E.Split("mom",30000,30000,30000)))
    private val accepted=E.Accepted(scope,key,3,1,1,"tailing","nanyue",old)
    private val pending=E.Reference(scope,key,accepted,5,110000)
    private fun p(native:List<E.Native> = listOf(own),refs:List<E.Reference> = listOf(pending))=E.project(scope,native,refs)

    @Test fun observedChangeDoesNotRewriteAccepted() {
        assertEquals(E.State.INCLUDED_PENDING_UPDATE,pending.state)
        assertEquals(140000L,p().revenue)
        val next=accepted.copy(sourceVersion=5,amounts=E.Amounts(50000,30000,30000,0,null,listOf(E.Split("mom",50000,30000,30000))))
        assertEquals(160000L,p(refs=listOf(pending.copy(accepted=next))).revenue)
        assertEquals(90000L,p().receipts().getValue("mom"))
    }
    @Test fun explicitCancellationAndUnknownObservation() {
        assertEquals(50000L,p(refs=listOf(pending.copy(accepted=null,excluded=true))).revenue)
        val unknown=pending.copy(observedVersion=null,observedRevenue=null)
        assertEquals(E.State.INCLUDED_REVIEW,unknown.state)
        assertEquals(140000L,p(refs=listOf(unknown)).revenue)
    }
    @Test fun optionalLocationAndSharedLocationGrouping() {
        assertTrue(E.Location("admin","tailing") in p(refs=listOf(pending.copy(accepted=accepted.copy(localLocation=null)))).locations)
        assertEquals(1,p(refs=listOf(pending.copy(accepted=accepted.copy(localLocation="summer")))).locations.size)
    }
    @Test fun retainedLegacyGroupCannotOverlapDetachedReference() {
        val legacy=E.Native(scope,"legacy","nanyue",old,listOf(key))
        assertEquals(140000L,p(listOf(own,legacy),emptyList()).revenue)
        assertTrue(runCatching { p(listOf(own,legacy)) }.isFailure)
        assertTrue(runCatching { p(listOf(own,legacy),listOf(pending.copy(accepted=null,excluded=true))) }.isFailure)
    }
    @Test fun mixedLegacyAndDetachedTotalsMatch() {
        val mixed=E.Native(scope,"old","summer",E.Amounts(60000,50000,30000,0,null,
            listOf(E.Split("zilin",30000,20000,0),E.Split("mom",30000,30000,30000))),listOf(key))
        assertEquals(p().receipts(),p(listOf(mixed),emptyList()).receipts())
        assertEquals(p().revenue,p(listOf(mixed),emptyList()).revenue)
    }
    @Test fun distinctExpensePayersDoNotRequireAnotherBusinessRecord() {
        val o=E.Native(scope,"local","summer",E.Amounts(30000,20000,0,100,"zilin",ownMoney.splits))
        val a=accepted.copy(amounts=E.Amounts(30000,30000,30000,200,"mom",old.splits))
        assertEquals(mapOf("zilin" to 100L,"mom" to 200L),p(listOf(o),listOf(pending.copy(accepted=a))).expenses())
    }
    @Test fun invalidScopeDuplicateAndBadMoneyRejected() {
        assertTrue(runCatching { p(refs=listOf(pending,pending)) }.isFailure)
        assertTrue(runCatching { p(listOf(own,own)) }.isFailure)
        assertTrue(runCatching { p(listOf(E.Native(E.Scope("other",scope.day),"local","summer",ownMoney))) }.isFailure)
        assertTrue(runCatching { pending.copy(observedVersion=3) }.isFailure)
        assertTrue(runCatching { accepted.copy(sourceVersion=0) }.isFailure)
        assertTrue(runCatching { E.Amounts(29999,20000,0,0,null,ownMoney.splits) }.isFailure)
        assertTrue(runCatching { E.Split("p",Long.MAX_VALUE,1,0) }.isFailure)
    }
    @Test fun inputListMutationDoesNotAlterAmounts() {
        val splits=mutableListOf(E.Split("zilin",30000,20000,0))
        val a=E.Amounts(30000,20000,0,0,null,splits)
        splits.clear()
        assertEquals(1,a.splits.size)
        assertEquals(50000L,a.revenue)
    }
}
