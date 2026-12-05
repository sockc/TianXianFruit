package com.tianxian.fruit.sync

import org.json.JSONObject

/** Strict string identities and cents, never JSONObject's coercing getters. */
internal object V69ReadOnlyWire {
    private fun JSONObject.str(key: String) = get(key) as? String ?: error("无效字段：$key")
    private fun JSONObject.flag(key: String) = get(key) as? Boolean ?: error("无效标志：$key")
    private fun JSONObject.count(key: String): Long {
        val raw = get(key)
        check(raw is Int || raw is Long) { "无效游标" }
        return (raw as Number).toLong().also { check(it >= 0) }
    }
    private fun <T> JSONObject.list(key: String, max: Int, parse: (JSONObject) -> T): List<T> {
        val a = getJSONArray(key)
        check(a.length() <= max) { "返回记录超出安全范围" }
        return (0 until a.length()).map { parse(a.getJSONObject(it)) }
    }
    private fun people(value: JSONObject) = value.list("people", 200) {
        V69ReadOnlyPolicy.Person(it.str("partner_id"), it.str("sync_id"), it.flag("enabled"))
    }
    private fun group(value: JSONObject) = V69ReadOnlyPolicy.Group(
        if (value.isNull("effective_from")) null else value.str("effective_from"),
        value.str("center_partner_id"),
        value.list("ratios", 200) { V69ReadOnlyPolicy.Ratio(it.str("partner_id"), it.str("percent")) }
    )
    fun source(value: JSONObject, book: String): V69ReadOnlyPolicy.Source {
        check(value.str("book_id") == book && value.str("status") == "ACTIVE_TEST") {
            "账本尚未启用日期规则；不使用旧版规则替代"
        }
        val schedule = value.getJSONObject("schedule")
        check(schedule.str("book_id") == book && people(schedule) == people(value)) { "日期规则身份不一致" }
        return V69ReadOnlyPolicy.Source(book, value.str("server_day"), value.str("digest"), value.str("source_hash"),
            schedule.str("protected_through"), people(value), group(schedule.getJSONObject("baseline")),
            schedule.list("versions", 100, ::group)).also { check(it.valid()) { "日期规则版本无法核对" } }
    }
    fun daily(value: JSONObject, source: V69ReadOnlyPolicy.Source, date: String): V69ReadOnlyPolicy.Daily {
        check(value.str("book_id") == source.book && value.str("date") == date &&
            value.str("schedule_digest") == source.digest && value.flag("test_only") &&
            value.flag("first_generation_only")) { "日结预览作用域不一致" }
        val p = source.people.associateBy { it.id }
        val wanted = source.group(date).ratios.associate { p.getValue(it.id).syncId to V69ReadOnlyPolicy.percent(it.percent)!! }
        val allocations = value.list("allocations", 200) {
            it.str("partner_sync_id") to (V69ReadOnlyPolicy.percent(it.str("percent")) ?: error("比例无效"))
        }
        check(allocations.size == wanted.size && allocations.map { it.first }.toSet().size == wanted.size &&
            allocations.all { (id, percent) -> wanted[id]?.compareTo(percent) == 0 }) { "预览比例与生效规则不一致" }
        val a = value.getJSONObject("amounts")
        return V69ReadOnlyPolicy.Daily(value.count("expected_cursor"), value.str("source_hash"), value.str("center_partner_id"),
            a.str("revenue"), a.str("purchase"), a.str("expense"), a.str("profit"), a.str("inventory_delta"),
            a.list("rows", 200) {
                V69ReadOnlyPolicy.Row(it.str("partner_id"), it.str("partner_name"), it.str("purchase_paid"),
                    it.str("expense_paid"), it.str("revenue_received"), it.str("profit_share"), it.str("should_keep"), it.str("balance"))
            }, a.list("transfers", 200) {
                V69ReadOnlyPolicy.Transfer(it.str("from_partner_id"), it.str("to_partner_id"), it.str("amount"))
            }).also { check(it.valid(source, date)) { "日结金额或转账方向无法核对" } }
    }
    fun balance(value: JSONObject, source: V69ReadOnlyPolicy.Source, date: String): V69ReadOnlyPolicy.Balance {
        check(value.str("book_id") == source.book && value.str("date") == date && value.str("scope") == "iOS_TEST_") {
            "资金余额作用域不一致"
        }
        return V69ReadOnlyPolicy.Balance(value.count("sync_cursor"), value.list("rows", 200) {
            V69ReadOnlyPolicy.BalanceRow(it.str("partner_id"), it.str("partner_sync_id"), it.str("partner_name"),
                it.flag("is_center"), it.str("current_balance"))
        }).also { check(it.valid(source, date)) { "资金余额或资金中心无法核对" } }
    }
}
