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
        fun key(i: Item) = Key(
            i.mappedProductId?.let { "mapped:$it" } ?: "source:${i.bookId}:${i.sourceProductId}",
            i.unit
        )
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
        return unique.values.groupBy { Key(it.productId, it.unit) }
            .mapValues { (_, rows) -> rows.fold(BigDecimal.ZERO) { n, item -> n + item.quantity } }
    }
}
