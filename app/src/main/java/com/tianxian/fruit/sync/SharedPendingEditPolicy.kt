package com.tianxian.fruit.sync

import java.math.BigDecimal

/** Align exactly with V91 Decimal limits; serialize canonical decimal strings. */
internal object SharedPendingEditPolicy {
    fun input(value: String, scale: Int): Boolean = value.matches(Regex("^\\d*(\\.\\d{0,$scale})?$"))
    private fun number(value: String, scale: Int, allowZero: Boolean): String? {
        if (value.length > 16 || !input(value,scale)) return null
        val n = value.toBigDecimalOrNull() ?: return null
        if (n.signum() < 0 || (!allowZero && n.signum() == 0)) return null
        val limit = BigDecimal.TEN.pow(12-scale)
        if (n >= limit) return null
        return n.stripTrailingZeros().toPlainString()
    }
    fun quantity(value: String): String? = number(value,3,false)
    fun amount(value: String): String? = number(value,2,true)
}
