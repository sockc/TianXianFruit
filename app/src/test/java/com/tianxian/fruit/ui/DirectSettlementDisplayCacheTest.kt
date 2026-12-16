package com.tianxian.fruit.ui

import com.tianxian.fruit.sync.DirectBusinessV115
import com.tianxian.fruit.sync.DirectFundBalanceV115
import com.tianxian.fruit.sync.DirectSettlementRecordsV115
import org.junit.Assert.*
import org.junit.Test

class DirectSettlementDisplayCacheTest {
    private val date="2026-12-15"
    private val scope=DirectBusinessV115.Scope("session-a","d0da5627-1dfa-4cbe-84d1-88e1c0207964",date,"device-a")
    private fun result(day:String=date,balances:Map<String,Long>?=mapOf("1" to 100L,"2" to -100L))=
        DirectFundBalanceV115.Result(day,balances,"1",null,null,
            listOf(DirectFundBalanceV115.Day(day,"VERIFIED_SAVED",null,null)),0,0)
    @Test fun exactRangeAndScopeAndExpiry() {
        var clock=100L
        val c=DirectSettlementDisplayCache{clock}
        c.saveFund(scope,date,date,result(),mapOf("1" to "甲","2" to "乙","3" to "excluded"))
        assertEquals(mapOf("1" to 100L,"2" to -100L),c.fund(scope,date,date)?.balances)
        assertEquals(setOf("1","2"),c.fund(scope,date,date)?.names?.keys)
        assertNull(c.fund(scope,"2026-12-14",date))
        clock+=300001L
        assertNull(c.fund(scope,date,date))
        c.saveFund(scope,date,date,result(),emptyMap())
        assertNull(c.fund(scope.copy(sessionKey="session-b"),date,date))
        assertNull(c.fund(scope,date,date))
    }
    @Test fun unavailableFundRemovesOldSnapshotAndDayChangeClears() {
        val c=DirectSettlementDisplayCache{100L}
        c.saveFund(scope,date,date,result(),emptyMap())
        c.saveFund(scope,date,date,result(balances=null),emptyMap())
        assertNull(c.fund(scope,date,date))
        c.saveFund(scope,date,date,result(),emptyMap())
        assertNull(c.fund(scope.copy(day="2026-12-16"),date,date))
    }
    @Test fun cacheHasBoundedEntriesAndNoUnknownHistory() {
        val c=DirectSettlementDisplayCache{100L}
        for(i in 10..15) {
            val d="2026-12-$i"
            c.saveFund(scope,d,d,result(d),emptyMap())
        }
        assertNull(c.fund(scope,"2026-12-10","2026-12-10"))
        assertNotNull(c.fund(scope,date,date))
        val partial=DirectSettlementRecordsV115.View(emptyList(),1,0,0,false)
        c.saveHistory(scope,date,date,partial)
        assertNull(c.history(scope,date,date))
        c.saveHistory(scope,date,date,partial.copy(cutoffRead=true))
        assertEquals(java.math.BigInteger.ZERO,c.history(scope,date,date)?.total)
        assertNull(c.history(scope.copy(device="device-b"),date,date))
    }
}
