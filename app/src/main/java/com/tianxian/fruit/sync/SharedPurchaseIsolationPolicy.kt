package com.tianxian.fruit.sync

/** Only independent, uncompleted plan writes may pass a shared-purchase
 * collision. Formal purchase, stock, business and financial writes never
 * enter this lane. Unknown identities/dates fail closed. */
internal object SharedPurchaseIsolationPolicy {
    val planTables = listOf("purchase_plan", "purchase_plan_item", "purchase_collaboration")
    val formalTables = setOf("purchase_order", "purchase_item", "purchase_activity")
    val inspectedTables = planTables.toSet() + formalTables
    val masterTables = setOf("fruit", "partner", "store")
    const val maxIsolationBatches = 8

    fun canIsolate(status: Int, table: String, detail: String): Boolean =
        SharedPurchaseCollisionPolicy.canRecoverReset(status,table,detail)

    data class Row(val table: String, val id: String, val date: String?, val pendingPlan: Boolean)
    fun validDate(date: String?): Boolean = date != null && runCatching {
        java.time.LocalDate.parse(date).toString() == date
    }.getOrDefault(false)

    fun select(rows: List<Row>, heldDates: Set<String>, mastersPending: Boolean,
               manualConflict: Boolean): List<Row> {
        if (mastersPending || manualConflict || heldDates.isEmpty() ||
            heldDates.any { !validDate(it) } || rows.size > 100 ||
            rows.any { !validDate(it.date) || it.table !in inspectedTables || it.id.isBlank() } ||
            rows.map { it.table to it.id }.distinct().size != rows.size) return emptyList()
        val excluded = heldDates + rows.filter { it.table in formalTables || !it.pendingPlan }
            .mapNotNull { it.date }
        val safe = rows.filter { it.table in planTables && it.pendingPlan && it.date !in excluded }
        val first = planTables.firstOrNull { table -> safe.any { it.table == table } } ?: return emptyList()
        return safe.filter { it.table == first }.take(50)
    }
}

/** Resume exact pages and orders without treating an interrupted scan as
 * completed. String ordering is deterministic, not a financial identity. */
internal object SharedImportScanPolicy {
    const val maxScopes = 6
    const val maxAttempts = 8
    fun transientStatus(status: Int): Boolean = status in 500..599 || status in setOf(408, 429)
    fun remaining(ids: List<String>, after: String?): List<String> =
        ids.distinct().sorted().filter { after == null || it > after }
    fun maySkipScope(status: Int): Boolean = status == 403 || status == 410
    fun mustReadBack(status: Int, detail: String): Boolean =
        status == 409 && detail == "本账本云端已有新记录，请先同步后再入账"
}

/** A lost response must cause a normal ledger readback, but repeated stale
 * responses must not create an unbounded self-triggering sync loop. */
internal class SharedImportReadbackLimiter(private val cooldownMs: Long = 30_000L) {
    private val last = linkedMapOf<String, Long>()
    @Synchronized fun allow(book: String, now: Long): Boolean {
        val previous = last[book]
        if (previous != null && now >= previous && now - previous < cooldownMs) return false
        last.remove(book)
        last[book] = now
        if (last.size > 64) last.remove(last.keys.first())
        return true
    }
    @Synchronized fun clear() = last.clear()
}

/** Bound repeated empty discovery on an unchanged, authenticated ledger.
 * Remote changes may precede a local cursor change, so expire promptly even
 * when the cursor is unchanged. Does not skip source seals or persist state. */
internal class SharedImportQuietSweepPolicy(private val cooldownMs: Long = 30_000L) {
    private data class Quiet(val cursor: Long, val at: Long)
    private val recent = linkedMapOf<String, Quiet>()
    @Synchronized fun shouldDefer(scope: String, cursor: Long, now: Long): Boolean {
        val old = recent[scope] ?: return false
        if (old.cursor != cursor || now < old.at || now - old.at >= cooldownMs) {
            recent.remove(scope)
            return false
        }
        return true
    }
    @Synchronized fun markQuiet(scope: String, cursor: Long, now: Long) {
        recent.remove(scope)
        recent[scope] = Quiet(cursor, now)
        if (recent.size > 32) recent.remove(recent.keys.first())
    }
}

/** A process-local optimization, never a financial checkpoint. Only a complete
 * quiet single-page sweep can establish a baseline. Changes are compared by
 * exact source identity. Full discovery is forced at least every five minutes
 * when ordinary sync continues, even if no hint changes. */
internal class SharedImportDeltaPolicy(private val fullIntervalMs: Long = 300_000L) {
    private data class Baseline(val revisions: Map<String, String>, val fullAt: Long)
    private val recent = linkedMapOf<String, Baseline>()
    @Synchronized fun changedSources(scope: String, current: Map<String, String>, now: Long): Set<String>? {
        val baseline = recent[scope] ?: return null
        if (now < baseline.fullAt || now - baseline.fullAt >= fullIntervalMs) {
            recent.remove(scope)
            return null
        }
        return current.filter { (source, revision) -> baseline.revisions[source] != revision }.keys.toSet()
    }
    @Synchronized fun completeQuiet(scope: String, current: Map<String, String>, now: Long, full: Boolean) {
        val fullAt = if (full) now else recent[scope]?.fullAt ?: return
        recent.remove(scope)
        recent[scope] = Baseline(current.toMap(), fullAt)
        if (recent.size > 32) recent.remove(recent.keys.first())
    }
    @Synchronized fun forget(scope: String) { recent.remove(scope) }
}
