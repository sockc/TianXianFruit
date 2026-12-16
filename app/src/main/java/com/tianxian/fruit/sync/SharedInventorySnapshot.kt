package com.tianxian.fruit.sync

import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

/** Read-only data model for the version 1 shared inventory snapshot. */
internal object SharedInventorySnapshot {
    data class Stock(
        val sourceProduct: String, val mappedProduct: String?, val name: String,
        val unit: String, val remaining: BigDecimal
    )
    data class Source(
        val book: String, val revision: Long?, val status: String, val stock: List<Stock>,
        val bookName: String? = null
    )
    data class Purchase(
        val book: String, val order: String, val line: String,
        val sourceProduct: String, val mappedProduct: String?, val name: String,
        val unit: String, val quantity: BigDecimal
    )
    data class Snapshot(
        val book: String, val day: String, val sources: List<Source>,
        val purchases: List<Purchase>, val purchaseCoverage: Map<String, Boolean>,
        val purchaseComplete: Boolean, val mappingComplete: Boolean,
        val inventoryComplete: Boolean
    )
    data class Key(val mapped: String?, val sourceBook: String?, val sourceProduct: String?, val unit: String)
    data class Row(
        val key: Key, val name: String, val remainingByBook: Map<String, BigDecimal?>,
        val knownRemaining: BigDecimal?, val remainingComplete: Boolean,
        val knownPurchase: BigDecimal?, val purchaseComplete: Boolean
    )

    fun uuid(value: String): String = UUID.fromString(value).toString().also { require(it == value) }
    fun day(value: String): String = LocalDate.parse(value).toString().also { require(it == value) }
    private fun id(value: String) = value.isNotBlank() && value.length <= 80
    private fun validQty(value: BigDecimal) =
        value.signum() >= 0 && value <= BigDecimal("1000000000000") && value.scale() <= 128
    private fun key(book: String, product: String, mapped: String?, unit: String): Key =
        if (mapped == null) Key(null, book, product, unit) else Key(mapped, null, null, unit)

    fun project(expectedBook: String, expectedDay: String, value: Snapshot): List<Row> {
        require(uuid(expectedBook) == value.book && day(expectedDay) == value.day)
        val sources = value.sources.associateBy { uuid(it.book) }
        require(sources.size == value.sources.size && expectedBook in sources)
        require(value.purchaseCoverage.keys == sources.keys)
        require(value.purchaseComplete == value.purchaseCoverage.values.all { it })
        require(value.mappingComplete == value.purchases.all { it.mappedProduct != null })
        val stock = linkedMapOf<Key, MutableMap<String, Stock>>()
        val bought = linkedMapOf<Key, MutableList<Purchase>>()
        val identityMappings = mutableMapOf<Triple<String, String, String>, String?>()
        fun checkIdentity(book: String, product: String, mapped: String?, unit: String, name: String) {
            require(book in sources && id(product) && (mapped == null || id(mapped)))
            require(unit.isNotBlank() && unit.length <= 40 && name.isNotBlank() && name.length <= 160)
            require(name != "总价")
            val identity = Triple(book, product, unit)
            if (identityMappings.containsKey(identity)) require(identityMappings[identity] == mapped)
            else identityMappings[identity] = mapped
        }
        sources.values.forEach { source ->
            require(if (source.book == expectedBook) source.revision == null else (source.revision ?: 0L) > 0)
            require(source.bookName == null || (source.bookName.isNotBlank() && source.bookName.length <= 160))
            require(source.status in setOf("SAVED_ROWS", "NO_SAVED_ROWS", "UNAVAILABLE"))
            require((source.status == "SAVED_ROWS") == source.stock.isNotEmpty())
            source.stock.forEach { item ->
                checkIdentity(source.book, item.sourceProduct, item.mappedProduct, item.unit, item.name)
                require(validQty(item.remaining))
                val members = stock.getOrPut(key(source.book, item.sourceProduct, item.mappedProduct, item.unit)) { linkedMapOf() }
                require(members.put(source.book, item) == null)
            }
        }
        val unique = hashSetOf<Triple<String, String, String>>()
        value.purchases.forEach { item ->
            checkIdentity(item.book, item.sourceProduct, item.mappedProduct, item.unit, item.name)
            require(id(item.order) && id(item.line) && validQty(item.quantity) && item.quantity.signum() > 0)
            require(unique.add(Triple(item.book, item.order, item.line)))
            bought.getOrPut(key(item.book, item.sourceProduct, item.mappedProduct, item.unit)) { mutableListOf() }.add(item)
        }
        // A malformed payload must not map distinct source identities to the same
        // canonical product inside one source ledger.
        val mappedIdentities = identityMappings.entries.filter { it.value != null }
            .groupBy { Triple(it.key.first, it.value, it.key.third) }
        require(mappedIdentities.values.all { it.size == 1 })
        return (stock.keys + bought.keys).map { key ->
            val members = stock[key].orEmpty()
            val orders = bought[key].orEmpty()
            val remaining = sources.keys.associateWith { members[it]?.remaining }
            val knownRemaining = members.values.takeIf { it.isNotEmpty() }
                ?.fold(BigDecimal.ZERO) { sum, item -> sum + item.remaining }
            val knownPurchase = if (orders.isNotEmpty()) orders.fold(BigDecimal.ZERO) { sum, item -> sum + item.quantity }
                else if (value.purchaseComplete && value.mappingComplete && key.mapped != null) BigDecimal.ZERO else null
            Row(key, members[expectedBook]?.name ?: orders.firstOrNull { it.book == expectedBook }?.name
                ?: members.values.firstOrNull()?.name ?: orders.first().name,
                remaining, knownRemaining,
                value.inventoryComplete && remaining.values.none { it == null },
                knownPurchase, value.purchaseComplete && value.mappingComplete && key.mapped != null)
        }.sortedWith(compareBy<Row> { it.name }.thenBy { it.key.unit }
            .thenBy { it.key.mapped ?: it.key.sourceBook + ":" + it.key.sourceProduct })
    }
}
