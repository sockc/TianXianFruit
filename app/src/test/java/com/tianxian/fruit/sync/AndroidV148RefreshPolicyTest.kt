package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class AndroidV148RefreshPolicyTest {
    @Test fun noEventsOnlyUpdateStatus() {
        assertTrue(SyncRefreshPolicy.affected(emptySet()).isEmpty())
    }
    @Test fun customerAndWeatherDoNotRefreshPurchaseOrInventory() {
        val affected = SyncRefreshPolicy.affected(setOf(SyncRefreshPolicy.CUSTOMER_SOURCE, "business_weather_history"))
        assertEquals(setOf("HOME", "SESSION", "MORE"), affected)
    }
    @Test fun inventoryChangesRefreshDependentPages() {
        val affected = SyncRefreshPolicy.affected(setOf("inventory_snapshot"))
        assertTrue(affected.containsAll(setOf("HOME", "INVENTORY", "PURCHASE", "SESSION", "MORE")))
    }
    @Test fun unknownAndFinanceChangesFailClosed() {
        for (table in listOf("future_table", "profit_distribution", "store_daily_record", "purchase_order", "partner")) {
            assertEquals(SyncRefreshPolicy.modules, SyncRefreshPolicy.affected(setOf(table)))
        }
        assertEquals(SyncRefreshPolicy.modules, SyncRefreshPolicy.affected(null))
    }
    @Test fun onlyPlanUpsertsCanProceedForRetailOnlyConflict() {
        val allowed = setOf("purchase_plan" to "UPSERT", "purchase_plan_item" to "UPSERT",
            "purchase_plan" to "DELETE", "purchase_order" to "UPSERT", "settlement_transfer" to "UPSERT")
        assertEquals(allowed, AndroidConflictIsolationPolicy.allowedOperations(allowed, emptySet()))
        assertEquals(setOf("purchase_plan" to "UPSERT", "purchase_plan_item" to "UPSERT"),
            AndroidConflictIsolationPolicy.allowedOperations(allowed, setOf("daily_retail_price")))
        assertTrue(AndroidConflictIsolationPolicy.allowedOperations(allowed, setOf("purchase_order")).isEmpty())
        assertTrue(AndroidConflictIsolationPolicy.allowedOperations(allowed, setOf("daily_retail_price", "partner")).isEmpty())
    }
}
