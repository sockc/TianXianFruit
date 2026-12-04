package com.tianxian.fruit.data

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class MasterRecordIdentityTest {
    @Test fun namespacesAreDisjointAndExactlyRepresentable() {
        for (uuid in listOf(UUID(0, 0), UUID(-1L, -1L), UUID.randomUUID())) {
            val id = MasterRecordIdentity.androidId(uuid)
            assertTrue(id >= MasterRecordIdentity.ANDROID_MIN)
            assertTrue(id < MasterRecordIdentity.ANDROID_MAX_EXCLUSIVE)
            assertTrue(id < MasterRecordIdentity.SERVER_MIN)
            assertEquals(id, id.toDouble().toLong())
            assertEquals(id, MasterRecordIdentity.androidId(uuid))
        }
    }
    @Test fun wireIdentityRejectsTruncationAndOutOfRange() {
        assertEquals(1L, MasterRecordIdentity.exactWireId(1))
        assertEquals(1125899906842624L, MasterRecordIdentity.exactWireId(1125899906842624.0))
        assertEquals(17L, MasterRecordIdentity.exactWireId("17.000"))
        for (raw in listOf(null, true, -1, 0, 1.25, "1.25", "1e2", Double.NaN,
            (1L shl 53).toDouble(), (1L shl 24).toFloat(), "9223372036854775808")) {
            assertNull(MasterRecordIdentity.exactWireId(raw))
        }
    }
    @Test fun legacyInt64IdentitiesRemainExactAndNeverMergeAdjacentRows() {
        val first = 43866149000000001L
        val second = first + 1L
        assertEquals(first, MasterRecordIdentity.exactWireId(first))
        assertEquals(second, MasterRecordIdentity.exactWireId(second.toString()))
        assertEquals(second, MasterRecordIdentity.exactWireId(second))
        assertEquals(first, MasterRecordIdentity.exactWireId(first.toString()))
        assertEquals(first, MasterRecordIdentity.exactWireId("$first.000"))
        assertEquals(Long.MAX_VALUE, MasterRecordIdentity.exactWireId(Long.MAX_VALUE))
        assertNull(MasterRecordIdentity.exactWireId(first.toDouble()))
        assertFalse(MasterRecordIdentity.remoteIdentityValid(second, first, false))
        assertFalse(MasterRecordIdentity.remoteIdentityValid(first, null, true))
    }
    @Test fun ruleIdsUseTheSamePilotNamespace() {
        assertTrue("profit_rule" in MasterRecordIdentity.tables)
        assertTrue(MasterRecordIdentity.androidId(UUID(0, 8)) in
            MasterRecordIdentity.ANDROID_MIN until MasterRecordIdentity.ANDROID_MAX_EXCLUSIVE)
    }
    @Test fun remoteIdentityNeverSilentlyRemapsMasterRows() {
        val id = MasterRecordIdentity.SERVER_MIN + 17
        assertTrue(MasterRecordIdentity.remoteIdentityValid(id, null, false))
        assertTrue(MasterRecordIdentity.remoteIdentityValid(id, id, false))
        assertFalse(MasterRecordIdentity.remoteIdentityValid(id, id + 1, false))
        assertFalse(MasterRecordIdentity.remoteIdentityValid(id, null, true))
        assertFalse(MasterRecordIdentity.remoteIdentityValid(0, null, false))
        assertTrue(MasterRecordIdentity.remoteIdentityValid(1L shl 53, null, false))
        assertTrue(MasterRecordIdentity.remoteIdentityValid(Long.MAX_VALUE, Long.MAX_VALUE, false))
    }
    @Test fun distinctLowBitsProduceDistinctIds() {
        assertNotEquals(MasterRecordIdentity.androidId(UUID(1, 123)),
            MasterRecordIdentity.androidId(UUID(1, 124)))
    }
}
