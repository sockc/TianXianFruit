package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class SharedPendingEditPolicyTest {
    @Test fun decimalLimitsMatchServer() {
        val p = SharedPendingEditPolicy
        assertEquals("2.125",p.quantity("2.125"))
        assertEquals("23.45",p.amount("23.45"))
        assertEquals("0",p.amount("0.00"))
        assertNull(p.quantity("0"))
        assertNull(p.quantity("1.0001"))
        assertNull(p.amount("1.001"))
        assertNull(p.amount("-1"))
        assertNull(p.amount("1e2"))
        assertNull(p.quantity("1000000000"))
        assertNull(p.amount("10000000000"))
        assertNull(p.quantity("."))
    }
}
