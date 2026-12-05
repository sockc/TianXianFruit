package com.tianxian.fruit.sync

import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

/** Read-only candidate. No authorization or production calculation changes. */
object V69ReadOnlyPolicy {
    enum class Kind { RULES, DAILY, BALANCE }
    fun isDedicated(name: String): Boolean = name.startsWith("iOS_TEST_V69_")
    fun validBook(id: String): Boolean = runCatching { UUID.fromString(id).toString() == id.lowercase() }.getOrDefault(false)
    fun validDay(value: String): Boolean = value.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")) &&
        runCatching { LocalDate.parse(value).year in 1..9999 }.getOrDefault(false)
    fun validId(id: String): Boolean = id.matches(Regex("[1-9][0-9]{0,18}")) && id.toLongOrNull() != null
    fun hash(value: String): Boolean = value.matches(Regex("[0-9a-f]{64}"))
    fun percent(value: String): BigDecimal? = value.takeIf {
        it.matches(Regex("(0|[1-9][0-9]{0,2})(\\.[0-9]{1,12})?"))
    }?.toBigDecimalOrNull()?.takeIf { it >= BigDecimal.ZERO && it <= BigDecimal("100") }
    fun money(value: String): BigDecimal? = value.takeIf {
        it.matches(Regex("-?(0|[1-9][0-9]{0,15})\\.[0-9]{2}"))
    }?.toBigDecimalOrNull()
    data class Person(val id: String, val syncId: String, val enabled: Boolean)
    data class Ratio(val id: String, val percent: String)
    data class Group(val date: String?, val center: String, val ratios: List<Ratio>) {
        fun valid(enabled: Set<String>, complete: Boolean): Boolean {
            val ids = ratios.map { it.id }
            val values = ratios.mapNotNull { percent(it.percent) }
            return ratios.isNotEmpty() && ids.toSet().size == ids.size &&
                ids.all { it in enabled } && (!complete || ids.toSet() == enabled) &&
                center in ids && values.size == ratios.size &&
                values.fold(BigDecimal.ZERO, BigDecimal::add).compareTo(BigDecimal("100")) == 0
        }
    }
    data class Source(val book: String, val serverDay: String, val digest: String, val sourceHash: String,
                      val protectedThrough: String, val people: List<Person>, val baseline: Group, val versions: List<Group>) {
        fun valid(): Boolean {
            if (!validBook(book) || !validDay(serverDay) || !validDay(protectedThrough) ||
                !hash(digest) || !hash(sourceHash) || people.size !in 1..200 ||
                people.map { it.id }.toSet().size != people.size ||
                people.map { it.syncId }.toSet().size != people.size ||
                people.any { !validId(it.id) || it.syncId.isBlank() } ||
                baseline.date != null || versions.size !in 1..100) return false
            val enabled = people.filter { it.enabled }.map { it.id }.toSet()
            if (!baseline.valid(enabled, false)) return false
            var previous = protectedThrough
            for (g in versions) {
                val d = g.date ?: return false
                if (!validDay(d) || d <= previous || !g.valid(enabled, true)) return false
                previous = d
            }
            return versions.first().center == baseline.center
        }
        fun group(day: String): Group {
            require(validDay(day) && valid())
            return versions.lastOrNull { it.date!! <= day } ?: baseline
        }
    }
    data class Row(val id: String, val name: String, val purchase: String, val expense: String,
                   val received: String, val profit: String, val keep: String, val balance: String)
    data class Transfer(val from: String, val to: String, val amount: String)
    data class Daily(val cursor: Long, val sourceHash: String, val center: String,
                     val revenue: String, val purchase: String, val expense: String, val profit: String,
                     val inventoryDelta: String, val rows: List<Row>, val transfers: List<Transfer>) {
        fun valid(source: Source, date: String): Boolean {
            if (cursor < 0 || !hash(sourceHash) || center != source.group(date).center ||
                rows.size !in 1..200 || transfers.size >= rows.size ||
                listOf(revenue,purchase,expense,profit,inventoryDelta).any { money(it) == null }) return false
            if (money(revenue)!! <= BigDecimal.ZERO || money(purchase)!! < BigDecimal.ZERO || money(expense)!! < BigDecimal.ZERO) return false
            val people = source.people.map { it.id }.toSet()
            if (rows.any { it.id !in people || it.name.isBlank() ||
                    listOf(it.purchase,it.expense,it.received,it.profit,it.keep,it.balance).any { m -> money(m) == null } ||
                    listOf(it.purchase,it.expense,it.received).any { m -> money(m)!! < BigDecimal.ZERO } } ||
                rows.map { it.id }.toSet().size != rows.size) return false
            val map = rows.associate { it.id to money(it.balance)!! }
            if (center !in map) return false
            val seen = mutableSetOf<String>()
            for (t in transfers) {
                val amount = money(t.amount) ?: return false
                if (amount <= BigDecimal.ZERO || t.from == t.to || (t.from == center) == (t.to == center)) return false
                val other = if (t.from == center) t.to else t.from
                val b = map[other] ?: return false
                if (!seen.add(other) || b.compareTo(if (t.from == center) amount else amount.negate()) != 0) return false
            }
            return seen == map.filter { it.key != center && it.value.signum() != 0 }.keys
        }
    }
    data class BalanceRow(val id: String, val syncId: String, val name: String, val center: Boolean, val amount: String)
    data class Balance(val cursor: Long, val rows: List<BalanceRow>) {
        fun valid(source: Source, date: String): Boolean {
            val people = source.people.associateBy { it.id }
            if (cursor < 0 || rows.isEmpty() || rows.size > people.size ||
                rows.map { it.id }.toSet().size != rows.size || rows.count { it.center } != 1 ||
                rows.single { it.center }.id != source.group(date).center) return false
            if (rows.any { people[it.id]?.syncId != it.syncId || it.name.isBlank() || money(it.amount) == null }) return false
            if (!rows.map { it.id }.toSet().containsAll(source.people.filter { it.enabled }.map { it.id })) return false
            return rows.fold(BigDecimal.ZERO) { sum, row -> sum.add(money(row.amount)!!) }.signum() == 0
        }
    }
    data class Readout(val date: String, val source: Source, val daily: Daily?, val balance: Balance?)
}
