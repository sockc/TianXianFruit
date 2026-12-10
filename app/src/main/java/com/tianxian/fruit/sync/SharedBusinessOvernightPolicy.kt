package com.tianxian.fruit.sync

import java.math.BigDecimal

/** Same raw - selected previous + following formula as the source business ledger. */
internal object SharedBusinessOvernightPolicy {
    fun adjusted(raw:List<BigDecimal>, previous:List<BigDecimal>, following:List<BigDecimal>, flags:List<Boolean>):List<BigDecimal>? {
        if (listOf(raw.size,previous.size,following.size,flags.size).any { it!=3 }) return null
        if ((raw+previous+following).any { it<BigDecimal.ZERO }) return null
        return raw.indices.map { raw[it] - (if (flags[it]) previous[it] else BigDecimal.ZERO) + following[it] }
            .takeIf { it.all { v -> v>=BigDecimal.ZERO } }
    }
}
