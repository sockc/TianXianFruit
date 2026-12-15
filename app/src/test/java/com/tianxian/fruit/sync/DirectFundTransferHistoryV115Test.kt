package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class DirectFundTransferHistoryV115Test {
    private val date="2026-12-15"
    private val a=DirectFundBalanceV115.Person("1","A",-80L,20L,0L,0L,30L,false,-100L)
    private val b=DirectFundBalanceV115.Person("2","B",80L,0L,20L,30L,0L,false,100L)
    private val funds=DirectFundBalanceV115.Result(date,null,null,null,null,
        listOf(DirectFundBalanceV115.Day(date,"VERIFIED_SAVED",listOf(a,b),null)),0,0)
    private val cash=DirectUnifiedReportV115.Cash(200,100,0,100,100,20,
        listOf(DirectUnifiedReportV115.Transfer("1","2",100,20,1797350400000L)),emptyList())
    private val report=DirectUnifiedReportV115.Report(date,date,listOf(DirectUnifiedReportV115.Day(date,"COMMITTED_CASH",null,
        emptyList(),null,cash)),emptyMap(),emptyList(),emptyList(),0,0,1)
    private val cutoff=DirectCutoffHistoryV115.Entry("op",false,date,"2","1","1","B","A",30,date,1,1797350500000L,null)
    @Test fun includesActualPaidAndActiveCutoffOnce() {
        val h=DirectFundTransferHistoryV115.build(funds,report,listOf(cutoff),"1")
        assertEquals(1,h.dailyCovered);assertEquals(1,h.cutoffCovered)
        assertEquals(listOf(30L,20L),h.entries.map{it.amount})
        assertEquals(1797350400000L,h.entries.last().confirmedAt)
        assertEquals("1",h.entries.last().from)
    }
    @Test fun mismatchedOrUndoneFlowNotShown() {
        val mismatch=report.copy(days=listOf(report.days.single().copy(cash=cash.copy(
            transfers=listOf(DirectUnifiedReportV115.Transfer("1","2",100,21))))))
        val h=DirectFundTransferHistoryV115.build(funds,mismatch,listOf(cutoff.copy(undone=true,undoOperation="undo")),"1")
        assertTrue(h.entries.isEmpty());assertEquals(0,h.dailyCovered);assertEquals(0,h.cutoffCovered)
        val missing=DirectFundTransferHistoryV115.build(funds,null,null,"1")
        assertTrue(missing.entries.isEmpty());assertEquals(0,missing.dailyCovered)
    }
}
