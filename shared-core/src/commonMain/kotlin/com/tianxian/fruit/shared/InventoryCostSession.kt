package com.tianxian.fruit.shared

import com.tianxian.fruit.data.InventoryCostTracker

/** Platform-neutral, in-memory adapter; does not write a ledger or calculate settlements. */
class InventoryCostSession {
    private val tracker = InventoryCostTracker()
    val quantity: Double get() = tracker.quantity
    val cost: Double get() = tracker.cost
    val complete: Boolean get() = tracker.complete
    val unitCost: Double? get() = tracker.unitCost
    fun purchase(quantity: Double, cost: Double, costKnown: Boolean) =
        tracker.purchase(quantity, cost, costKnown)
    fun snapshot(remaining: Double) = tracker.snapshot(remaining)
}
