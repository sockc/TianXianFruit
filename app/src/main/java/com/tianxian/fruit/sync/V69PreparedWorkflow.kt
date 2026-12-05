package com.tianxian.fruit.sync

import org.json.JSONArray
import org.json.JSONObject

/** Immutable prepared V69 request, one scoped lock across ordinary workflows. */
class V69PreparedWorkflow private constructor(
    val scope: V69DailyRequest.Scope, private val raw: String
) {
    private val data get() = JSONObject(raw)
    val kind get() = data.getString("kind")
    val date get() = data.getString("date")
    val operationId get() = data.getString("operation_id")
    val contextHash get() = data.getString("context_hash")
    val cursor get() = V69DailyEvidence.exactLong(data.get("cursor"))
    val wireHash get() = data.getString("wire_hash")
    val summary: List<String> get() = data.getJSONArray("summary").let { a -> (0 until a.length()).map { a.getString(it) } }
    val label: String get() = when (kind) {
        "purchase" -> if (wire().getJSONObject("request").getString("operation") == "complete_plan") "完成计划采购" else "普通采购"
        "pending" -> "待采购"
        "business" -> "营业"
        "transfer" -> "实际转账登记"
        else -> error("未知业务")
    }
    fun wire(): JSONObject = data.getJSONObject("wire")
    fun encode(): String {
        val body = JSONObject().put("server",scope.server).put("prepared",raw).toString()
        return JSONObject().put("body",body).put("checksum",V69DailyRequest.hash(body)).toString()
    }
    private fun validate() {
        check(scope.valid() && kind in setOf("purchase","pending","business","transfer") &&
            data.getString("book_id") == scope.book && V69ReadOnlyPolicy.validDay(date) &&
            V69ReadOnlyPolicy.validBook(operationId) && V69ReadOnlyPolicy.hash(contextHash) &&
            V69ReadOnlyPolicy.hash(wireHash) && cursor >= 0 && summary.size in 1..40)
        val w = wire(); val r = w.getJSONObject("request")
        check(V69DailyRequest.hash(canonical(w)) == wireHash && V69ReadOnlyPolicy.hash(w.getString("expected_schedule_digest")) &&
            r.getString("book_id") == scope.book && r.getString("account") == scope.account &&
            r.getString("device_id") == scope.device && r.getString("date") == date &&
            r.getString(if (kind == "purchase") "draft_id" else "operation_id") == operationId &&
            r.getInt("protocol_version") == if (kind == "business") 2 else 1) { "原业务协议或指纹不一致" }
    }
    data class Verified(val cursor: Long, val events: Map<Triple<String,String,Long>,Long>)
    fun validateReceipt(receipt: JSONObject, result: JSONObject): Verified {
        val returned = result.getJSONObject("receipt")
        check(receipt.getString("status") == "already_committed" && receipt.getString("book_id") == scope.book &&
            receipt.getString("operation_id") == operationId && canonical(receipt) == canonical(returned) &&
            result.getString("status") == "verified" && result.getString("kind") == kind &&
            result.getString("book_id") == scope.book && result.getString("date") == date &&
            result.getString("operation_id") == operationId && result.getString("wire_hash") == wireHash) {
            "原回执或回读证明不一致"
        }
        val end = V69DailyEvidence.exactLong(receipt.get("sync_cursor"))
        check(end > cursor)
        val list = result.getJSONArray("events")
        val allowed = when(kind) {
            "purchase" -> setOf("purchase_order","purchase_item","purchase_activity","purchase_plan","purchase_plan_item","purchase_collaboration")
            "pending" -> setOf("purchase_plan","purchase_plan_item","purchase_collaboration")
            "business" -> setOf("store_daily_record")
            else -> setOf("daily_cash_settlement","settlement_transfer")
        }
        val events = linkedMapOf<Triple<String,String,Long>,Long>()
        check(list.length() in 1..150)
        for (i in 0 until list.length()) {
            val e = list.getJSONObject(i)
            val table = e.getString("table_name"); val sid = e.getString("sync_id")
            val version = V69DailyEvidence.exactLong(e.get("row_version")); val c = V69DailyEvidence.exactLong(e.get("cursor"))
            check(table in allowed && sid.isNotBlank() && version > 0 && c > cursor && c <= end)
            check(events.put(Triple(table,sid,version),c) == null)
        }
        check(events.values.maxOrNull() == end && events.values.toSet().size == events.size)
        val r = wire().getJSONObject("request")
        val counts = events.keys.groupingBy { it.first }.eachCount()
        when(kind) {
            "purchase" -> {
                check(counts["purchase_order"] == 1 && counts["purchase_item"] == r.getJSONArray("lines").length() &&
                    counts["purchase_activity"] == 1 && events.size == 2 + r.getJSONArray("lines").length() + r.getJSONArray("expected_versions").length())
            }
            "pending" -> {
                val n = r.getJSONArray("pending_lines").length()
                check(counts == mapOf("purchase_plan" to 1,"purchase_plan_item" to n,"purchase_collaboration" to n))
            }
            "business" -> check(counts == mapOf("store_daily_record" to 1) &&
                result.getJSONArray("customer_events").length() >= r.getJSONArray("natural").length())
            "transfer" -> check(counts == mapOf("daily_cash_settlement" to 1,"settlement_transfer" to 1))
        }
        return Verified(end,events)
    }
    companion object {
        internal fun canonical(value: Any?): String = when {
            value == null || value === JSONObject.NULL -> "null"
            value is JSONObject -> value.keys().asSequence().sorted().joinToString(",","{","}") { V69DailyRequest.quote(it)+":"+canonical(value.get(it)) }
            value is JSONArray -> (0 until value.length()).joinToString(",","[","]") { canonical(value.get(it)) }
            value is String -> V69DailyRequest.quote(value)
            value is Int || value is Long || value is Boolean -> value.toString()
            else -> error("原协议含不可精确校验的数字")
        }
        fun create(data: JSONObject,scope: V69DailyRequest.Scope) = V69PreparedWorkflow(scope,data.toString()).also { it.validate() }
        fun decode(encoded: String,scope: V69DailyRequest.Scope): V69PreparedWorkflow {
            val wrapper = JSONObject(encoded); val body = wrapper.getString("body")
            check(V69DailyRequest.hash(body) == wrapper.getString("checksum")) { "原操作存储已损坏" }
            val saved = JSONObject(body)
            check(saved.getString("server") == scope.server)
            return V69PreparedWorkflow(scope,saved.getString("prepared")).also {
                it.validate()
                check(it.encode() == encoded) { "原操作存储格式变化" }
            }
        }
    }
}
