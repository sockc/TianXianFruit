package com.tianxian.fruit.sync

import java.math.BigDecimal
import org.junit.Assert.*
import org.junit.Test

class SharedBusinessOvernightPolicyTest {
    private fun v(vararg n:String)=n.map(::BigDecimal)
    @Test fun exactPreviousAndFollowing() {
        assertEquals(v("515.00","400.00","200.00"),SharedBusinessOvernightPolicy.adjusted(
            v("500.00","400.00","200.00"),v("25.00","0.00","0.00"),v("40.00","0.00","0.00"),listOf(true,true,true)))
    }
    @Test fun preservesOriginalDeductFlags() {
        assertEquals(v("540","398","201"),SharedBusinessOvernightPolicy.adjusted(
            v("500","400","200"),v("25","2","5"),v("40","0","1"),listOf(false,true,false)))
    }
    @Test fun refusesUnderflowAndMalformedInput() {
        assertNull(SharedBusinessOvernightPolicy.adjusted(v("0","1","0"),v("2","0","0"),v("0","0","0"),listOf(true,true,true)))
        assertNull(SharedBusinessOvernightPolicy.adjusted(v("0"),v("0","0","0"),v("0","0","0"),listOf(true,true,true)))
    }
}
