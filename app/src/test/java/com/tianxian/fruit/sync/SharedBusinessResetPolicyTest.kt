package com.tianxian.fruit.sync
import org.junit.Assert.*
import org.junit.Test
class SharedBusinessResetPolicyTest {
    @Test fun onlyServerDayPulls() {
        assertTrue(SharedBusinessResetPolicy.shouldPull("2026-12-10","2026-12-10"))
        assertFalse(SharedBusinessResetPolicy.shouldPull("2026-12-09","2026-12-10"))
        assertFalse(SharedBusinessResetPolicy.shouldPull("2026-12-11","2026-12-10"))
    }
    @Test fun revokedOrChangedGrantHidesSnapshot() {
        assertTrue(SharedBusinessResetPolicy.canDisplay(2,2))
        assertFalse(SharedBusinessResetPolicy.canDisplay(2,null))
        assertFalse(SharedBusinessResetPolicy.canDisplay(2,3))
    }
    @Test fun exactMoney() {
        assertEquals("1200.00",SharedBusinessResetPolicy.amount("1200.00").toPlainString())
        assertTrue(runCatching { SharedBusinessResetPolicy.amount("1200.001") }.isFailure)
    }
}
