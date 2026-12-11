package com.tianxian.fruit.sync

import org.json.JSONObject
import java.time.LocalDate

/** V110 adjacent-day transaction. No aggregate amounts or client-selected recipient targets. */
internal object SharedBusinessAdjacentNightV110 {
    const val PREVIEW = "/reference-adjacent-night-preview"
    const val COMMIT = "/reference-adjacent-night-commit"
    fun isAdjacentDay(day: String, operating: String, calendar: String): Boolean = runCatching {
        calendar == operating && LocalDate.parse(day).plusDays(1).toString() == operating
    }.getOrDefault(false)
    // Compare confirmed cents and flags; absent/blank is never a confirmed zero.
    fun matchesLocalMorning(p: Preview, ackRevision: Long, local: List<Double?>?): Boolean =
        runCatching {
            if (ackRevision != p.morningRevision) return@runCatching false
            if (local == null) return@runCatching p.morningRevision == 0L && p.following.recorded.none { it }
            if (local.size != 3 || p.morningRevision <= 0L) return@runCatching false
            local.indices.all { i ->
                val amount = local[i]
                p.following.recorded[i] == (amount != null) &&
                    (amount == null || (amount.isFinite() && amount >= 0 &&
                        java.math.BigDecimal.valueOf(amount).compareTo(java.math.BigDecimal(p.following.amounts[i])) == 0))
            }
        }.getOrDefault(false)
    fun fingerprint(value: SharedBusinessOwnNightV108.Value): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(value.json().toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    private val channels = listOf("wechat", "alipay", "cash")
    private val digest = Regex("[0-9a-f]{64}")
    data class Day(val day: String, val record: String, val version: Long,
        val generation: Long, val hash: String)
    data class Preview(val scope: SharedBusinessOwnNightV108.Scope, val calendarDay: String,
        val proof: String, val morningRevision: Long, val following: SharedBusinessOwnNightV108.Value,
        val days: List<Day>) {
        fun commit(value: SharedBusinessOwnNightV108.Value): JSONObject =
            scope.body().put("adjacent_proof", proof).put("following", value.json())
    }
    private fun positive(o: JSONObject, key: String): Long =
        o.getLong(key).also { require(it > 0) }
    fun parse(o: JSONObject, s: SharedBusinessOwnNightV108.Scope): Preview {
        require(o.getInt("protocol") == 1 && o.getString("recipient_book_id") == s.native.book &&
            o.getString("business_day") == s.native.day && o.getString("record_sync_id") == s.native.record &&
            o.getString("partner_sync_id") == s.partner)
        val calendar = o.getString("calendar_day")
        require(calendar == LocalDate.parse(s.native.day).plusDays(1).toString())
        val proof = o.getString("adjacent_proof").also { require(digest.matches(it)) }
        val revision = o.getLong("morning_revision").also { require(it >= 0) }
        val a = o.getJSONArray("days")
        require(a.length() == 2)
        val days = (0..1).map { i ->
            val row = a.getJSONObject(i)
            Day(row.getString("business_day"), row.getString("record_sync_id").also {
                require(it.isNotBlank() && it.length <= 80 && it == it.trim())
            }, positive(row, "target_version"), positive(row, "generation"),
                row.getString("target_hash").also { require(digest.matches(it)) })
        }
        require(days[0].day == s.native.day && days[0].record == s.native.record &&
            days[1].day == calendar && days[1].record != days[0].record)
        val v = o.getJSONObject("following")
        val following = SharedBusinessOwnNightV108.Value(
            channels.map { SharedBusinessOwnEditorV108.money(v.getString(it)) },
            channels.map { (v.get(it + "_recorded") as? Boolean) ?: error("凌晨确认状态异常") }
        ).also { it.json() }
        return Preview(s, calendar, proof, revision, following, days)
    }
    fun result(o: JSONObject, before: Preview, requested: SharedBusinessOwnNightV108.Value): String {
        val after = parse(o, before.scope)
        require(after.days.map { it.day to it.record } == before.days.map { it.day to it.record })
        require(after.days.zip(before.days).all { (a, b) -> a.version >= b.version && a.generation >= b.generation })
        require(after.morningRevision >= before.morningRevision)
        require(after.following.json().toString() == requested.json().toString())
        return o.getString("result").also { require(it in setOf("ADJACENT_UPDATED", "NOOP")) }
    }
}
