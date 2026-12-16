package com.tianxian.fruit.sync

import java.math.BigDecimal
import org.junit.Test

class SharedInventorySnapshotTest {
    private val a = "00000000-0000-0000-0000-000000000001"
    private val b = "00000000-0000-0000-0000-000000000002"
    private val c = "00000000-0000-0000-0000-000000000003"
    private val day = "2026-12-16"

    private fun stock(id: String, mapped: String? = "red", qty: String = "0", unit: String = "件") =
        SharedInventorySnapshot.Stock(id, mapped, "红提", unit, BigDecimal(qty))
    private fun purchase(book: String = b, product: String = "grape", mapped: String? = "red",
                         qty: String = "3", unit: String = "件", line: String = "line") =
        SharedInventorySnapshot.Purchase(book, "order", line, product, mapped, "葡萄", unit, BigDecimal(qty))
    private fun source(book: String, vararg stock: SharedInventorySnapshot.Stock) =
        SharedInventorySnapshot.Source(book, if (book == a) null else 2L,
            if (stock.isEmpty()) "NO_SAVED_ROWS" else "SAVED_ROWS", stock.toList())
    private fun snapshot(sources: List<SharedInventorySnapshot.Source>, purchases: List<SharedInventorySnapshot.Purchase>,
                         complete: Boolean = true) =
        SharedInventorySnapshot.Snapshot(a, day, sources, purchases,
            sources.associate { it.book to complete }, complete, purchases.all { it.mappedProduct != null }, false)
    private fun rows(value: SharedInventorySnapshot.Snapshot) = SharedInventorySnapshot.project(a, day, value)
    private fun rejected(block: () -> Unit) {
        check(runCatching(block).exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun countedZeroAndMappedSourcesJoin() {
        val r = rows(snapshot(listOf(source(a, stock("red")), source(b, stock("grape", qty = "2.5"))),
            listOf(purchase()))).single()
        check(r.name == "红提")
        check(r.remainingByBook[a] == BigDecimal.ZERO)
        check(r.knownRemaining == BigDecimal("2.5"))
        check(r.knownPurchase == BigDecimal("3"))
        check(!r.remainingComplete && r.purchaseComplete)
    }

    @Test fun purchaseOnlyNeverPretendsToBeZeroStock() {
        val r = rows(snapshot(listOf(source(a), source(b)), listOf(purchase()))).single()
        check(r.knownRemaining == null && r.remainingByBook.values.all { it == null })
        check(r.knownPurchase == BigDecimal("3"))
    }

    @Test fun unresolvedProductsAndUnitsRemainSeparate() {
        val r = rows(snapshot(listOf(source(a, stock("same", null), stock("red", unit = "斤")),
            source(b, stock("same", null))), listOf(purchase(product = "same", mapped = null))))
        check(r.size == 3)
        check(r.count { it.key.mapped == null } == 2)
        check(r.single { it.key.sourceBook == b }.knownPurchase == BigDecimal("3"))
    }

    @Test fun partialPurchaseQuantityIsKnownButNotComplete() {
        val value = snapshot(listOf(source(a, stock("red")), source(b)), listOf(purchase()), false)
        val r = rows(value).single()
        check(r.knownPurchase == BigDecimal("3") && !r.purchaseComplete)
        check(rows(value.copy(purchases = emptyList())).single().knownPurchase == null)
    }

    @Test fun scopeAndRevisionMismatchFailClosed() {
        val value = snapshot(listOf(source(a), source(b)), listOf(purchase()))
        rejected { SharedInventorySnapshot.project(b, day, value) }
        rejected { SharedInventorySnapshot.project(a, "2026-12-15", value) }
        rejected { rows(value.copy(purchases = listOf(purchase(book = c)))) }
        rejected { rows(value.copy(sources = listOf(source(a), source(b).copy(revision = null)))) }
        rejected { rows(value.copy(sources = listOf(source(a), source(a)))) }
        rejected { rows(value.copy(purchaseCoverage = mapOf(a to true))) }
    }

    @Test fun duplicatesAliasesAndConflictingMappingsFailClosed() {
        val value = snapshot(listOf(source(a, stock("red")), source(b, stock("grape"))), listOf(purchase()))
        rejected { rows(value.copy(purchases = listOf(purchase(), purchase()))) }
        rejected { rows(value.copy(purchases = listOf(purchase(mapped = "other")))) }
        rejected { rows(value.copy(sources = listOf(source(a, stock("red"), stock("alias")), source(b)))) }
        rejected { rows(value.copy(purchases = listOf(purchase(product = "alias")))) }
    }
}
