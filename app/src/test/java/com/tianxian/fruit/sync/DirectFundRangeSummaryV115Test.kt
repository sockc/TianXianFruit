package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class DirectFundRangeSummaryV115Test {
    private val range=DirectFundDateRange.Range("2026-09-18","2026-12-16")
    private fun page(r:DirectFundDateRange.Range,n:Long):DirectFundRangeSummaryV115.Page {
        val days=(0 until r.days.toInt()).map{i->
            val d=java.time.LocalDate.parse(r.start).plusDays(i.toLong()).toString()
            val person=DirectFundBalanceV115.Person("1","A",0,0,0,0,0,false)
            val op=DirectFundBalanceV115.Operating(1,0,n,n-1,0,0,n,0)
            DirectFundBalanceV115.Day(d,"GUARDED_HISTORY_AS_OF",listOf(person),null,op,
                listOf(DirectFundBalanceV115.PersonalOperating("1",1,0,n,n-1,0)))
        }
        return DirectFundRangeSummaryV115.Page(r,DirectFundBalanceV115.Result(r.end,null,null,null,null,days,0,0,
            effectiveDay="2026-09-18"),null)
    }
    @Test fun exactDisjointRangeAndPartialCoverage() {
        val pages=DirectFundRangeSummaryV115.pages(range)
        assertEquals(listOf(31L,31L,28L),pages.map{it.days})
        val full=DirectFundRangeSummaryV115.summarize(range,pages.map{page(it,10)})
        assertEquals(90,full.requested);assertEquals(90,full.loaded)
        assertEquals(900L,full.revenue);assertEquals(90L,full.purchase)
        assertEquals(810L,full.profit);assertEquals(900L,full.people["1"]?.revenue)
        val partial=DirectFundRangeSummaryV115.summarize(range,listOf(page(pages[0],10)))
        assertEquals(31,partial.loaded);assertEquals(31,partial.operating)
        assertEquals(310L,partial.revenue)
        assertNull(DirectFundRangeSummaryV115.summarize(range,emptyList()).revenue)
    }
    @Test fun rejectsDuplicatesAndChangedOpening() {
        val pages=DirectFundRangeSummaryV115.pages(range)
        val a=page(pages[0],10)
        assertThrows(IllegalArgumentException::class.java){DirectFundRangeSummaryV115.summarize(range,listOf(a,a))}
        val b=page(pages[1],10)
        val aa=a.copy(funds=a.funds.copy(balances=mapOf("1" to 0L),openingBasis="a",center="1"))
        val bb=b.copy(funds=b.funds.copy(balances=mapOf("1" to 0L),openingBasis="b",center="1"))
        assertThrows(IllegalArgumentException::class.java){DirectFundRangeSummaryV115.summarize(range,listOf(aa,bb))}
    }
}
