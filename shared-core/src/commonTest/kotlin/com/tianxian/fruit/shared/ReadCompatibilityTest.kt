package com.tianxian.fruit.shared

import kotlin.test.*

class ReadCompatibilityTest {
    @Test fun adjacentLegacyIdsRemainDistinct() {
        val first = 43_866_149_000_000_001L
        assertEquals(first, ExactLedgerIdentity.positiveText(first.toString()))
        assertEquals(first + 1, ExactLedgerIdentity.positiveText((first + 1).toString()))
        assertEquals(first, ExactLedgerIdentity.positiveText("$first.000"))
        assertEquals(Long.MAX_VALUE, ExactLedgerIdentity.positiveText(Long.MAX_VALUE.toString()))
        assertNull(ExactLedgerIdentity.positiveDouble(first.toDouble()))
        assertNull(ExactLedgerIdentity.positiveFloat(16_777_216f))
        assertFalse(ExactLedgerIdentity.remoteIdentityValid(first + 1, first, false))
        assertFalse(ExactLedgerIdentity.remoteIdentityValid(first, null, true))
    }
    @Test fun invalidIdsAreNotCoerced() {
        for (text in listOf("", "0", "-1", "1.25", "1e2", " 1", "9223372036854775808", "1."))
            assertNull(ExactLedgerIdentity.positiveText(text), text)
        assertNull(ExactLedgerIdentity.positiveDouble(Double.NaN))
        assertEquals(17L, ExactLedgerIdentity.positiveText("17.000"))
        assertEquals(9_007_199_254_740_991L, ExactLedgerIdentity.positiveDouble(9_007_199_254_740_991.0))
        assertNull(ExactLedgerIdentity.positiveDouble(9_007_199_254_740_992.0))
    }
    @Test fun missingNullZeroAndInvalidRemainDistinct() {
        val missing = ReadCompatibility.numeric(false, false, null)
        val explicitNull = ReadCompatibility.numeric(true, true, null)
        val zero = ReadCompatibility.numeric(true, false, 0.0)
        val bad = ReadCompatibility.numeric(true, false, Double.NaN)
        assertEquals(FieldPresence.MISSING, missing.presence)
        assertEquals(FieldPresence.NULL, explicitNull.presence)
        assertEquals(FieldPresence.VALID, zero.presence)
        assertEquals(FieldPresence.INVALID, bad.presence)
        assertEquals(0.0, ReadCompatibility.legacyMissingZero(missing))
        assertNull(ReadCompatibility.legacyMissingZero(explicitNull))
        assertNull(ReadCompatibility.legacyMissingZero(bad))
    }
    @Test fun versionsDoNotOverwriteOnAmbiguousReplay() {
        assertEquals(ReplayDecision.APPLY, ReadReplayPolicy.decide(null, 1, false))
        assertEquals(ReplayDecision.IGNORE_OLDER, ReadReplayPolicy.decide(5, 4, false))
        assertEquals(ReplayDecision.IDENTICAL, ReadReplayPolicy.decide(5, 5, true))
        assertEquals(ReplayDecision.CONFLICT, ReadReplayPolicy.decide(5, 5, false))
        assertEquals(ReplayDecision.APPLY, ReadReplayPolicy.decide(5, 6, false))
        assertEquals(ReplayDecision.INVALID, ReadReplayPolicy.decide(null, 0, false))
    }
    @Test fun historicalStatusIsNotAProfitPreview() {
        val paid = HistoricalTransferEvidence(100.0, 100.0, null)
        val unpaid = HistoricalTransferEvidence(100.0, 0.0, null)
        val partial = HistoricalTransferEvidence(100.0, 30.0, null)
        val cutoff = HistoricalTransferEvidence(100.0, 0.0, "2026-11-30")
        fun state(vararg transfers: HistoricalTransferEvidence) =
            HistoricalSettlementRead.classify(true, 1, transfers.toList()).state
        assertEquals(HistoricalSettlementState.SAVED_COMPLETE, state())
        assertEquals(HistoricalSettlementState.SAVED_COMPLETE, state(paid))
        assertEquals(HistoricalSettlementState.SAVED_UNPAID, state(unpaid))
        assertEquals(HistoricalSettlementState.SAVED_PARTIAL, state(partial))
        assertEquals(HistoricalSettlementState.SAVED_PARTIAL, state(paid, unpaid))
        val covered = HistoricalSettlementRead.classify(true, 1, listOf(cutoff))
        assertEquals(HistoricalSettlementState.SAVED_COMPLETE, covered.state)
        assertEquals("2026-11-30", covered.latestCutoffDate)
        assertEquals(HistoricalSettlementState.UNKNOWN, HistoricalSettlementRead.classify(false, 1, emptyList()).state)
        assertEquals(HistoricalSettlementState.UNKNOWN, HistoricalSettlementRead.classify(true, 2, emptyList()).state)
        assertEquals(HistoricalSettlementState.UNKNOWN, HistoricalSettlementRead.classify(true, 0, listOf(paid)).state)
        assertEquals(HistoricalSettlementState.NO_SAVED_RECORD, HistoricalSettlementRead.classify(true, 0, emptyList()).state)
        assertEquals(HistoricalSettlementState.UNKNOWN, state(HistoricalTransferEvidence(10.0, 11.0, null)))
    }
}
