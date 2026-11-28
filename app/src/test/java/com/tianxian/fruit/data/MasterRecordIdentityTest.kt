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
    @Test fun pilotIsLimitedToTestLedgerNames() {
        assertTrue(MasterRecordIdentity.pilotEnabled("iOS_TEST_主资料"))
        assertFalse(MasterRecordIdentity.pilotEnabled("子琳"))
        assertFalse(MasterRecordIdentity.pilotEnabled("not_iOS_TEST_"))
        assertFalse(MasterRecordIdentity.pilotEnabled("iOS_TEST"))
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
        assertFalse(MasterRecordIdentity.remoteIdentityValid(1L shl 53, null, false))
    }
    @Test fun distinctLowBitsProduceDistinctIds() {
        assertNotEquals(MasterRecordIdentity.androidId(UUID(1, 123)),
            MasterRecordIdentity.androidId(UUID(1, 124)))
    }
}
