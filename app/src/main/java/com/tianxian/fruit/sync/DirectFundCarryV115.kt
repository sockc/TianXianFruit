package com.tianxian.fruit.sync

import java.time.LocalDate

/**
 * Cent-exact arithmetic counterpart of AppDatabase.buildPartnerFundLedger.
 * This is not a transport, a balance authorization or a settlement writer.
 * Callers must supply a verified opening checkpoint and complete daily evidence
 * (including explicit no-activity days and all historical partner identities).
 * A daily history-report subtotal alone is deliberately not an input.
 */
internal object DirectFundCarryV115 {
    data class Opening(val through: LocalDate, val balances: Map<String, Long>)

    data class Evidence(
        val rawBalance: Long,
        val settlementBalance: Long? = null,
        val settlementFullyCleared: Boolean = false,
        val dailySent: Long = 0,
        val dailyReceived: Long = 0,
        val standaloneSent: Long = 0,
        val standaloneReceived: Long = 0,
        // Set only from an effective, fully paid CUTOFF/CUTOFF_CENTER transfer
        // with the native focus-partner rule, never from a planned amount.
        val cutoffCleared: Boolean = false
    ) {
        init {
            require(listOf(dailySent, dailyReceived, standaloneSent, standaloneReceived).all { it >= 0 })
            require(!settlementFullyCleared || settlementBalance != null)
            require(!cutoffCleared || standaloneSent > 0 || standaloneReceived > 0)
        }

        fun residual(): Long = if (settlementFullyCleared) 0L else
            Math.subtractExact(Math.addExact(settlementBalance ?: rawBalance, dailySent), dailyReceived)

        fun adjustment(): Long = Math.subtractExact(standaloneSent, standaloneReceived)

        fun clears(): Boolean = cutoffCleared || (
            settlementBalance != null && settlementBalance != 0L &&
                (settlementFullyCleared || ((dailySent > 0 || dailyReceived > 0) && residual() == 0L))
            )
    }

    // Null evidence means unknown, not zero. Explicit zero activity is Evidence(0).
    data class Day(val date: LocalDate, val people: Map<String, Evidence>?)
    data class Point(val date: LocalDate, val balances: Map<String, Long>)

    /**
     * The currently effective center mirrors all other partners, as in the
     * native FundBalancePolicy. Keep it out of the independently carried sum.
     * Do not filter the date range before this fold.
     */
    fun calculate(opening: Opening, through: LocalDate, center: String, days: List<Day>): List<Point> {
        val ids = opening.balances.keys.toSet()
        require(ids.isNotEmpty() && ids.all { it.isNotBlank() } && center in ids)
        require(through >= opening.through)
        val expectedDays = java.time.temporal.ChronoUnit.DAYS.between(opening.through, through)
        require(days.size.toLong() == expectedDays) { "DIRECT_FUND_COVERAGE_REQUIRED" }

        fun withCenter(other: Map<String, Long>): Map<String, Long> {
            val total = other.values.fold(0L) { sum, value -> Math.addExact(sum, value) }
            return other + (center to Math.negateExact(total))
        }
        var carry = opening.balances.filterKeys { it != center }
        require(withCenter(carry) == opening.balances) { "DIRECT_FUND_OPENING_UNBALANCED" }
        return days.mapIndexed { i, day ->
            require(day.date == opening.through.plusDays(i.toLong() + 1)) { "DIRECT_FUND_DATE_GAP" }
            val evidence = requireNotNull(day.people) { "DIRECT_FUND_UNKNOWN_DAY" }
            require(evidence.keys == ids) { "DIRECT_FUND_PARTNER_COVERAGE" }
            carry = carry.mapValues { (id, previous) ->
                val e = evidence.getValue(id)
                if (e.clears()) 0L
                else Math.addExact(Math.addExact(previous, e.residual()), e.adjustment())
            }
            Point(day.date, withCenter(carry))
        }
    }
}
