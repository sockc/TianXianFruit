package com.tianxian.fruit.sync

/** Only outstanding native daily transfers; exact cents, cumulative targets.
 * No calculations from current sales, no legacy writer and no cutoff operation. */
internal object DirectDailyPaymentTargets {
    fun outstanding(payment:DirectBusinessV115.Payment):Map<String,Long> {
        require(payment.mayPay(true) && payment.status in setOf(0L,2L)) { "DIRECT_PAYMENT_NOT_AVAILABLE" }
        require(payment.transfers.values.all { (amount,paid)->amount>0L && paid in 0L..amount })
        val targets=payment.transfers.filterValues{(amount,paid)->paid<amount}.mapValues{(_,value)->value.first}
        require(targets.size in 1..100) { "DIRECT_NO_OUTSTANDING_TRANSFERS" }
        return targets
    }
}
