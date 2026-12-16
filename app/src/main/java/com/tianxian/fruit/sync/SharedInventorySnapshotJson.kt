package com.tianxian.fruit.sync

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal

/** Decode only the exact versioned, quantity-only server contract. */
internal object SharedInventorySnapshotJson {
    private fun JSONObject.str(key: String): String = get(key) as String
    private fun JSONObject.optionalStr(key: String): String? =
        if (get(key) == JSONObject.NULL) null else str(key)
    private fun JSONObject.bool(key: String): Boolean = get(key) as Boolean
    private fun JSONObject.longOrNull(key: String): Long? {
        val value = get(key)
        return when (value) {
            JSONObject.NULL -> null
            is Int -> value.toLong()
            is Long -> value
            else -> error("Invalid revision")
        }
    }
    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
    private fun JSONObject.quantity(key: String): BigDecimal {
        val raw = str(key)
        require(raw.length <= 160 && raw.matches(Regex("[0-9]+(?:\\.[0-9]+)?")))
        return BigDecimal(raw)
    }

    fun decode(raw: JSONObject): SharedInventorySnapshot.Snapshot {
        require(raw.get("schema_version") == 1)
        val book = SharedInventorySnapshot.uuid(raw.str("book_id"))
        val day = SharedInventorySnapshot.day(raw.str("day"))
        val sources = raw.getJSONArray("sources").objects().map { source ->
            require(source.str("day") == day)
            val items = source.getJSONArray("items").objects().map { item ->
                require(item.bool("counted"))
                SharedInventorySnapshot.Stock(
                    item.str("source_product_id"), item.optionalStr("mapped_product_id"),
                    item.str("name"), item.str("unit"), item.quantity("remaining")
                )
            }
            SharedInventorySnapshot.Source(source.str("book_id"), source.longOrNull("grant_revision"),
                source.str("status"), items,
                if (source.has("book_name")) source.optionalStr("book_name") else null)
        }
        val purchase = raw.getJSONObject("purchases")
        val coverage = purchase.getJSONObject("source_coverage")
        val result = SharedInventorySnapshot.Snapshot(
            book, day, sources,
            purchase.getJSONArray("lines").objects().map { item ->
                SharedInventorySnapshot.Purchase(
                    item.str("source_book_id"), item.str("order_id"), item.str("item_id"),
                    item.str("source_product_id"), item.optionalStr("mapped_product_id"),
                    item.str("name"), item.str("unit"), item.quantity("quantity")
                )
            },
            coverage.keys().asSequence().associateWith { coverage.bool(it) },
            purchase.bool("complete"), purchase.bool("mapping_complete"),
            raw.bool("inventory_coverage_complete")
        )
        SharedInventorySnapshot.project(book, day, result)
        return result
    }
}
