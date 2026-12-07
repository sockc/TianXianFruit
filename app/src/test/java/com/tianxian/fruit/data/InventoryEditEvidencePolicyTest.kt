package com.tianxian.fruit.data

import org.junit.Assert.*
import org.junit.Test

class InventoryEditEvidencePolicyTest {
    private val original = InventoryDayItemRecord(1L, "红提", "件", 5.0, 10.0, 1.0, 3.0, true)
    @Test fun staleSourcesAndQuantitiesRejected() {
        assertTrue(InventoryEditEvidencePolicy.sameSource(original, original))
        assertFalse(InventoryEditEvidencePolicy.sameSource(original, original.copy(openingQuantity=4.0)))
        assertFalse(InventoryEditEvidencePolicy.sameSource(original, original.copy(purchasedQuantity=9.0)))
        assertFalse(InventoryEditEvidencePolicy.sameSource(original, original.copy(remainingQuantity=2.0)))
        assertFalse(InventoryEditEvidencePolicy.sameSource(original, original.copy(lossQuantity=2.0)))
        assertFalse(InventoryEditEvidencePolicy.sameSource(original, original.copy(saved=false)))
    }
    @Test fun physicalQuantityGuard() {
        assertTrue(InventoryEditEvidencePolicy.validQuantity(3.0, 1.0, 15.0))
        assertFalse(InventoryEditEvidencePolicy.validQuantity(14.0, 2.0, 15.0))
        assertFalse(InventoryEditEvidencePolicy.validQuantity(Double.NaN, 0.0, 15.0))
        assertFalse(InventoryEditEvidencePolicy.validQuantity(-1.0, 0.0, 15.0))
    }
}
