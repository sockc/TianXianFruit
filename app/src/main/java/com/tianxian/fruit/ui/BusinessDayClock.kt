package com.tianxian.fruit.ui

import java.time.Instant
import java.time.ZoneId

/** Operating-page date only. Never use this for natural-day receipt allocation or accounting dates. */
internal object BusinessDayClock {
    private val zone = ZoneId.of("Asia/Shanghai")

    fun currentDay(now: Instant = Instant.now()): String =
        now.atZone(zone).minusHours(5).toLocalDate().toString()

    /** Clamp only a DIRECT settlement date at view entry or explicit
     * selection. Do not mutate a natural-day purchasing date. */
    fun settlementDate(selected:String,now:Instant=Instant.now()):String {
        require(java.time.LocalDate.parse(selected).toString()==selected)
        return minOf(selected,currentDay(now))
    }

    /** Preserve explicit historical selection and any editor/draft across the boundary. */
    fun rollover(selected: String, followedDay: String, currentDay: String, blocked: Boolean): String =
        if (!blocked && selected == followedDay) currentDay else selected
}
