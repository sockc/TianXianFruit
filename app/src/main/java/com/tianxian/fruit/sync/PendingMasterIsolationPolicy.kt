package com.tianxian.fruit.sync

/** Pure selection for known invalid master references. Only exact item groups,
 * never names or dates alone, identify the held item and its collaboration.
 * Any formal or ambiguous dependency fences its whole day. No financial
 * writes or ordinary pulls are admitted by this policy.
 */
internal object PendingMasterIsolationPolicy {
    val planTables = SharedPurchaseIsolationPolicy.planTables
    data class Row(val table: String,val id: String,val date: String?,val group: String?,
                   val invalidMaster: Boolean,val pendingPlan: Boolean)
    fun select(rows: List<Row>): List<Row> {
        if (rows.isEmpty() || rows.size > 100 ||
            rows.any { it.id.isBlank() || !SharedPurchaseIsolationPolicy.validDate(it.date) ||
                it.table !in SharedPurchaseIsolationPolicy.inspectedTables ||
                (it.invalidMaster && it.group.isNullOrBlank()) } ||
            rows.map { it.table to it.id }.distinct().size != rows.size) return emptyList()
        val held = rows.filter { it.invalidMaster }.mapNotNull { it.group }.toSet()
        if (held.isEmpty()) return emptyList()
        val excludedDates = rows.filter {
            it.table !in planTables || !it.pendingPlan ||
                (it.table != "purchase_plan" && it.group.isNullOrBlank())
        }.mapNotNull { it.date }.toSet()
        val safe = rows.filter { it.table in planTables && it.pendingPlan &&
            it.date !in excludedDates && it.group !in held }
        val table = planTables.firstOrNull { t -> safe.any { it.table == t } } ?: return emptyList()
        return safe.filter { it.table == table }.take(50)
    }
}
