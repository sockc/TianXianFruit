package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class DirectFundCarryV115Test {
    private val start = LocalDate.parse("2026-12-01")
    private val opening = DirectFundCarryV115.Opening(start, mapOf("a" to 10000L, "b" to -3000L, "center" to -7000L))
    private fun e(raw: Long = 0, saved: Long? = null, cleared: Boolean = false,
                  sent: Long = 0, received: Long = 0, cutoff: Long = 0, cutoffClear: Boolean = false) =
        DirectFundCarryV115.Evidence(raw, saved, cleared, sent, received,
            standaloneReceived = cutoff, cutoffCleared = cutoffClear)
    private fun day(offset: Long, a: DirectFundCarryV115.Evidence = e(), b: DirectFundCarryV115.Evidence = e()) =
        DirectFundCarryV115.Day(start.plusDays(offset), mapOf("a" to a, "b" to b, "center" to e()))
    private fun run(vararg days: DirectFundCarryV115.Day) =
        DirectFundCarryV115.calculate(opening, start.plusDays(days.size.toLong()), "center", days.toList())

    @Test fun preCutoverDebtAndUnsavedOperatingDaysCarryForward() {
        val points = run(day(1, e(500), e(-200)), day(2))
        assertEquals(mapOf("a" to 10500L, "b" to -3200L, "center" to -7300L), points.last().balances)
    }

    @Test fun savedPartialUsesSnapshotRatherThanLiveRawAndIndependentPayment() {
        val result = run(day(1, e(raw = 99999, saved = 4000, received = 1500, cutoff = 1000)))
        assertEquals(11500L, result.last().balances.getValue("a"))
    }

    @Test fun actualDailyClearResetsOlderCarryAndNextDayStartsFresh() {
        val points = run(day(1, e(saved = 2000, received = 2000)), day(2, e(300)))
        assertEquals(0L, points.first().balances.getValue("a"))
        assertEquals(300L, points.last().balances.getValue("a"))
        assertEquals(2700L, points.last().balances.getValue("center"))
    }

    @Test fun completeZeroBalanceDayIsNotAClearCheckpoint() {
        assertEquals(10000L, run(day(1, e(saved = 0, cleared = true))).last().balances.getValue("a"))
    }

    @Test fun standaloneCutoffClearAndReversalRecalculateFromOriginalEvidence() {
        val cleared = run(day(1, e(cutoff = 10000, cutoffClear = true)))
        val reversed = run(day(1))
        assertEquals(0L, cleared.last().balances.getValue("a"))
        assertEquals(10000L, reversed.last().balances.getValue("a"))
    }

    @Test fun unknownDaysAndMissingPartnerFailClosed() {
        assertThrows(IllegalArgumentException::class.java) {
            run(DirectFundCarryV115.Day(start.plusDays(1), null))
        }
        assertThrows(IllegalArgumentException::class.java) {
            run(DirectFundCarryV115.Day(start.plusDays(1), mapOf("a" to e())))
        }
        assertThrows(IllegalArgumentException::class.java) { run(day(2)) }
        assertThrows(IllegalArgumentException::class.java) {
            DirectFundCarryV115.calculate(opening, start.plusDays(2), "center", listOf(day(1)))
        }
    }

    @Test fun unbalancedOpeningAndOverflowFailClosed() {
        assertThrows(IllegalArgumentException::class.java) {
            DirectFundCarryV115.calculate(opening.copy(balances = opening.balances + ("center" to 0L)),
                start, "center", emptyList())
        }
        assertThrows(ArithmeticException::class.java) { run(day(1, e(Long.MAX_VALUE))) }
    }
}
