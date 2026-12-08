package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class UnifiedSharingPolicyTest {
    private val p = UnifiedSharingPolicy
    private val ab = SharingGrantKey("A", "B", SharingModule.BUSINESS)
    private val ac = ab.copy(recipientBook = "C")
    private val bc = ab.copy(sourceBook = "B", recipientBook = "C")
    private val grant = SharingGrant(ab, SharingAccess.EDIT, 2, true)

    @Test fun invitationChainDoesNotTransmitOwnerAccess() {
        val rows = listOf(grant, SharingGrant(bc, SharingAccess.EDIT, 1, true))
        assertEquals(SharingAccess.NONE, p.access(ac, rows, true))
        assertFalse(p.canRequestGrant("B", ac, setOf("B")))
        assertTrue(p.canRequestGrant("A", ac, setOf("A")))
        val direct = SharingGrant(ac, SharingAccess.VIEW, 1, true)
        assertEquals(SharingAccess.VIEW, p.access(ac, rows + direct, true))
        assertEquals(SharingAccess.VIEW, p.access(ac, listOf(direct), true))
    }

    @Test fun directionsModulesAndLedgersRemainIndependent() {
        for (key in listOf(ab.copy(sourceBook = "B", recipientBook = "A"),
            ab.copy(module = SharingModule.PURCHASE), ab.copy(recipientBook = "C"))) {
            assertEquals(SharingAccess.NONE, p.access(key, listOf(grant), true))
        }
    }

    @Test fun unverifiedDuplicatePendingAndRevokedGrantsFailClosed() {
        assertEquals(SharingAccess.NONE, p.access(ab, listOf(grant), false))
        assertEquals(SharingAccess.NONE, p.access(ab, listOf(grant, grant), true))
        assertEquals(SharingAccess.NONE, p.access(ab, listOf(grant.copy(accepted = false)), true))
        assertEquals(SharingAccess.NONE, p.access(ab, listOf(grant.copy(access = SharingAccess.NONE)), true))
        assertEquals(SharingAccess.NONE, p.access(ab, listOf(grant.copy(revision = 0)), true))
    }

    @Test fun editsRequireCurrentGrantAndUnlockedRecord() {
        assertTrue(p.canEdit(ab, listOf(grant), true, false, 2))
        assertFalse(p.canEdit(ab, listOf(grant), true, true, 2))
        assertFalse(p.canEdit(ab, listOf(grant), true, false, 1))
        assertFalse(p.canEdit(ab, listOf(grant.copy(access = SharingAccess.VIEW)), true, false, 2))
    }

    @Test fun inventoryCostPermissionIsIndependent() {
        val key = ab.copy(module = SharingModule.INVENTORY)
        val inventory = grant.copy(key = key)
        assertFalse(p.canViewCost(key, listOf(inventory), true))
        assertTrue(p.canViewCost(key, listOf(inventory.copy(costVisible = true)), true))
        assertFalse(p.canViewCost(key, listOf(inventory.copy(costVisible = true)), false))
        assertFalse(p.canViewCost(ab, listOf(grant.copy(costVisible = true)), true))
    }

    @Test fun viewPermissionCanImportOnlyWithOwnSettingsAndCompleteMappings() {
        val key = SharingReceiptKey("B", "A", SharingModule.BUSINESS, "record-1")
        val rows = listOf(grant.copy(access = SharingAccess.VIEW))
        val mappings = setOf(SharingMapping.LOCATION, SharingMapping.COLLECTOR)
        assertTrue(p.canFirstImport(key, rows, true, true, mappings, false, true, false, emptySet()))
        assertFalse(p.canFirstImport(key, rows, true, false, mappings, false, true, false, emptySet()))
        assertFalse(p.canFirstImport(key, rows, true, true, setOf(SharingMapping.LOCATION), false, true, false, emptySet()))
        assertFalse(p.canFirstImport(key, rows, true, true, mappings, false, false, false, emptySet()))
        assertFalse(p.canFirstImport(key, rows, true, true, mappings, false, true, true, emptySet()))
        assertFalse(p.canFirstImport(key, rows, true, true, mappings, false, true, false, setOf(key)))
    }

    @Test fun inventoryRequiresWarehouseMappingOnlyWhenTracked() {
        assertEquals(setOf(SharingMapping.PRODUCT, SharingMapping.UNIT),
            p.requiredMappings(SharingModule.INVENTORY, false))
        assertTrue(SharingMapping.WAREHOUSE in p.requiredMappings(SharingModule.INVENTORY, true))
    }

    @Test fun aggregatesDeduplicateOriginalsAcrossRecipientsNotAcrossOwners() {
        val key = SharingReceiptKey("B", "A", SharingModule.BUSINESS, "record-1")
        assertEquals(1, p.distinctOriginals(listOf(key, key, key.copy(recipientBook = "C"))).size)
        assertEquals(2, p.distinctOriginals(listOf(key, key.copy(sourceBook = "D"))).size)
    }
}
