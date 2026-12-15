package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class DirectFundPeriodV115Test {
    private fun person(id:String,s:Long=0,r:Long=0,ss:Long=0,sr:Long=0)=
        DirectFundBalanceV115.Person(id,id,0,s,r,ss,sr,false)
    private fun day(date:String,people:List<DirectFundBalanceV115.Person>?,state:String="VERIFIED_SAVED")=
        DirectFundBalanceV115.Day(date,state,people,null)
    private fun result(days:List<DirectFundBalanceV115.Day>)=
        DirectFundBalanceV115.Result(days.last().date,null,null,null,null,days,0,0)
    @Test fun countsDailyAndStandalonePaymentsOnce() {
        val d=day("2026-12-15",listOf(person("1",s=200,ss=300),person("2",r=200,sr=300)))
        val t=DirectFundPeriodV115.transfers(result(listOf(d)))
        assertEquals(500L,t.amount)
        assertEquals(1,t.covered)
    }
    @Test fun unavailableOrUnbalancedDatesAreNotZero() {
        val good=day("2026-12-13",listOf(person("1"),person("2")))
        val missing=day("2026-12-14",null,"PRE_CUTOVER")
        val wrong=day("2026-12-15",listOf(person("1",s=100),person("2",r=90)))
        val partial=DirectFundPeriodV115.transfers(result(listOf(good,missing,wrong)))
        assertEquals(1,partial.covered);assertEquals(3,partial.requested);assertEquals(0L,partial.amount)
        assertNull(DirectFundPeriodV115.transfers(result(listOf(missing,wrong))).amount)
    }
    @Test fun periodOperatingSubtotalDoesNotImputeMissingDates() {
        val totals=DirectUnifiedReportV115.fields.associateWith{key->when(key){"revenue","own_revenue"->1000L;"purchase"->400L;"profit"->600L;else->0L}}
        val d=DirectUnifiedReportV115.Day("2026-12-14","COMMITTED_CASH",totals,emptyList(),null,null)
        val missing=DirectUnifiedReportV115.Day("2026-12-13","PRE_CUTOVER",null,emptyList(),null,null)
        val report=DirectUnifiedReportV115.Report(missing.date,d.date,listOf(missing,d),totals,emptyList(),emptyList(),1,0,0)
        val funds=result(listOf(day(missing.date,null,"PRE_CUTOVER"),day(d.date,listOf(person("1")))))
        val s=DirectFundPeriodV115.operating(funds,report)
        assertEquals(1,s.covered);assertEquals(2,s.requested);assertEquals(1000L,s.revenue)
        assertEquals(400L,s.purchase);assertEquals(600L,s.profit)
        val none=report.copy(end=missing.date,days=listOf(missing),operatingCount=0,
            totals=DirectUnifiedReportV115.fields.associateWith{0L})
        assertNull(DirectFundPeriodV115.operating(result(listOf(day(missing.date,null,"PRE_CUTOVER"))),none).revenue)
    }
    @Test fun guardedArchiveFillsMissingReportDayWithoutDoubleCounting() {
        val o=DirectFundBalanceV115.Operating(400,0,1000,600,0,0,700,300)
        val archived=day("2026-12-14",listOf(person("1")),"GUARDED_HISTORY_AS_OF").copy(operating=o)
        val funds=result(listOf(archived))
        val fallback=DirectFundPeriodV115.operating(funds,null)
        assertEquals(1,fallback.archiveDays);assertEquals(1000L,fallback.revenue)
        val totals=DirectUnifiedReportV115.fields.associateWith{key->when(key){"revenue","own_revenue"->1100L;"purchase"->400L;"profit"->700L;else->0L}}
        val d=DirectUnifiedReportV115.Day(archived.date,"COMMITTED_PROFIT",totals,emptyList(),null,null)
        val report=DirectUnifiedReportV115.Report(d.date,d.date,listOf(d),totals,emptyList(),emptyList(),1,0,0)
        val combined=DirectFundPeriodV115.operating(funds,report)
        assertEquals(0,combined.archiveDays);assertEquals(1100L,combined.revenue)
        assertEquals(1,combined.covered)
    }
    @Test fun personalTotalsPreserveCoverageAndCountBothDirectionsForOnePerson() {
        val first=day("2026-12-13",listOf(person("1",s=200,ss=300),person("2",r=200,sr=300)))
        val second=day("2026-12-14",listOf(person("1"),person("2")),"GUARDED_HISTORY_AS_OF")
            .copy(ratioSource="CURRENT_DEFAULT_RULES",personalOperating=listOf(
                DirectFundBalanceV115.PersonalOperating("1",100,20,50,-10,60)))
        val absent=day("2026-12-15",null,"UNSAVED_HISTORY")
        val summary=DirectFundPeriodV115.personal(result(listOf(first,second,absent)),null,"1")
        assertEquals(1,summary.operatingDays);assertEquals(2,summary.transferDays)
        assertEquals(1,summary.defaultRuleDays);assertEquals(100L,summary.purchase);assertEquals(-10L,summary.profit)
        assertEquals(60L,summary.operatingBalance);assertEquals(500L,summary.sent)
        assertEquals(0L,summary.received);assertEquals(500L,summary.executed)
        val unknown=DirectFundPeriodV115.personal(result(listOf(first,second,absent)),null,"3")
        assertNull(unknown.purchase);assertNull(unknown.sent)
    }
    @Test fun centerPendingUsesOtherBalancesNotPeriodSums() {
        val d=day("2026-12-15",listOf(person("1"),person("2"),person("3")))
        val funds=result(listOf(d)).copy(center="3",balances=mapOf("1" to -100L,"2" to 70L,"3" to 30L))
        val center=DirectFundPeriodV115.centerPending(funds)!!
        assertEquals(java.math.BigInteger.valueOf(100),center.receivable)
        assertEquals(java.math.BigInteger.valueOf(70),center.payable)
        assertNull(DirectFundPeriodV115.centerPending(funds.copy(balances=null)))
    }
    @Test fun savedPersonalRowRejectsCrossSnapshotTransferMismatch() {
        val p=person("1",s=20).copy(savedBalance=-100L,residual=-80L)
        val d=day("2026-12-15",listOf(p,person("2",r=20)))
        val c=DirectUnifiedReportV115.Cash(200L,100L,0L,100L,100L,20L,
            listOf(DirectUnifiedReportV115.Transfer("1","2",100L,20L)),
            listOf(DirectUnifiedReportV115.CashPerson("1","A",50L,0L,200L,50L,-100L,-80L)))
        val report=DirectUnifiedReportV115.Day(d.date,"COMMITTED_CASH",null,emptyList(),null,c)
        assertEquals(50L,DirectFundPeriodV115.personalDay(d,"1",report)?.purchase)
        assertNull(DirectFundPeriodV115.personalDay(d,"1",report.copy(date="2026-12-14")))
        assertNull(DirectFundPeriodV115.personalDay(d,"1",report.copy(cash=c.copy(
            transfers=listOf(DirectUnifiedReportV115.Transfer("1","2",100L,21L))))))
        assertNull(DirectFundPeriodV115.personalDay(d,"1",null))
    }
}
