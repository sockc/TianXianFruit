package com.tianxian.fruit.data

import com.tianxian.fruit.shared.InventoryCostSession
import kotlin.test.*

class BaselinePoliciesTest {
    @Test fun unknownCostStaysIncompleteUntilStockClears() {
        val tracker = InventoryCostSession()
        tracker.purchase(1.0, 0.0, false)
        tracker.purchase(1.0, 100.0, true)
        tracker.snapshot(1.0)
        assertFalse(tracker.complete)
        tracker.snapshot(0.0)
        assertTrue(tracker.complete)
        assertNull(tracker.unitCost)
        tracker.purchase(2.0, 200.0, true)
        assertEquals(100.0, tracker.unitCost!!, 0.000001)
    }
    @Test fun costCarriesAcrossDays() {
        val tracker = InventoryCostSession()
        tracker.purchase(2.0, 200.0, true)
        tracker.snapshot(1.0)
        tracker.purchase(1.0, 200.0, true)
        tracker.snapshot(0.5)
        assertTrue(tracker.complete)
        assertEquals(150.0, tracker.unitCost!!, 0.000001)
        assertEquals(75.0, tracker.cost, 0.000001)
    }
    @Test fun refreshPreservesEditedAndRemovedDraftFields() {
        val inputs = mutableMapOf("edited" to "3", "clean" to "1.00", "removedEdited" to "2", "removedClean" to "1")
        val baseline = mutableMapOf("edited" to "1", "clean" to "1", "removedEdited" to "1", "removedClean" to "1")
        val latest = mapOf("edited" to "9", "clean" to "4", "new" to "5")
        DraftRefreshPolicy.merge(inputs, baseline, latest)
        assertEquals(mapOf("edited" to "3", "clean" to "4", "removedEdited" to "2", "new" to "5"), inputs)
        assertEquals(latest, baseline)
        assertFalse(DraftRefreshPolicy.sameQuantity("NaN", "1"))
        assertTrue(DraftRefreshPolicy.sameQuantity("1", "1.0000001"))
    }
    @Test fun localOnlyAndErrorPoliciesMatchAndroid() {
        assertTrue(SyncTablePolicy.isLocalOnly("weather_snapshot"))
        assertTrue(SyncTablePolicy.isLocalOnly("daily_business_score"))
        assertFalse(SyncTablePolicy.isLocalOnly("business_weather_history"))
        assertFalse(SyncTablePolicy.isLocalOnly("purchase_order"))
        assertEquals("table", SyncStatusPolicy.error("global", "table"))
        assertEquals("global", SyncStatusPolicy.error("global", ""))
    }
}
