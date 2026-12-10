package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class SharedHistoryPeriodTest {
    private val periods=listOf(SharedHistoryPeriod("2026-12-01","2026-12-04"),SharedHistoryPeriod("2026-12-08",null))
    @Test fun consentWindowAndGap() {
        fun allowed(day:String)=SharedBusinessResetPolicy.allowsHistory(day,"2026-12-11",periods)
        assertFalse(allowed("2026-11-30"));assertTrue(allowed("2026-12-01"))
        assertTrue(allowed("2026-12-03"));assertFalse(allowed("2026-12-04"))
        assertFalse(allowed("2026-12-07"));assertTrue(allowed("2026-12-08"))
        assertTrue(allowed("2026-12-11"));assertFalse(allowed("2026-12-12"))
    }
    @Test fun emptyOrSameDayRevokeDoesNotGrantHistory() {
        assertFalse(SharedBusinessResetPolicy.allowsHistory("2026-12-11","2026-12-11",emptyList()))
        assertFalse(SharedBusinessResetPolicy.allowsHistory("2026-12-11","2026-12-11",
            listOf(SharedHistoryPeriod("2026-12-11","2026-12-11"))))
    }
    @Test fun invertedPeriodRejected() {
        assertThrows(IllegalArgumentException::class.java) { SharedHistoryPeriod("2026-12-11","2026-12-10") }
    }
}
