package com.tianxian.fruit.sync

import java.time.LocalDate

/** Long-range DISPLAY only: non-overlapping bounded reads, explicit coverage,
 * no cumulative balance, no transfer authority and no inferred missing zero. */
internal object DirectFundRangeSummaryV115 {
    data class Page(val range:DirectFundDateRange.Range,
        val funds:DirectFundBalanceV115.Result,val report:DirectUnifiedReportV115.Report?)
    data class Summary(val requested:Int,val loaded:Int,val operating:Int,val transfer:Int,
        val purchase:Long?,val revenue:Long?,val profit:Long?,val expense:Long?,val executed:Long?,
        val people:Map<String,DirectFundPeriodV115.PersonSummary>)
    fun pages(range:DirectFundDateRange.Range):List<DirectFundDateRange.Range> {
        require(range.days in 1L..3660L)
        return generateSequence(DirectFundDateRange.page(range)){DirectFundDateRange.previous(range,it)}.toList()
    }
    private fun add(values:Iterable<Long?>):Long? {
        val known=values.filterNotNull()
        return if(known.isEmpty())null else known.fold(0L,Math::addExact)
    }
    fun summarize(range:DirectFundDateRange.Range,pages:List<Page>):Summary {
        val allowed=this.pages(range).toSet()
        require(pages.map{it.range}.distinct().size==pages.size && pages.all{it.range in allowed})
        val requested=range.days.toInt()
        for(p in pages) {
            val dates=generateSequence(LocalDate.parse(p.range.start)){it.plusDays(1)}
                .take(p.range.days.toInt()).map{it.toString()}.toList()
            require(p.funds.through==p.range.end && p.funds.days.map{it.date}==dates)
            require(p.report==null || (p.report.start==p.range.start && p.report.end==p.range.end && p.report.days.map{it.date}==dates))
        }
        val effective=pages.map{it.funds.effectiveDay}.distinct()
        require(effective.size<=1)
        require(pages.mapNotNull{it.funds.openingBasis}.distinct().size<=1)
        val ready=pages.map{it.funds}.filter{it.balances!=null}
        require(ready.map{it.openingBasis}.distinct().size<=1 && ready.map{it.center}.distinct().size<=1 &&
            ready.map{it.balances!!.keys}.distinct().size<=1)
        val ops=pages.map{DirectFundPeriodV115.operating(it.funds,it.report)}
        val flows=pages.map{DirectFundPeriodV115.transfers(it.funds)}
        val ids=pages.flatMap{p->DirectFundBalanceV115.displayDays(p.funds).flatMap{it.people.orEmpty()}.map{it.id}+p.funds.balances?.keys.orEmpty()}.distinct()
        val personal=ids.associateWith{id->
            val pp=pages.map{DirectFundPeriodV115.personal(it.funds,it.report,id)}
            DirectFundPeriodV115.PersonSummary(requested,pp.sumOf{it.operatingDays},pp.sumOf{it.transferDays},
                pp.sumOf{it.defaultRuleDays},add(pp.map{it.purchase}),add(pp.map{it.expense}),add(pp.map{it.revenue}),
                add(pp.map{it.profit}),add(pp.map{it.operatingBalance}),add(pp.map{it.sent}),add(pp.map{it.received}),add(pp.map{it.executed}))
        }
        return Summary(requested,pages.sumOf{it.range.days.toInt()},ops.sumOf{it.covered},flows.sumOf{it.covered},
            add(ops.map{it.purchase}),add(ops.map{it.revenue}),add(ops.map{it.profit}),add(ops.map{it.expense}),
            add(flows.map{it.amount}),personal)
    }
}
