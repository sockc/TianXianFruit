package com.tianxian.fruit.sync

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Long date filters are navigated as bounded pages, not merged across
 * unrelated server revisions. The selected range and loaded page differ. */
internal object DirectFundDateRange {
    enum class Filter(val label:String) {
        ALL("全部时间"), TODAY("今天"), YESTERDAY("昨天"), LAST_7("近7天"),
        LAST_30("近30天"), LAST_90("近90天"), THIS_MONTH("本月"), LAST_MONTH("上月"), CUSTOM("自定义")
    }
    data class Range(val start:String,val end:String) {
        init {require(LocalDate.parse(start).toString()==start && LocalDate.parse(end).toString()==end && start<=end)}
        val days:Long get()=ChronoUnit.DAYS.between(LocalDate.parse(start),LocalDate.parse(end))+1
    }
    fun select(filter:Filter,today:String,anchor:String,effective:String?):Range {
        val t=LocalDate.parse(today);val a=LocalDate.parse(anchor);require(a<=t)
        fun range(s:LocalDate,e:LocalDate)=Range(s.toString(),e.toString())
        return when(filter) {
            Filter.ALL->range(LocalDate.parse(requireNotNull(effective)),t)
            Filter.TODAY->range(t,t)
            Filter.YESTERDAY->t.minusDays(1).let{range(it,it)}
            Filter.LAST_7->range(a.minusDays(6),a)
            Filter.LAST_30->range(a.minusDays(29),a)
            Filter.LAST_90->range(a.minusDays(89),a)
            Filter.THIS_MONTH->range(t.withDayOfMonth(1),t)
            Filter.LAST_MONTH->t.withDayOfMonth(1).minusDays(1).let{range(it.withDayOfMonth(1),it)}
            Filter.CUSTOM->error("CUSTOM_RANGE_REQUIRED")
        }
    }
    fun page(range:Range,end:String=range.end):Range {
        require(end in range.start..range.end)
        return Range(maxOf(range.start,LocalDate.parse(end).minusDays(30).toString()),end)
    }
    fun previous(range:Range,current:Range):Range? {
        require(current.start>=range.start && current.end<=range.end && current.days<=31)
        return if(current.start==range.start)null else page(range,LocalDate.parse(current.start).minusDays(1).toString())
    }
    fun next(range:Range,current:Range):Range? {
        require(current.start>=range.start && current.end<=range.end && current.days<=31)
        if(current.end==range.end)return null
        val start=LocalDate.parse(current.end).plusDays(1)
        return Range(start.toString(),minOf(range.end,start.plusDays(30).toString()))
    }
}
