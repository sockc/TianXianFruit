package com.tianxian.fruit.sync

import org.json.JSONObject
import java.math.BigDecimal

/** Quantity-only, freshly read import reference. No local writes. */
internal object SharedInventoryImport {
    enum class Mode { PERSONAL, SHARED, UNVERIFIED }
    fun mode(cloudEligible: Boolean, stale: Boolean, active: Boolean): Mode =
        if (!cloudEligible) Mode.PERSONAL else if (stale) Mode.UNVERIFIED
        else if (active) Mode.SHARED else Mode.PERSONAL

    data class Product(val syncId: String, val unit: String, val remaining: BigDecimal, val complete: Boolean)
    data class Reference(val day: String?, val products: List<Product>, val skipped: Int, val complete: Boolean)

    /** Display-only value: a known subtotal is never described as complete stock. */
    data class DisplayQuantity(val remaining: BigDecimal, val complete: Boolean) {
        fun text(unit: String = ""): String =
            remaining.stripTrailingZeros().toPlainString() + unit + if (complete) "" else "（已知）"
    }

    fun displayQuantities(reference: Reference, localIds: Map<String, Long>): Map<Pair<Long, String>, DisplayQuantity> {
        val ambiguous = localIds.values.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        val result = linkedMapOf<Pair<Long, String>, DisplayQuantity>()
        for (product in reference.products) {
            val id = localIds[product.syncId] ?: continue
            if (id <= 0 || id in ambiguous) continue
            val key = id to product.unit
            require(result.put(key, DisplayQuantity(product.remaining, product.complete)) == null)
        }
        return result
    }


    fun decode(raw: JSONObject, expectedBook: String, expectedDay: String): Reference {
        require(raw.get("schema_version") == 1)
        require(raw.get("book_id") == SharedInventorySnapshot.uuid(expectedBook))
        require(raw.get("purchase_day") == SharedInventorySnapshot.day(expectedDay))
        val date = raw.get("reference_day").let {
            if (it == JSONObject.NULL) null else SharedInventorySnapshot.day(it as String)
        }
        require(date == null || date < expectedDay)
        fun books(key: String): Set<String> {
            val arr = raw.getJSONArray(key)
            val ids = (0 until arr.length()).map { SharedInventorySnapshot.uuid(arr.get(it) as String) }
            require(ids.size == ids.toSet().size)
            return ids.toSet()
        }
        val sources = books("source_books")
        val counted = books("counted_sources")
        require(expectedBook in sources && sources.size > 1 && counted.all { it in sources })
        val skipped = raw.get("skipped_unmapped") as Int
        require(skipped >= 0)
        val array = raw.getJSONArray("products")
        val seen = hashSetOf<Pair<String,String>>()
        val products = (0 until array.length()).map { i ->
            val item = array.getJSONObject(i)
            val id = item.get("mapped_product_id") as String
            val unit = item.get("unit") as String
            require(id.isNotBlank() && id.length <= 80 && unit.isNotBlank() && unit.length <= 40)
            require(seen.add(id to unit))
            val str = item.get("known_remaining") as String
            require(str.length <= 160 && str.matches(Regex("[0-9]+(?:\\.[0-9]+)?")))
            val qty = BigDecimal(str)
            require(qty >= BigDecimal.ZERO && qty <= BigDecimal("1000000000000") * BigDecimal(sources.size))
            val members = item.getJSONArray("counted_books")
            val memberIds = (0 until members.length()).map { SharedInventorySnapshot.uuid(members.get(it) as String) }
            require(memberIds.isNotEmpty() && memberIds.size == memberIds.toSet().size && memberIds.all { it in counted })
            val complete = item.get("complete") as Boolean
            require(complete == (memberIds.toSet() == sources))
            Product(id, unit, qty, complete)
        }
        require(products.isEmpty() || (date != null && (counted - expectedBook).isNotEmpty()))
        val complete = raw.get("complete") as Boolean
        require(!complete || (date != null && counted == sources && skipped == 0 && products.all { it.complete }))
        return Reference(date, products, skipped, complete)
    }
}
