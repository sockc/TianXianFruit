package com.tianxian.fruit.sync

import java.math.BigDecimal

internal object SharedCompletedCancelPolicy {
    fun amountsMatch(total: String, amounts: List<String>): Boolean {
        if (amounts.size !in 1..30) return false
        val expected=total.toBigDecimalOrNull() ?: return false
        val values=amounts.map { it.toBigDecimalOrNull() ?: return false }
        return expected.signum()>=0 && values.all { it.signum()>=0 } &&
            values.fold(BigDecimal.ZERO,BigDecimal::add).compareTo(expected)==0
    }
}
