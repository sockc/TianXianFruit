package com.tianxian.fruit.sync

internal object SyncRefreshPolicy {
    const val CUSTOMER_SOURCE = "@customer"
    // Names are deliberately independent of Compose. Unknown / accounting data
    // invalidates everything: avoid stale settlement or source-dependent results.
    val modules = setOf("HOME", "INVENTORY", "PURCHASE", "PLAN", "SESSION", "SETTLEMENT", "MORE")
    fun affected(tables: Set<String>?): Set<String> {
        if (tables == null) return modules
        val affected = linkedSetOf<String>()
        for (table in tables) {
            when (table) {
                CUSTOMER_SOURCE -> affected.addAll(setOf("HOME", "SESSION", "SETTLEMENT", "MORE"))
                "business_weather_history" -> affected.addAll(setOf("HOME", "SESSION", "MORE"))
                "daily_retail_price", "product_cost_reference", "inventory_snapshot" ->
                    affected.addAll(setOf("HOME", "INVENTORY", "PURCHASE", "PLAN", "SESSION", "SETTLEMENT", "MORE"))
                else -> return modules
            }
        }
        return affected
    }
}
