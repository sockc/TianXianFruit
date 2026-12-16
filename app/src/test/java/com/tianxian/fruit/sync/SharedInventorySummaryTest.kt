package com.tianxian.fruit.sync

import java.math.BigDecimal
import org.junit.Assert.*
import org.junit.Test

class SharedInventorySummaryTest {
    private fun item(book: String, product: String, target: String?, unit: String = "件",
                     qty: String = "2", counted: Boolean = true) =
        SharedInventorySummary.Item(book, product, product, unit, target, BigDecimal(qty), counted)

    @Test fun mappedStockAddsAndMissingBookIsIncomplete() {
        val rows = SharedInventorySummary.aggregate(setOf("a", "b", "c"),
            listOf(item("a", "red", "target"), item("b", "grape", "target", qty = "3")),
            setOf("c"))
        assertEquals(1, rows.size)
        assertEquals(0, rows.single().knownRemaining.compareTo(BigDecimal("5")))
        assertFalse(rows.single().complete)
    }

    @Test fun unknownProductsAndDifferentUnitsAreNotMerged() {
        val rows = SharedInventorySummary.aggregate(setOf("a", "b"),
            listOf(item("a", "same", null), item("b", "same", null),
                   item("a", "red", "target", "斤"), item("b", "red", "target", "件")), emptySet())
        assertEquals(4, rows.size)
    }

    @Test fun uncountedIsNotZeroAndAliasesCannotDoubleCount() {
        val row = SharedInventorySummary.aggregate(setOf("a", "b"),
            listOf(item("a", "x", "p"), item("b", "y", "p", qty = "99", counted = false)),
            emptySet()).single()
        assertEquals(0, row.knownRemaining.compareTo(BigDecimal("2")))
        assertFalse(row.complete)
        assertThrows(IllegalArgumentException::class.java) {
            SharedInventorySummary.aggregate(setOf("a"),
                listOf(item("a", "x", "p"), item("a", "y", "p")), emptySet())
        }
    }

    @Test fun purchaseCopiesAreDeduplicatedAndConflictsRejected() {
        val p = SharedInventorySummary.Purchase("book", "order", "item", "p", "件", BigDecimal("10"))
        val totals = SharedInventorySummary.purchaseTotals(listOf(p, p))
        assertEquals(0, totals.values.single().compareTo(BigDecimal("10")))
        val scaled = p.copy(quantity = BigDecimal("10.00"))
        assertEquals(0, SharedInventorySummary.purchaseTotals(listOf(p, scaled)).values.single().compareTo(BigDecimal("10")))
        val secondLine = p.copy(itemId = "item-2", quantity = BigDecimal("3"))
        assertEquals(0, SharedInventorySummary.purchaseTotals(listOf(p, secondLine)).values.single().compareTo(BigDecimal("13")))
        val otherBook = p.copy(sourceBookId = "other", quantity = BigDecimal("4"))
        assertEquals(0, SharedInventorySummary.purchaseTotals(listOf(p, otherBook)).values.single().compareTo(BigDecimal("14")))
        assertThrows(IllegalArgumentException::class.java) {
            SharedInventorySummary.purchaseTotals(listOf(p, p.copy(quantity = BigDecimal("11"))))
        }
    }
}
