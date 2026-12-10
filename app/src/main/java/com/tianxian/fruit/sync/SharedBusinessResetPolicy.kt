package com.tianxian.fruit.sync

import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

internal data class SharedHistoryPeriod(val startDay:String,val endDay:String?) {
    init {
        SharedBusinessResetPolicy.day(startDay)
        if(endDay!=null) {
            SharedBusinessResetPolicy.day(endDay)
            require(endDay>=startDay)
        }
    }
}
internal object SharedBusinessResetPolicy {
    fun today(): String = LocalDate.now(ZoneId.of("Asia/Shanghai")).toString()
    fun uuid(s: String): String = UUID.fromString(s).toString().also { require(it == s) }
    fun day(s: String): String = LocalDate.parse(s).toString().also { require(it == s) }
    fun amount(s: String): BigDecimal {
        val value = BigDecimal(s)
        require(value.scale() == 2 && value.abs() <= BigDecimal("999999999999.99"))
        return value
    }
    fun shouldPull(selectedDay: String, serverDay: String): Boolean = day(selectedDay) == day(serverDay)
    fun allowsHistory(selectedDay:String,serverDay:String,periods:List<SharedHistoryPeriod>):Boolean {
        day(selectedDay);day(serverDay)
        return selectedDay<=serverDay && periods.any { selectedDay>=it.startDay && (it.endDay==null || selectedDay<it.endDay) }
    }
    fun canDisplay(snapshotRevision: Long, activeRevision: Long?): Boolean =
        activeRevision != null && snapshotRevision > 0L && snapshotRevision == activeRevision
}
