package com.tianxian.fruit.sync

import java.math.BigDecimal
import java.time.LocalDate
import java.util.concurrent.CancellationException

/**
 * Read-only operating totals. A direct day must never inherit the local native
 * summary as its full total. A paid settlement is an immutable financial
 * snapshot, not an estimate of current shared rows. No new server endpoints.
 */
internal object DirectOperatingViewV115 {
    enum class Source { NATIVE, MODE_UNVERIFIED, PRE_CUTOVER, LIVE, LIVE_REVENUE_ONLY, FROZEN, SAVED_HISTORY, UNAVAILABLE }
    data class State(
        val source: Source,
        val revenue: Long? = null,
        val purchase: Long? = null,
        val profit: Long? = null
    ) {
        val usesNative: Boolean get() = source in setOf(Source.NATIVE, Source.MODE_UNVERIFIED, Source.PRE_CUTOVER)
        val nativeAnalyticsOnly: Boolean get() = source != Source.NATIVE
        val label: String get() = when (source) {
            Source.NATIVE -> ""
            Source.MODE_UNVERIFIED -> "本机记录 · 共享口径未核实"
            Source.PRE_CUTOVER -> "切换前 · 本机历史记录"
            Source.LIVE -> "已核实 · 含参与结算的共享营业"
            Source.LIVE_REVENUE_ONLY -> "营业额已核实 · 利润待核对"
            Source.FROZEN -> "已转账 · 固定结算快照"
            Source.SAVED_HISTORY -> "已保存历史结算快照"
            Source.UNAVAILABLE -> "共享结算数据待核实"
        }
        fun amount(value: Long?, native: String): String =
            if (usesNative) native else value?.let { BigDecimal.valueOf(it, 2).stripTrailingZeros().toPlainString() } ?: "—"
    }
    private fun number(v: Any?): Long = when (v) {
        is Long -> v
        is Int -> v.toLong()
        else -> error("INTEGER_REQUIRED")
    }
    private inline fun <T> attempt(block: () -> T): T? = try { block() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }

    fun read(operating: DirectBusinessV115.Scope, selected: String,
        canReadFinance: Boolean, transport: DirectBusinessV115Operations.Transport): State {
        require(LocalDate.parse(selected).toString() == selected)
        val rawMode = attempt { transport.post(operating, "/mode", operating.body()) }
            ?: return State(Source.MODE_UNVERIFIED)
        val mode = attempt { DirectBusinessV115.mode(operating, rawMode) }
            ?: return State(Source.MODE_UNVERIFIED)
        if (mode == DirectBusinessV115.Mode.LEGACY) return State(Source.NATIVE)
        val start = rawMode["effective_day"] as String
        if (selected < start) return State(Source.PRE_CUTOVER)
        if (selected > operating.day || !canReadFinance) return State(Source.UNAVAILABLE)
        val scope = operating.copy(day = selected)
        fun saved(historical: Boolean): State? = attempt {
            val r = transport.post(scope, "/payment/view", scope.body())
            require(r["book_id"] == scope.book && r["day"] == scope.day)
            val payment = DirectBusinessV115.payment(r)
            require(payment.historical == historical)
            if (!historical) require(payment.frozen && !payment.stale)
            val revenue = number(r["revenue"]).also { require(it >= 0) }
            State(if (historical) Source.SAVED_HISTORY else Source.FROZEN,
                revenue = revenue, profit = number(r["profit"]))
        }
        if (selected < operating.day) return saved(true) ?: State(Source.UNAVAILABLE)
        val live = attempt {
            val r = transport.post(scope, "/finance/preview", DirectBusinessV115.financePreview(scope, "profit", null))
            require(r["book_id"] == scope.book && r["day"] == scope.day && r["kind"] == "profit")
            val p = DirectBusinessV115.parseFinancePreview(r)
            // Native profit includes closing minus opening inventory estimates.
            // The preview does not expose those two fields; never substitute a
            // different local formula for the verified server financial result.
            State(Source.LIVE, p.revenue, p.purchase, p.profit)
        }
        if (live != null) return live
        saved(false)?.let { return it }
        // The effective read does not prove purchases, expenses or profit.
        return attempt {
            val totals = DirectBusinessV115.effective(scope, transport.post(scope, "/effective", scope.body()))
            State(Source.LIVE_REVENUE_ONLY, revenue = totals.total)
        } ?: State(Source.UNAVAILABLE)
    }
}
