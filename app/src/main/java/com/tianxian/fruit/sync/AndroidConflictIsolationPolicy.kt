package com.tianxian.fruit.sync

/** Manual conflicts can span source/plan/financial dependencies. Until atomic
 * dependency isolation is proven, do not allow any ordinary push on this ledger. */
internal object AndroidConflictIsolationPolicy {
    fun allowedOperations(allowed: Set<Pair<String, String>>, manualTables: Set<String>): Set<Pair<String, String>> =
        if (manualTables.isEmpty()) allowed else emptySet()
}
