package com.tianxian.fruit.data

import java.time.LocalDate

/** Conservative local admission for the dedicated V64 rebuild. Does not calculate money. */
data class V64FinanceIdentity(val table: String, val syncId: String, val version: Long, val date: String) {
    val key: Pair<String, String> get() = table to syncId
    val valid: Boolean get() = table in V64FinanceCorrection.tables && syncId.isNotBlank() &&
        version > 0 && V64FinanceCorrection.validDate(date)
}

data class V64FinanceCorrection(
    val dates: Set<String>,
    val invalidated: List<V64FinanceIdentity>,
    val active: List<V64FinanceIdentity>,
    val rebuildEnabled: Boolean
) {
    val valid: Boolean get() =
        dates.all(::validDate) && invalidated.size + active.size <= 10000 &&
        (invalidated + active).all { it.valid && it.date in dates } &&
        (invalidated + active).map { it.key }.distinct().size == invalidated.size + active.size &&
        invalidated.map { it.date }.toSet() == dates

    fun canReplace(old: V64FinanceCorrection): Boolean =
        valid && old.dates.all { it in dates } && old.invalidated.all { prior ->
            invalidated.any { it == prior }
        }

    fun blockedPending(table: String, id: String, date: String?, operation: String): Boolean {
        if (dates.isEmpty() || table !in tables) return false
        if (!validDate(date.orEmpty())) return true
        if (date !in dates) return false
        // Only progress on a currently active cloud daily/transfer identity
        // may use the existing sync path. Never upload local regenerated plans.
        return operation != "UPSERT" || table !in progressTables ||
            active.none { it.key == (table to id) && it.date == date }
    }

    // Authoritative corrected-day identities must be fully read back before
    // the sync cursor advances. Other dates retain their original sync path.
    fun matchesReadback(live: List<V64FinanceIdentity>, retainedTombstones: List<V64FinanceIdentity>): Boolean =
        valid && live.size == live.distinctBy { it.key }.size &&
            live.toSet() == active.toSet() &&
            retainedTombstones.all { it in invalidated }

    fun isInvalidated(table: String, id: String, version: Long): Boolean =
        invalidated.any { it.key == (table to id) && it.version == version }

    companion object {
        val tables = setOf("profit_distribution", "daily_cash_settlement", "settlement_partner", "settlement_transfer")
        val progressTables = setOf("daily_cash_settlement", "settlement_transfer")
        val empty = V64FinanceCorrection(emptySet(), emptyList(), emptyList(), false)
        fun validDate(date: String): Boolean = runCatching { LocalDate.parse(date).toString() == date }.getOrDefault(false)
        const val blocked = "历史采购已更正，本机仍有受影响的未同步财务记录。已保留，请先核对实际转账，禁止自动覆盖或重新生成。"
    }
}
