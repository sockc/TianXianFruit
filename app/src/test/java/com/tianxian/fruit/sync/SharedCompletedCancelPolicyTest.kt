package com.tianxian.fruit.sync
import org.junit.Assert.*
import org.junit.Test
class SharedCompletedCancelPolicyTest {
    @Test fun verifiesAllOrderAmountsWithoutFloatingPoint() {
        val p=SharedCompletedCancelPolicy
        assertTrue(p.amountsMatch("0.30",listOf("0.1","0.20","0")))
        assertFalse(p.amountsMatch("0.30",listOf("0.1")))
        assertFalse(p.amountsMatch("1",listOf("2","-1")))
        assertFalse(p.amountsMatch("0",emptyList()))
        assertFalse(p.amountsMatch("1",listOf("NaN")))
        assertFalse(p.amountsMatch("31",List(31){"1"}))
    }
}
