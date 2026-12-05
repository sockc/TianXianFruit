package com.tianxian.fruit.sync

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode

/** Readback proof for original first-generation rows, not their later state. */
internal class V69DailyEvidence private constructor(val request: V69DailyRequest, private val expected: JSONObject) {
    data class Receipt(val cursor: Long, val keys: Set<Pair<String, String>>)
    private fun rows(key: String) = objects(expected.getJSONArray(key), 200)
    fun encode(): String {
        val payload = JSONObject().put("server", request.scope.server).put("body", request.body)
            .put("expected", expected).toString()
        return JSONObject().put("payload", payload).put("checksum", V69DailyRequest.hash(payload)).toString()
    }
    fun matches(fresh: V69ReadOnlyPolicy.Readout): Boolean {
        val daily = fresh.daily ?: return false
        return fresh.source.book == request.scope.book && fresh.date == request.date &&
            fresh.source.digest == request.digest && daily.sourceHash == request.sourceHash &&
            daily.cursor == request.cursor && canonical(projection(fresh)) == canonical(expected)
    }

    fun receipt(value: JSONObject): Receipt {
        check(value.getString("status") in setOf("committed","already_committed") &&
            value.getString("feature") == "daily_v69" && value.getString("book_id") == request.scope.book &&
            value.getString("date") == request.date && value.getString("operation_id") == request.operationId &&
            value.getString("request_hash") == request.requestHash) { "原回执指纹或作用域不一致" }
        val cursor = exactLong(value.get("sync_cursor"))
        check(cursor > request.cursor) { "原回执游标未推进" }
        val counts = mapOf("daily_cash_settlement" to 1, "profit_distribution" to rows("shares").size,
            "settlement_partner" to rows("rows").size, "settlement_transfer" to rows("transfers").size).filterValues { it > 0 }
        val changes = objects(value.getJSONArray("changes"), 601)
        val keys = changes.map {
            val table = it.getString("table_name"); val sid = it.getString("sync_id")
            check(table in counts && V69ReadOnlyPolicy.validBook(sid) && exactLong(it.get("row_version")) == 1L &&
                it.getString("operation") == "UPSERT") { "原回执存在非首次生成记录" }
            table to sid
        }
        check(keys.toSet().size == keys.size && keys.groupingBy { it.first }.eachCount() == counts) { "原回执财务记录不完整" }
        return Receipt(cursor, keys.toSet())
    }

    fun verifyReadback(receipt: Receipt, events: Map<Pair<String,String>, JSONObject>) {
        check(events.keys == receipt.keys) { "原回执记录未完整回读" }
        val payloads = events.map { (key, event) ->
            check(event.getString("table_name") == key.first && event.getString("sync_id") == key.second &&
                exactLong(event.get("row_version")) == 1L && event.getString("operation") == "UPSERT" &&
                exactLong(event.get("cursor")) in (request.cursor + 1)..receipt.cursor) { "回读事件身份或版本不一致" }
            val p = event.getJSONObject("payload")
            check(p.getString("date") == request.date && id(p.get("id")).isNotBlank()) { "回读营业日期不一致" }
            key.first to p
        }.groupBy({it.first},{it.second})
        check(events.values.maxOf { exactLong(it.get("cursor")) } == receipt.cursor) { "原回执最后游标缺失" }
        val parent = payloads.getValue("daily_cash_settlement").single()
        val parentId = id(parent.get("id"))
        for ((key, field) in mapOf("revenue" to "revenue","purchase" to "purchase_cost","expense" to "expense","profit" to "profit"))
            moneyEquals(parent.get(field), expected.getString(key))
        check(exactLong(parent.get("status")) == 0L && decimal(parent.get("confirmed_at")).signum() == 0)
        fun unique(table: String, logical: (JSONObject)->String): Map<String,JSONObject> {
            val list = payloads[table].orEmpty()
            val out = list.associateBy(logical)
            check(out.size == list.size && list.map { id(it.get("id")) }.toSet().size == list.size) { "原财务身份重复" }
            return out
        }
        val actualRows = unique("settlement_partner") { id(it.get("partner_id")) }
        val expectedRows = rows("rows").associateBy { it.getString("partner_id") }
        check(actualRows.keys == expectedRows.keys)
        for ((pid, row) in expectedRows) {
            val a = actualRows.getValue(pid)
            check(id(a.get("settlement_id")) == parentId && a.getString("partner_name") == row.getString("partner_name"))
            for (field in moneyFields) moneyEquals(a.get(field), row.getString(field))
        }
        val actualShares = unique("profit_distribution") { id(it.get("partner_id")) }
        val expectedShares = rows("shares").associateBy { it.getString("partner_id") }
        check(actualShares.keys == expectedShares.keys)
        for ((pid, share) in expectedShares) {
            val a = actualShares.getValue(pid)
            check(a.getString("role") == "CUSTOM_PERCENT" &&
                decimal(a.get("ratio")).compareTo(BigDecimal(share.getString("percent")).movePointLeft(2)) == 0)
            moneyEquals(a.get("allocated_profit"), share.getString("profit_share"))
            moneyEquals(a.get("source_profit"), expected.getString("profit"))
            expectedRows[pid]?.let { check(a.getString("partner_name") == it.getString("partner_name")) }
        }
        val actualTransfers = unique("settlement_transfer") { id(it.get("from_partner_id")) + "|" + id(it.get("to_partner_id")) }
        val expectedTransfers = rows("transfers").associateBy { it.getString("from_partner_id") + "|" + it.getString("to_partner_id") }
        check(actualTransfers.keys == expectedTransfers.keys)
        for ((key, t) in expectedTransfers) {
            val a = actualTransfers.getValue(key)
            check(id(a.get("settlement_id")) == parentId && a.getString("settlement_kind") == "DAILY" &&
                decimal(a.get("settled_amount")).signum() == 0)
            moneyEquals(a.get("amount"), t.getString("amount"))
        }
    }

    companion object {
        private val moneyFields = listOf("purchase_paid","expense_paid","revenue_received","profit_share","should_keep","balance")
        fun exactLong(raw: Any): Long = when(raw) {
            is Int -> raw.toLong()
            is Long -> raw
            else -> error("整数身份或游标无效")
        }
        private fun id(raw: Any): String {
            val value = if (raw is String) raw else exactLong(raw).toString()
            check(V69ReadOnlyPolicy.validId(value)) { "精确身份无效" }
            return value
        }
        private fun decimal(raw: Any): BigDecimal {
            check(raw is Number || raw is String)
            return raw.toString().toBigDecimal()
        }
        private fun moneyEquals(raw: Any, expected: String) {
            check(decimal(raw).setScale(2,RoundingMode.HALF_EVEN).compareTo(BigDecimal(expected)) == 0) { "原财务金额与确认预览不一致" }
        }
        private fun objects(a: JSONArray, max: Int): List<JSONObject> {
            check(a.length() <= max)
            return (0 until a.length()).map { a.getJSONObject(it) }
        }
        // JSON object key order is irrelevant on decode. All expected fields
        // are strings or arrays/objects; this canonicalization is local only.
        private fun canonical(v: Any): String = when(v) {
            is JSONObject -> v.keys().asSequence().sorted().joinToString(",", "{", "}") { V69DailyRequest.quote(it)+":"+canonical(v.get(it)) }
            is JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { canonical(v.get(it)) }
            is String -> V69DailyRequest.quote(v)
            else -> error("原预览字段损坏")
        }
        private fun projection(r: V69ReadOnlyPolicy.Readout): JSONObject {
            val d = r.daily ?: error("请先在线预览")
            check(d.valid(r.source,r.date))
            val rows = JSONArray()
            d.rows.sortedBy { it.id.toLong() }.forEach { row ->
                rows.put(JSONObject().put("partner_id",row.id).put("partner_name",row.name)
                    .put("purchase_paid",row.purchase).put("expense_paid",row.expense).put("revenue_received",row.received)
                    .put("profit_share",row.profit).put("should_keep",row.keep).put("balance",row.balance))
            }
            val shares = JSONArray()
            r.source.group(r.date).ratios.sortedBy { it.id.toLong() }.forEach { p ->
                shares.put(JSONObject().put("partner_id",p.id).put("percent",p.percent)
                    .put("profit_share",d.rows.firstOrNull { it.id == p.id }?.profit ?: "0.00"))
            }
            val transfers = JSONArray()
            d.transfers.sortedWith(compareBy({it.from.toLong()},{it.to.toLong()})).forEach {
                transfers.put(JSONObject().put("from_partner_id",it.from).put("to_partner_id",it.to).put("amount",it.amount))
            }
            return JSONObject().put("center",d.center).put("revenue",d.revenue).put("purchase",d.purchase)
                .put("expense",d.expense).put("profit",d.profit).put("inventory_delta",d.inventoryDelta)
                .put("rows",rows).put("shares",shares).put("transfers",transfers)
        }
        fun create(scope: V69DailyRequest.Scope, r: V69ReadOnlyPolicy.Readout): V69DailyEvidence {
            val daily = r.daily ?: error("请先在线预览")
            check(scope.book == r.source.book)
            return V69DailyEvidence(V69DailyRequest.create(scope,r.date,daily.cursor,r.source.digest,daily.sourceHash),projection(r))
        }
        fun decode(raw: String, scope: V69DailyRequest.Scope): V69DailyEvidence {
            val wrapper = JSONObject(raw)
            val payload = wrapper.getString("payload")
            check(wrapper.getString("checksum") == V69DailyRequest.hash(payload)) { "本机原请求校验失败" }
            val saved = JSONObject(payload)
            val body = saved.getString("body")
            val b = JSONObject(body)
            check(saved.getString("server") == scope.server && b.getString("account") == scope.account &&
                b.getString("book_id") == scope.book && b.getString("device_id") == scope.device)
            val r = V69DailyRequest(scope,b.getString("operation_id"),b.getString("date"),
                exactLong(b.get("expected_cursor")),b.getString("expected_schedule_digest"),b.getString("expected_source_hash"))
            check(r.valid() && r.body == body) { "原请求不匹配" }
            val expected = saved.getJSONObject("expected")
            canonical(expected)
            return V69DailyEvidence(r,expected).also { check(it.encode() == raw) { "原请求存储格式变化" } }
        }
    }
}
