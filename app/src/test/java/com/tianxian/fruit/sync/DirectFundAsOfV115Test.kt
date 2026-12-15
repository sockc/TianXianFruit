package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class DirectFundAsOfV115Test {
    private val d1="2026-12-14"
    private val d2="2026-12-15"
    private val basis="a".repeat(64)
    private fun day(date:String,residual:Long)=DirectFundBalanceV115.Day(date,"VERIFIED_SAVED",
        listOf(DirectFundBalanceV115.Person("1","A",residual,0,0,0,0,false,residual)),null)
    private fun result(through:String,days:List<DirectFundBalanceV115.Day>,amount:Long?)=
        DirectFundBalanceV115.Result(through,amount?.let{mapOf("1" to it,"2" to -it)},if(amount!=null)"2" else null,
            if(amount==null)through else null,if(amount==null)"BLOCKED" else null,days,0,0,openingBasis=if(amount==null)null else basis,effectiveDay=d1)
    private val reference=result(d2,listOf(day(d1,50),day(d2,-20)),500)
    @Test fun readsServerPrefixNotDayResidual() {
        val p=DirectFundAsOfV115.point(reference,result(d1,listOf(day(d1,50)),520),d1)
        assertEquals(520L,p.balances?.get("1"))
        assertEquals(500L,DirectFundAsOfV115.endpoint(reference).balances?.get("1"))
    }
    @Test fun rejectsChangedDayOpeningIdentityOrEndpoint() {
        val good=result(d1,listOf(day(d1,50)),520)
        for(bad in listOf(good.copy(days=listOf(day(d1,51))),good.copy(openingBasis="b".repeat(64)),
            good.copy(center="1"),good.copy(effectiveDay=d2),good.copy(through=d2),
            good.copy(balances=mapOf("1" to 520L,"3" to -520L)))) {
            assertThrows(IllegalArgumentException::class.java){DirectFundAsOfV115.point(reference,bad,d1)}
        }
        assertThrows(IllegalArgumentException::class.java){
            DirectFundAsOfV115.point(reference,result(d2,listOf(day(d2,-20)),501),d2)
        }
    }
    @Test fun missingBalanceNeverBecomesZeroAndObservedZeroIsBounded() {
        val blocked=DirectFundAsOfV115.point(reference,result(d1,listOf(day(d1,50)),null),d1)
        val end=DirectFundAsOfV115.endpoint(reference)
        assertNull(blocked.balances);assertNull(DirectFundAsOfV115.observedZero(listOf(blocked,end),"1"))
        val observed=DirectFundAsOfV115.point(reference,result(d1,listOf(day(d1,50)),0),d1)
        assertEquals(d1,DirectFundAsOfV115.observedZero(listOf(observed,end),"1"))
        assertNull(DirectFundAsOfV115.observedZero(listOf(observed,end),"3"))
    }
}
