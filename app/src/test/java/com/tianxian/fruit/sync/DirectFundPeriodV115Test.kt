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
        val s=DirectFundPeriodV115.operating(report)
        assertEquals(1,s.covered);assertEquals(2,s.requested);assertEquals(1000L,s.revenue)
        assertEquals(400L,s.purchase);assertEquals(600L,s.profit)
        val none=report.copy(end=missing.date,days=listOf(missing),operatingCount=0,
            totals=DirectUnifiedReportV115.fields.associateWith{0L})
        assertNull(DirectFundPeriodV115.operating(none).revenue)
    }
}
