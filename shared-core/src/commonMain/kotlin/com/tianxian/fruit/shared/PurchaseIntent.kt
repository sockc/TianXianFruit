package com.tianxian.fruit.shared

enum class PurchaseAction { CREATE, EDIT, DELETE }
enum class PurchaseRoute { LOCAL_QUEUE, ONLINE_PROTECTED, NEEDS_EVIDENCE, INVALID }

data class PurchaseLineValue(
    val fruitId: Long, val fruitSyncId: String, val fruitName: String,
    val unit: String, val quantity: Double, val totalCost: Double, val unitWeightJin: Double
) {
    // Match AppDatabase add/update: total is the input, not rounded unit price.
    val unitPrice: Double get() = if (quantity > 0) totalCost / quantity else 0.0
}

data class PurchaseOrderValue(
    val orderSyncId: String, val date: String, val buyerId: Long,
    val buyerSyncId: String, val buyerName: String, val lines: List<PurchaseLineValue>, val remark: String
) {
    val totalCost: Double get() = lines.sumOf { it.totalCost }
}

/** Evidence is a snapshot from a trusted adapter; absence is not proof of safety. */
data class PurchaseDateEvidence(
    val date: String,
    val complete: Boolean,
    val savedProfit: Boolean,
    val savedSettlement: Boolean,
    val actualTransfer: Boolean,
    val cutoffCoverage: Boolean,
    val otherLinkedFinance: Boolean
) {
    val protected: Boolean get() = savedProfit || savedSettlement || actualTransfer || cutoffCoverage || otherLinkedFinance
}

data class PurchaseIntent(
    val account: String, val bookId: String, val operationId: String,
    val action: PurchaseAction, val orderSyncId: String,
    val previous: PurchaseOrderValue?, val next: PurchaseOrderValue?,
    val expectedVersion: Long?
)

/**
 * Isolated candidate for ordinary purchase only. No network or database writes.
 * Plan, inventory/cost linkage, historical finance and uncertain evidence stay
 * on existing protected transactions. Current authorization still required.
 */
object PurchaseIntentPolicy {
    private fun dateValid(date: String): Boolean {
        if (!date.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))) return false
        val y = date.substring(0, 4).toInt()
        val m = date.substring(5, 7).toInt()
        val d = date.substring(8, 10).toInt()
        val leap = y % 4 == 0 && (y % 100 != 0 || y % 400 == 0)
        val max = when (m) {
            2 -> if (leap) 29 else 28
            4, 6, 9, 11 -> 30
            1, 3, 5, 7, 8, 10, 12 -> 31
            else -> 0
        }
        return y > 0 && d in 1..max
    }

    fun validOrder(order: PurchaseOrderValue): Boolean =
        order.orderSyncId.isNotBlank() && dateValid(order.date) &&
            order.buyerId > 0 && order.buyerSyncId.isNotBlank() && order.buyerName.isNotBlank() &&
            order.lines.isNotEmpty() && order.totalCost.isFinite() &&
            order.lines.all {
                it.fruitId > 0 && it.fruitSyncId.isNotBlank() && it.fruitName.isNotBlank() &&
                    it.unit.isNotBlank() && it.quantity.isFinite() && it.quantity > 0 &&
                    it.totalCost.isFinite() && it.totalCost >= 0 &&
                    it.unitWeightJin.isFinite() && it.unitWeightJin >= 0 && it.unitPrice.isFinite()
            }

    fun route(intent: PurchaseIntent, evidence: List<PurchaseDateEvidence>,
              authorizedLocal: Boolean, dependenciesVerified: Boolean,
              planOrInventoryLinked: Boolean): PurchaseRoute {
        if (!authorizedLocal || intent.account.isBlank() || intent.bookId.isBlank() ||
            intent.operationId.isBlank() || intent.orderSyncId.isBlank()) return PurchaseRoute.INVALID
        val old = intent.previous
        val new = intent.next
        val shape = when (intent.action) {
            PurchaseAction.CREATE -> old == null && new != null && intent.expectedVersion == null
            PurchaseAction.EDIT -> old != null && new != null && (intent.expectedVersion ?: 0) > 0
            PurchaseAction.DELETE -> old != null && new == null && (intent.expectedVersion ?: 0) > 0
        }
        if (!shape || listOfNotNull(old, new).any { it.orderSyncId != intent.orderSyncId || !dateValid(it.date) } ||
            (new != null && !validOrder(new))) return PurchaseRoute.INVALID
        val dates = listOfNotNull(old?.date, new?.date).toSet()
        val related = evidence.filter { it.date in dates }
        if (planOrInventoryLinked || related.any { it.protected }) return PurchaseRoute.ONLINE_PROTECTED
        if (!dependenciesVerified || dates.any { date ->
            val rows = related.filter { it.date == date }
            rows.size != 1 || !rows.single().complete
        }) return PurchaseRoute.NEEDS_EVIDENCE
        return PurchaseRoute.LOCAL_QUEUE
    }
}
