package com.tianxian.fruit.sync

import java.math.BigDecimal

/**
 * Pure reference-only aggregation. The caller supplies authorized, date-scoped
 * snapshots and only mappings the server has verified for that scope.
 * It never writes to local inventory or financial tables.
 */
object SharedInventorySummary {
    data class Item(
        val bookId: String,
        val sourceProductId: String,
        val displayName: String,
        val unit: String,
        val mappedProductId: String?,
        val remaining: BigDecimal,
        val counted: Boolean
    )
    data class Purchase(
        val sourceBookId: String,
        val orderId: String,
        val itemId: String,
        val productId: String,
        val unit: String,
        val quantity: BigDecimal
    )
    data class Key(val productId: String, val unit: String)
    data class Row(val key: Key, val items: List<Item>, val knownRemaining: BigDecimal,
                   val complete: Boolean)

    private fun mappedKey(productId: String, unit: String) = Key("mapped:$productId", unit)

    /** Unknown remaining or purchase coverage is represented by null, not zero. */
    data class DayRow(val key: Key, val inventory: Row?, val knownRemaining: BigDecimal?,
                      val remainingComplete: Boolean, val todayPurchase: BigDecimal?)

    fun aggregate(expectedBooks: Set<String>, items: List<Item>, unavailableBooks: Set<String>): List<Row> {
        require(expectedBooks.isNotEmpty() && expectedBooks.none { it.isBlank() })
        require(unavailableBooks.all { it in expectedBooks })
        require(items.all {
            it.bookId in expectedBooks && it.bookId !in unavailableBooks &&
            it.sourceProductId.isNotBlank() && it.unit.isNotBlank() &&
            (it.mappedProductId == null || it.mappedProductId.isNotBlank()) &&
            it.remaining.signum() >= 0
        })
        val seen = mutableSetOf<Triple<String, String, String>>()
        require(items.all { seen.add(Triple(it.bookId, it.sourceProductId, it.unit)) })
        // Unresolved IDs are scoped to their source book, never name-matched.
        fun key(i: Item) = i.mappedProductId?.let { mappedKey(it, i.unit) }
            ?: Key("source:${i.bookId}:${i.sourceProductId}", i.unit)
        return items.groupBy(::key).map { (k, group) ->
            // Multiple records for one book may be aliases; refuse to add them
            // until source-level identity and aliasing are reconciled.
            require(group.map { it.bookId }.toSet().size == group.size)
            val known = group.filter { it.counted }.fold(BigDecimal.ZERO) { a, i -> a + i.remaining }
            Row(k, group.toList(), known,
                unavailableBooks.isEmpty() && group.map { it.bookId }.toSet() == expectedBooks &&
                    group.all { it.counted })
        }
    }

    fun purchaseTotals(purchases: List<Purchase>): Map<Key, BigDecimal> {
        val unique = linkedMapOf<Triple<String, String, String>, Purchase>()
        purchases.forEach { item ->
            require(item.sourceBookId.isNotBlank() && item.orderId.isNotBlank() &&
                item.itemId.isNotBlank() && item.productId.isNotBlank() &&
                item.unit.isNotBlank() && item.quantity.signum() >= 0)
            val identity = Triple(item.sourceBookId, item.orderId, item.itemId)
            val prior = unique.putIfAbsent(identity, item)
            require(prior == null || (prior.productId == item.productId &&
                prior.unit == item.unit && prior.quantity.compareTo(item.quantity) == 0)) {
                "conflicting purchase copies"
            }
        }
        return unique.values.groupBy { mappedKey(it.productId, it.unit) }
            .mapValues { (_, rows) -> rows.fold(BigDecimal.ZERO) { n, item -> n + item.quantity } }
    }

    /**
     * Combine the existing verified purchase identity with reference-only stock.
     * Purchase.productId is the canonical ID returned by the existing purchase
     * mapping; it is never inferred from a display name. The caller must supply
     * a single authorized day and its purchase coverage status.
     */
    fun dayRows(expectedBooks: Set<String>, items: List<Item>,
                unavailableBooks: Set<String>, purchases: List<Purchase>,
                purchaseCoverageComplete: Boolean): List<DayRow> {
        val stock = aggregate(expectedBooks, items, unavailableBooks).associateBy { it.key }
        val bought = purchaseTotals(purchases)
        return (stock.keys + bought.keys).map { key ->
            val row = stock[key]
            DayRow(
                key = key,
                inventory = row,
                knownRemaining = row?.takeIf { it.items.any(Item::counted) }?.knownRemaining,
                remainingComplete = row?.complete == true,
                todayPurchase = if (purchaseCoverageComplete) {
                    // Unmapped stock is not proof that canonical purchases are absent.
                    if (row != null && row.items.any { it.mappedProductId == null }) null
                    else bought[key] ?: BigDecimal.ZERO
                } else null
            )
        }
    }
}
