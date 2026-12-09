package com.tianxian.fruit.data

import org.junit.Assert.*
import org.junit.Test

class V64FinanceCorrectionTest {
    private val date = "2026-12-02"
    private val old = V64FinanceIdentity("settlement_transfer", "old", 4, date)
    private val current = V64FinanceIdentity("settlement_transfer", "new", 1, date)
    private val state = V64FinanceCorrection(setOf(date), listOf(old), listOf(current), true)

    @Test fun oldAndInventedFinanceIdentitiesNeverUpload() {
        assertTrue(state.valid)
        assertTrue(state.blockedPending("settlement_transfer", "old", date, "UPSERT"))
        assertTrue(state.blockedPending("settlement_transfer", "invented", date, "UPSERT"))
        assertTrue(state.blockedPending("profit_distribution", "invented", date, "UPSERT"))
        assertTrue(state.blockedPending("settlement_transfer", "new", date, "DELETE"))
        assertTrue(state.blockedPending("settlement_transfer", "unknown", null, "UPSERT"))
    }

    @Test fun currentTransferProgressAndUnrelatedDaysRemainSupported() {
        assertFalse(state.blockedPending("settlement_transfer", "new", date, "UPSERT"))
        assertFalse(state.blockedPending("settlement_transfer", "other", "2026-12-03", "UPSERT"))
        assertFalse(state.blockedPending("purchase_order", "order", date, "UPSERT"))
    }

    @Test fun invalidatedIdentitiesCannotDisappearOrChangeVersion() {
        assertFalse(V64FinanceCorrection.empty.canReplace(state))
        assertFalse(state.copy(invalidated = listOf(old.copy(version=5))).canReplace(state))
        assertFalse(state.copy(active = listOf(old)).valid)
        assertTrue(state.copy(active=emptyList(), rebuildEnabled=false).canReplace(state))
        assertTrue(state.isInvalidated("settlement_transfer","old",4))
        assertFalse(state.isInvalidated("settlement_transfer","old",3))
    }
    @Test fun exactCorrectedPlanReadbackRequired() {
        assertTrue(state.matchesReadback(listOf(current),listOf(old)))
        assertTrue(state.matchesReadback(listOf(current),emptyList()))
        assertFalse(state.matchesReadback(emptyList(),listOf(old)))
        assertFalse(state.matchesReadback(listOf(current.copy(version=2)),listOf(old)))
        assertFalse(state.matchesReadback(listOf(current,old),emptyList()))
        assertFalse(state.matchesReadback(listOf(current),listOf(old.copy(version=3))))
        assertFalse(state.matchesReadback(listOf(current,current),listOf(old)))
    }
}
