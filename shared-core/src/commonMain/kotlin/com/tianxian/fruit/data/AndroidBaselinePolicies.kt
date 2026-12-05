package com.tianxian.fruit.data

// Shadow copies from Android StabilityPolicies.kt at ade7d1f4.
// Keep exact bodies until parity and integration are separately approved.
internal class InventoryCostTracker {
    var quantity = 0.0
        private set
    var cost = 0.0
        private set
    var complete = true
        private set
    private var lastUnitCost: Double? = null
    val unitCost: Double? get() = when {
        quantity > 0.000001 && cost > 0.000001 -> cost / quantity
        quantity <= 0.000001 -> lastUnitCost
        else -> lastUnitCost
    }

    fun purchase(quantity: Double, cost: Double, costKnown: Boolean) {
        this.quantity += quantity
        this.cost += cost
        if (quantity > 0.000001 && !costKnown) complete = false
        if (this.quantity > 0.000001 && this.cost > 0.000001) {
            lastUnitCost = this.cost / this.quantity
        }
    }

    fun snapshot(remaining: Double) {
        if (remaining <= 0.000001) {
            quantity = 0.0
            cost = 0.0
            lastUnitCost = null
            complete = true
        } else {
            val basis = unitCost
            if (basis == null) complete = false
            quantity = remaining
            cost = remaining * (basis ?: 0.0)
            if (basis != null) lastUnitCost = basis
        }
    }
}

internal object DraftRefreshPolicy {
    fun sameQuantity(a: String?, b: String?): Boolean {
        if (a == b) return true
        val left = a?.toDoubleOrNull() ?: return false
        val right = b?.toDoubleOrNull() ?: return false
        return left.isFinite() && right.isFinite() && kotlin.math.abs(left - right) < 0.000001
    }

    /** Update clean fields only. Retain edited, removed fields so a deletion cannot erase a draft. */
    fun merge(inputs: MutableMap<String, String>, baseline: MutableMap<String, String>, latest: Map<String, String>) {
        inputs.keys.toList().forEach { key ->
            if (key !in latest && sameQuantity(inputs[key], baseline[key])) inputs.remove(key)
        }
        latest.forEach { (key, value) ->
            if (key !in inputs || sameQuantity(inputs[key], baseline[key])) inputs[key] = value
        }
        baseline.clear()
        baseline.putAll(latest)
    }
}

internal object SyncStatusPolicy {
    fun error(globalError: String, tableError: String): String = tableError.ifBlank { globalError }
}

internal object SyncTablePolicy {
    // Forecast snapshots and calculated operating advice are disposable local data.
    // Actual business weather history remains syncable because it is an accounting input.
    val localOnlyTables = setOf("weather_snapshot", "daily_business_score")

    fun isLocalOnly(table: String): Boolean = table in localOnlyTables
}

internal object SyncQueueSql {
    /** Select one current change per row, retaining original parent-before-child ordering. */
    const val LATEST_PENDING = """
        NOT EXISTS (
            SELECT 1 FROM sync_change_log newer
            WHERE newer.uploaded=0 AND newer.table_name=q.table_name
              AND newer.record_sync_id=q.record_sync_id AND newer.id>q.id
        )
    """
    const val ORIGINAL_ORDER = """
        (SELECT MIN(first.id) FROM sync_change_log first
         WHERE first.uploaded=0 AND first.table_name=q.table_name
           AND first.record_sync_id=q.record_sync_id)
    """
}
