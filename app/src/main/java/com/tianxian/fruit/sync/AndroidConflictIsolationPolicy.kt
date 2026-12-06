package com.tianxian.fruit.sync

/** The only RC2 exception is plan-only UPSERTs when retail snapshots alone are
 * awaiting confirmation. Never skip a source/finance conflict or send DELETEs.
 * Pull cursor and bulk-delete confirmation remain on their original path. */
internal object AndroidConflictIsolationPolicy {
    fun allowedOperations(allowed: Set<Pair<String, String>>, manualTables: Set<String>): Set<Pair<String, String>> {
        if (manualTables.isEmpty()) return allowed
        if (manualTables != setOf("daily_retail_price")) return emptySet()
        return allowed.filterTo(linkedSetOf()) { (table, op) ->
            op == "UPSERT" && table in setOf("purchase_plan", "purchase_plan_item")
        }
    }
}
