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

    @Test fun canonicalPurchaseJoinsMappedStockAndPreservesPurchaseOnlyRows() {
        val p = SharedInventorySummary.Purchase("a", "order", "item", "target", "件", BigDecimal("7"))
        val other = p.copy(itemId = "item-2", productId = "new", quantity = BigDecimal("3"))
        val rows = SharedInventorySummary.dayRows(setOf("a", "b"),
            listOf(item("a", "red", "target"), item("b", "grape", "target")),
            emptySet(), listOf(p, p, other), true).associateBy { it.key.productId }
        assertEquals(2, rows.size)
        val mapped = rows.getValue("mapped:target")
        assertEquals(0, mapped.todayPurchase!!.compareTo(BigDecimal("7")))
        assertEquals(0, mapped.knownRemaining!!.compareTo(BigDecimal("4")))
        assertTrue(mapped.remainingComplete)
        val purchaseOnly = rows.getValue("mapped:new")
        assertEquals(0, purchaseOnly.todayPurchase!!.compareTo(BigDecimal("3")))
        assertNull(purchaseOnly.knownRemaining)
        assertFalse(purchaseOnly.remainingComplete)
    }

    @Test fun unknownCoverageAndUnmappedProductsDoNotBecomeFalseZero() {
        val p = SharedInventorySummary.Purchase("a", "order", "item", "target", "件", BigDecimal("7"))
        val items = listOf(item("a", "unknown", null), item("a", "red", "target", counted = false))
        val rows = SharedInventorySummary.dayRows(setOf("a"), items, emptySet(), listOf(p), false)
        assertTrue(rows.all { it.todayPurchase == null })
        assertNull(rows.single { it.key.productId == "mapped:target" }.knownRemaining)
        val complete = SharedInventorySummary.dayRows(setOf("a"), items, emptySet(), emptyList(), true)
        assertNull(complete.single { it.key.productId.startsWith("source:") }.todayPurchase)
        assertEquals(0, complete.single { it.key.productId == "mapped:target" }.todayPurchase!!.signum())
    }

    @Test fun sameCanonicalProductWithDifferentUnitsRemainsSeparate() {
        val p = SharedInventorySummary.Purchase("a", "order", "item", "target", "斤", BigDecimal("7"))
        val rows = SharedInventorySummary.dayRows(setOf("a"), listOf(item("a", "red", "target")),
            emptySet(), listOf(p), true).associateBy { it.key.unit }
        assertEquals(2, rows.size)
        assertEquals(0, rows.getValue("件").todayPurchase!!.signum())
        assertNull(rows.getValue("斤").knownRemaining)
        assertEquals(0, rows.getValue("斤").todayPurchase!!.compareTo(BigDecimal("7")))
    }
}
