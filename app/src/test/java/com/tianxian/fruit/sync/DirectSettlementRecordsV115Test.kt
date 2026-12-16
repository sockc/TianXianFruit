package com.tianxian.fruit.sync

import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class DirectSettlementRecordsV115Test {
    private val a="2026-12-14"
    private val b="2026-12-15"
    private val c="2026-12-16"
    private val people=listOf(
        DirectUnifiedReportV115.CashPerson("1","甲",0,0,1000,500,-500,0),
        DirectUnifiedReportV115.CashPerson("2","乙",0,0,0,500,500,0))
    private fun daily(date:String,paid:Long,planned:Long=500L)=DirectUnifiedReportV115.Day(date,"COMMITTED_CASH",null,
        emptyList(),null,
        DirectUnifiedReportV115.Cash(1000,0,0,1000,planned,paid,
            listOf(DirectUnifiedReportV115.Transfer("1","2",planned,paid,if(paid>0)1765830000000L else null)),people))
    private fun missing(date:String,state:String="MISSING")=DirectUnifiedReportV115.Day(date,state,null,emptyList(),null,null)
    private fun report(vararg days:DirectUnifiedReportV115.Day)=DirectUnifiedReportV115.Report(a,c,days.toList(),
        emptyMap(),emptyList(),emptyList(),0,0,days.count{it.cash!=null},b)
    private fun cutoff(id:String,date:String,amount:Long,undone:Boolean=false)=DirectCutoffHistoryV115.Entry(
        id,undone,date,"1","2","1","甲","乙",amount,date,1L,1765840000000L,if(undone)"undo-"+id else null)

    @Test fun combinesDisjointDailyAndCutoffButNeverCountsUndoneMoneyOrUnpaidPlans() {
        val r=report(missing(a,"PRE_CUTOVER"),daily(b,150),daily(c,0))
        val v=DirectSettlementRecordsV115.build(a,c,r,listOf(cutoff("ok",c,300),cutoff("undo",b,900,true)))
        assertEquals(3,v.actualRecords.size)
        assertEquals(1,v.fullySettled)
        assertEquals(1,v.partial)
        assertEquals(1,v.undone)
        assertEquals(1,v.unpaid)
        assertEquals(BigInteger.valueOf(450),v.actualTotal)
        assertEquals(2,v.savedDays)
        assertEquals(1,v.preCutoverDays)
        assertEquals(true,v.cutoffRead)
        assertEquals("cutoff:ok",v.records.first().id)
        assertEquals(900L,v.records.single{it.status==DirectSettlementRecordsV115.Status.UNDONE}.planned)
        assertEquals(0L,v.records.single{it.status==DirectSettlementRecordsV115.Status.UNDONE}.paid)
    }

    @Test fun absentEvidenceDistinguishedFromKnownEmptyAndPartialCoverage() {
        val absent=DirectSettlementRecordsV115.build(a,c,null,null)
        assertNull(absent.actualTotal)
        assertNull(absent.savedDays)
        assertFalse(absent.cutoffRead)
        val cutoffOnly=DirectSettlementRecordsV115.build(a,c,null,listOf(cutoff("ok",c,650)))
        assertEquals(BigInteger.valueOf(650),cutoffOnly.actualTotal)
        assertNull(cutoffOnly.savedDays)
        val knownEmpty=DirectSettlementRecordsV115.build(a,c,report(missing(a),missing(b),missing(c)),emptyList())
        assertEquals(BigInteger.ZERO,knownEmpty.actualTotal)
        assertEquals(0,knownEmpty.savedDays)
        assertTrue(knownEmpty.cutoffRead)
    }

    @Test fun fullyPaidDailyUsesConfirmedMoneyOnce() {
        val v=DirectSettlementRecordsV115.build(a,c,report(missing(a),daily(b,500),missing(c)),emptyList())
        assertEquals(1,v.fullySettled)
        assertEquals(BigInteger.valueOf(500),v.actualTotal)
        assertEquals("甲",v.records.single().transfers.single().from)
        assertEquals("乙",v.records.single().transfers.single().to)
    }

    @Test fun rejectsWrongRangeDuplicateCutoffsAndInconsistentTotals() {
        val valid=report(missing(a),daily(b,500),missing(c))
        val wrong=valid.copy(start=b)
        val invalidCash=valid.days[1].cash!!.copy(paid=490)
        val bad=valid.copy(days=listOf(missing(a),valid.days[1].copy(cash=invalidCash),missing(c)))
        val duplicate=listOf(cutoff("x",b,3),cutoff("x",c,4))
        for(attempt in listOf(
            {DirectSettlementRecordsV115.build(a,c,wrong,emptyList())},
            {DirectSettlementRecordsV115.build(a,c,bad,emptyList())},
            {DirectSettlementRecordsV115.build(a,c,valid,duplicate)},
            {DirectSettlementRecordsV115.build(a,c,valid,listOf(cutoff("x","2026-12-13",5)))}
        )) assertTrue(runCatching(attempt).isFailure)
    }
}
