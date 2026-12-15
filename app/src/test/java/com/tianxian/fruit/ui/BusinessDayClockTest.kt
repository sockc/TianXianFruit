package com.tianxian.fruit.ui

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class BusinessDayClockTest {
    @Test fun beijingBoundary() {
        assertEquals("2026-12-10",BusinessDayClock.currentDay(Instant.parse("2026-12-10T15:59:59Z")))
        assertEquals("2026-12-10",BusinessDayClock.currentDay(Instant.parse("2026-12-10T16:00:00Z")))
        assertEquals("2026-12-10",BusinessDayClock.currentDay(Instant.parse("2026-12-10T20:59:59Z")))
        assertEquals("2026-12-11",BusinessDayClock.currentDay(Instant.parse("2026-12-10T21:00:00Z")))
    }

    @Test fun yearBoundaryUsesBusinessDayNotNaturalDay() {
        assertEquals("2026-12-31",BusinessDayClock.currentDay(Instant.parse("2026-12-31T20:59:59Z")))
        assertEquals("2027-01-01",BusinessDayClock.currentDay(Instant.parse("2026-12-31T21:00:00Z")))
    }

    @Test fun firstDayOfMonthStillBelongsToPreviousOperatingDayBeforeFive() {
        assertEquals("2026-11-30",BusinessDayClock.currentDay(Instant.parse("2026-11-30T16:00:00Z")))
        assertEquals("2026-12-01",BusinessDayClock.currentDay(Instant.parse("2026-11-30T21:00:00Z")))
    }

    @Test fun directSettlementClampsNaturalDayBeforeFiveWithoutChangingHistory() {
        val before=Instant.parse("2026-12-15T19:20:48Z")
        val boundary=Instant.parse("2026-12-15T21:00:00Z")
        assertEquals("2026-12-15",BusinessDayClock.settlementDate("2026-12-16",before))
        assertEquals("2026-12-14",BusinessDayClock.settlementDate("2026-12-14",before))
        assertEquals("2026-12-16",BusinessDayClock.settlementDate("2026-12-16",boundary))
        assertEquals("2026-12-15",BusinessDayClock.settlementDate("2026-12-15",boundary))
        assertEquals("2026-12-31",BusinessDayClock.settlementDate("2027-01-01",Instant.parse("2026-12-31T19:00:00Z")))
    }

    @Test fun rolloverDoesNotMoveHistoryOrActiveEditor() {
        val old="2026-12-10"; val next="2026-12-11"
        assertEquals(next,BusinessDayClock.rollover(old,old,next,false))
        assertEquals(old,BusinessDayClock.rollover(old,old,next,true))
        assertEquals("2026-12-09",BusinessDayClock.rollover("2026-12-09",old,next,false))
    }
}
