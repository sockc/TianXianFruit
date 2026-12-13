package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class DirectFundCaptureThrottleTest {
    private fun scope(day: String = "2026-12-13") =
        DirectBusinessV115.Scope("test", UUID.randomUUID().toString(), day, "device")

    @Test fun repeatedFinanceScreenRefreshDoesNotRepeatCapture() {
        val s = scope()
        assertTrue(DirectBusinessV115.claimFundCapture(s, 0))
        assertFalse(DirectBusinessV115.claimFundCapture(s, 119999))
        assertTrue(DirectBusinessV115.claimFundCapture(s, 120000))
    }

    @Test fun differentBookAndDayHaveIndependentThrottle() {
        val s = scope()
        assertTrue(DirectBusinessV115.claimFundCapture(s, 100))
        assertTrue(DirectBusinessV115.claimFundCapture(s.copy(day = "2026-12-14"), 100))
        assertTrue(DirectBusinessV115.claimFundCapture(scope(), 100))
    }
}
