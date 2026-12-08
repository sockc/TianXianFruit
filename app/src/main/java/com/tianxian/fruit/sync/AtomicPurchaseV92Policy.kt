package com.tianxian.fruit.sync

import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

/** Conservative client mirror of the deployed V92 group_shape.
 * This does not grant authority: the server revalidates identity, finance and permissions.
 * Never coerce IDs from floating point or infer membership from dates/amounts.
 */
internal object AtomicPurchaseV92Policy {
    const val maxItems = 30
    const val maxDispatches = 8
    const val maxOldRejectedRetries = 4
    /** Unknown outcomes precede known rejections. Old rejected requests are
     * rotated durably by the caller so they cannot consume every fresh slot. */
    fun retryIds(unknown: List<String>, rejected: List<String>, budget: Int): List<String> {
        val remaining = budget.coerceIn(0,maxDispatches)
        val first = unknown.distinct().take(remaining)
        return first + rejected.distinct().filterNot { it in first }
            .take(minOf(maxOldRejectedRetries,remaining-first.size))
    }
    val tables = setOf("purchase_order", "purchase_item", "purchase_activity")
    data class Key(val table: String, val syncId: String, val version: Long)
    data class Row(val key: Key, val operation: String, val payload: Map<String, Any?>)
    data class Receipt(val key: Key, val status: String)
    fun integer(raw: Any?): Long? = when (raw) {
        is Long -> raw
        is Int -> raw.toLong()
        else -> null
    }
    private fun positiveId(raw: Any?): Long? = integer(raw)?.takeIf { it > 0 }
    private fun uuid(raw: String): Boolean = runCatching {
        UUID.fromString(raw).toString() == raw
    }.getOrDefault(false)
    private fun decimal(raw: Any?, positive: Boolean = false): BigDecimal? {
        if (raw !is Number && raw !is String) return null
        val value = raw.toString().toBigDecimalOrNull() ?: return null
        return value.takeIf { it.signum() >= 0 &&
            (!positive || it.signum() > 0) && it <= BigDecimal("1000000") }
    }
    fun validGroup(rows: List<Row>, username: String): Boolean {
        if (username.isBlank() || rows.size !in 3..(maxItems + 2) ||
            rows.first().key.table != "purchase_order" ||
            rows.last().key.table != "purchase_activity" ||
            rows.map { it.key.syncId }.toSet().size != rows.size) return false
        if (rows.any { (key, op, p) ->
                key.table !in tables || op != "UPSERT" || key.version != 1L ||
                !uuid(key.syncId) || p["sync_id"] != key.syncId ||
                integer(p["row_version"]) != 1L || integer(p["deleted"]) != 0L ||
                positiveId(p["id"]) == null
            }) return false
        val order = rows.first()
        val activity = rows.last()
        val lines = rows.drop(1).dropLast(1)
        if (lines.any { it.key.table != "purchase_item" }) return false
        val op = order.payload
        val ap = activity.payload
        val parent = positiveId(op["id"]) ?: return false
        val day = op["date"] as? String ?: return false
        if (!runCatching { LocalDate.parse(day).toString() == day && day.length == 10 }.getOrDefault(false) ||
            positiveId(op["buyer_id"]) == null || integer(op["store_id"]) != 0L ||
            ap["order_sync_id"] != order.key.syncId ||
            ap["purchase_type"] != "TEMPORARY" || ap["recorder_username"] != username ||
            lines.map { positiveId(it.payload["id"]) }.toSet().size != lines.size) return false
        var total = BigDecimal.ZERO
        for (line in lines) {
            val p = line.payload
            if (positiveId(p["order_id"]) != parent || positiveId(p["fruit_id"]) == null ||
                (p["unit"] as? String).isNullOrBlank() ||
                decimal(p["quantity"], true) == null || decimal(p["unit_price"]) == null ||
                decimal(p["unit_weight_jin"]) == null) return false
            total += decimal(p["total_cost"]) ?: return false
        }
        val expected = decimal(op["total_cost"]) ?: return false
        return (total - expected).abs() <= BigDecimal("0.00001")
    }
    /** A partial, duplicate, extra, wrong-version or unknown receipt acknowledges nothing.
     * Cursor from push is not a pull cursor and must never be advanced here.
     */
    fun exactReceipt(expected: List<Key>, received: List<Receipt>, conflictCount: Int): Boolean {
        if (conflictCount != 0 || expected.size !in 3..(maxItems + 2) ||
            expected.toSet().size != expected.size || received.size != expected.size) return false
        return received.map { it.key }.toSet() == expected.toSet() &&
            received.all { it.status == "accepted" || it.status == "already_applied" } &&
            received.map { it.status }.toSet().size == 1
    }
}
