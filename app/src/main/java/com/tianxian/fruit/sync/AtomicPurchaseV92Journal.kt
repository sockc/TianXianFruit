package com.tianxian.fruit.sync

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Durable write-ahead record of the exact V92 request. Separate from login
 * preferences: logging out must not release a potentially committed order.
 * Owned by the process-wide, synchronized CloudSyncManager.
 */
internal class AtomicPurchaseV92Journal(context: Context) {
    private val prefs = context.getSharedPreferences("atomic_purchase_v92_journal", Context.MODE_PRIVATE)
    data class Entry(val scope: String, val body: String, val localIds: List<Long>, val confirmed: Boolean = false, val rejected: Boolean = false) {
        fun request() = JSONObject(body)
        fun keys(): List<AtomicPurchaseV92Policy.Key> {
            val a = request().getJSONArray("changes")
            return (0 until a.length()).map { i ->
                val c = a.getJSONObject(i)
                AtomicPurchaseV92Policy.Key(c.getString("table_name"),c.getString("sync_id"),
                    AtomicPurchaseV92Policy.integer(c.get("row_version")) ?: error("采购版本异常"))
            }
        }
        val orderId get() = keys().first().syncId
    }
    fun has(book: String): Boolean = prefs.contains(book)
    fun read(book: String): List<Entry> {
        val raw = prefs.getString(book,null) ?: return emptyList()
        val a = JSONArray(raw)
        require(a.length() in 1..32) { "原子采购恢复日志异常，禁止普通同步" }
        val result = (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val ids = o.getJSONArray("local_ids")
            val e = Entry(o.getString("scope"),o.getString("body"),
                (0 until ids.length()).map { n ->
                    AtomicPurchaseV92Policy.integer(ids.get(n)) ?: error("采购日志编号异常")
                },o.getBoolean("confirmed"),o.optBoolean("rejected",false))
            val keys = e.keys()
            require(e.scope.isNotBlank() && keys.size in 3..32 && keys.size == e.localIds.size &&
                e.localIds.all { it > 0 } && e.localIds.toSet().size == e.localIds.size &&
                keys.toSet().size == keys.size && keys.first().table == "purchase_order" &&
                keys.last().table == "purchase_activity" && keys.all { it.version == 1L } &&
                keys.drop(1).dropLast(1).all { it.table == "purchase_item" })
            e
        }
        require(result.map { it.orderId }.toSet().size == result.size)
        return result
    }
    fun write(book: String, entries: List<Entry>) {
        require(entries.size <= 32)
        val edit = prefs.edit()
        if (entries.isEmpty()) edit.remove(book)
        else edit.putString(book,JSONArray(entries.map { e ->
            JSONObject().put("scope",e.scope).put("body",e.body)
                .put("local_ids",JSONArray(e.localIds)).put("confirmed",e.confirmed).put("rejected",e.rejected)
        }).toString())
        check(edit.commit()) { "原子采购恢复日志未可靠保存，本次停止同步" }
    }
}
