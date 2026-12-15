package com.tianxian.fruit.sync
import org.junit.Assert.*
import org.junit.Test
class DirectFundDateRangeTest {
    private val today="2026-12-16"
    @Test fun calendarPresetsAndLongRangePages() {
        val f=DirectFundDateRange.Filter.LAST_90
        val r=DirectFundDateRange.select(f,today,today,null)
        assertEquals(90L,r.days)
        val a=DirectFundDateRange.page(r)
        val b=DirectFundDateRange.previous(r,a)!!
        val c=DirectFundDateRange.previous(r,b)!!
        assertEquals(31L,a.days);assertEquals(31L,b.days);assertEquals(28L,c.days)
        assertNull(DirectFundDateRange.previous(r,c))
        assertEquals(b,DirectFundDateRange.next(r,c))
        assertEquals(a,DirectFundDateRange.next(r,b))
        assertEquals(DirectFundDateRange.Range("2026-11-01","2026-11-30"),DirectFundDateRange.select(DirectFundDateRange.Filter.LAST_MONTH,today,today,null))
        assertEquals(DirectFundDateRange.Range("2026-12-15","2026-12-15"),DirectFundDateRange.select(DirectFundDateRange.Filter.YESTERDAY,today,today,null))
        assertEquals("2026-12-10",DirectFundDateRange.select(DirectFundDateRange.Filter.ALL,today,today,"2026-12-10").start)
    }
}
