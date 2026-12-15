package com.tianxian.fruit.sync

/** Actual effective transfer records, not planned amounts or payment events.
 * Match both independent sources per day and per partner; omit an unmatched
 * day's record set rather than reporting partial flows as complete. */
internal object DirectFundTransferHistoryV115 {
    data class Entry(val date:String,val kind:String,val from:String,val to:String,
        val amount:Long,val confirmedAt:Long?,val fromName:String,val toName:String)
    data class History(val entries:List<Entry>,val dailyCovered:Int,val cutoffCovered:Int,val requested:Int)
    private fun sum(values:Iterable<Long>)=values.fold(0L,Math::addExact)
    fun build(funds:DirectFundBalanceV115.Result,report:DirectUnifiedReportV115.Report?,
        cutoffs:List<DirectCutoffHistoryV115.Entry>?,partner:String):History {
        if(report!=null)require(report.days.map{it.date}==funds.days.map{it.date} && report.end==funds.through)
        val byDate=report?.days.orEmpty().associateBy{it.date}
        val verified=DirectFundPeriodV115.transfers(funds).days.associateBy{it.date}
        val names=DirectFundBalanceV115.displayDays(funds).flatMap{it.people.orEmpty()}.associate{it.id to it.name}
        val rows=mutableListOf<Entry>()
        var dailyCovered=0;var cutoffCovered=0
        for(day in DirectFundBalanceV115.displayDays(funds)) {
            val evidence=verified[day.date] ?: continue
            val people=evidence.people.associateBy{it.id}
            if(partner !in people)continue
            if(day.state=="LEGACY_DISPLAY") {
                val legacy=funds.legacyDisplay?.days?.get(day.date) ?: continue
                dailyCovered++;cutoffCovered++
                legacy.transfers.filter{it.from==partner || it.to==partner}.forEach{t->
                    rows.add(Entry(day.date,if(t.kind=="DAILY")"切换前原生日结" else "切换前独立结清",t.from,t.to,t.amount,
                        t.confirmedAt,names[t.from]?:t.from,names[t.to]?:t.to))
                }
                continue
            }
            val cash=byDate[day.date]?.cash
            if(cash!=null && day.state=="VERIFIED_SAVED") {
                val paid=cash.transfers.filter{it.paid>0L}
                if(paid.all{it.from in people && it.to in people} &&
                    people.values.all{p->sum(paid.filter{it.from==p.id}.map{it.paid})==p.dailySent &&
                        sum(paid.filter{it.to==p.id}.map{it.paid})==p.dailyReceived}) {
                    dailyCovered++
                    val cashNames=cash.people.associate{it.id to it.name}
                    paid.filter{it.from==partner || it.to==partner}.forEach{t->
                        rows.add(Entry(day.date,"当日结算",t.from,t.to,t.paid,t.confirmedAt,
                            cashNames[t.from]?:names[t.from]?:t.from,cashNames[t.to]?:names[t.to]?:t.to))
                    }
                }
            } else if(day.state!="VERIFIED_SAVED" && people.values.all{it.dailySent==0L && it.dailyReceived==0L}) dailyCovered++
            if(cutoffs!=null) {
                val active=cutoffs.filter{it.date==day.date && !it.undone}
                if(active.all{it.from in people && it.to in people} &&
                    people.values.all{p->sum(active.filter{it.from==p.id}.map{it.amount})==p.standaloneSent &&
                        sum(active.filter{it.to==p.id}.map{it.amount})==p.standaloneReceived}) {
                    cutoffCovered++
                    active.filter{it.from==partner || it.to==partner}.forEach{e->
                        rows.add(Entry(e.date,"累计结清",e.from,e.to,e.amount,e.confirmedAt,e.fromName,e.toName))
                    }
                }
            }
        }
        return History(rows.sortedWith(compareByDescending<Entry>{it.date}.thenByDescending{it.confirmedAt ?: 0L}
            .thenBy{it.kind}.thenBy{it.from}.thenBy{it.to}),dailyCovered,cutoffCovered,funds.days.size)
    }
}
