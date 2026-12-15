package com.tianxian.fruit.sync

/** Read-only period statistics. Operating and actual transfer coverage are
 * independent. Never turn an unavailable day into a zero or a period sum
 * into the cumulative balance. */
internal object DirectFundPeriodV115 {
    data class TransferDay(val date:String,val people:List<DirectFundBalanceV115.Person>,
        val amount:Long)
    data class TransferSummary(val days:List<TransferDay>,val requested:Int) {
        val covered:Int get()=days.size
        val amount:Long? get()=days.takeIf{it.isNotEmpty()}?.fold(0L){s,d->Math.addExact(s,d.amount)}
    }
    data class OperatingSummary(val requested:Int,val covered:Int,val archiveDays:Int,
        val purchase:Long?,val revenue:Long?,val profit:Long?,val expense:Long?)
    data class PersonSummary(val requested:Int,val operatingDays:Int,val transferDays:Int,
        val defaultRuleDays:Int,val purchase:Long?,val expense:Long?,val revenue:Long?,val profit:Long?,
        val operatingBalance:Long?,val sent:Long?,val received:Long?,val executed:Long?)
    data class CenterPending(val receivable:java.math.BigInteger,val payable:java.math.BigInteger)
    private fun sum(values:Iterable<Long>)=values.fold(0L,Math::addExact)
    /** Same-day native cash rows must agree with independently verified fund
     * evidence, including the actual transfer directions and clearing status. */
    fun personalDay(day:DirectFundBalanceV115.Day,id:String,reported:DirectUnifiedReportV115.Day?):DirectFundBalanceV115.PersonalOperating? {
        val person=day.people?.singleOrNull{it.id==id} ?: return null
        if(day.state in setOf("CURRENT_RAW_PREVIEW","GUARDED_HISTORY_AS_OF","LEGACY_DISPLAY")) {
            return day.personalOperating?.singleOrNull{it.id==id}
        }
        if(day.state!="VERIFIED_SAVED" || person.savedBalance==null || reported==null || reported.date!=day.date)return null
        val cash=reported.cash ?: return null
        val row=cash.people.singleOrNull{it.id==id} ?: return null
        val sent=sum(cash.transfers.filter{it.from==id}.map{it.paid})
        val received=sum(cash.transfers.filter{it.to==id}.map{it.paid})
        if(row.balance!=person.savedBalance || sent!=person.dailySent || received!=person.dailyReceived ||
            (if(cash.planned==cash.paid)0L else row.remaining)!=person.residual)return null
        return DirectFundBalanceV115.PersonalOperating(id,row.purchase,row.expense,row.revenue,row.share,row.balance)
    }
    fun personal(funds:DirectFundBalanceV115.Result,report:DirectUnifiedReportV115.Report?,id:String):PersonSummary {
        if(report!=null) require(report.days.map{it.date}==funds.days.map{it.date} && report.end==funds.through)
        val byDate=report?.days.orEmpty().associateBy{it.date}
        val rows=DirectFundBalanceV115.displayDays(funds).mapNotNull{d->personalDay(d,id,byDate[d.date])?.let{d to it}}
        fun operatingValue(f:(DirectFundBalanceV115.PersonalOperating)->Long)=
            rows.takeIf{it.isNotEmpty()}?.let{sum(it.map{(_,p)->f(p)})}
        val actual=transfers(funds).days.mapNotNull{d->d.people.singleOrNull{it.id==id}}
        val sent=actual.takeIf{it.isNotEmpty()}?.let{sum(it.map{p->Math.addExact(p.dailySent,p.standaloneSent)})}
        val received=actual.takeIf{it.isNotEmpty()}?.let{sum(it.map{p->Math.addExact(p.dailyReceived,p.standaloneReceived)})}
        return PersonSummary(funds.days.size,rows.size,actual.size,
            rows.count{(d,_)->d.ratioSource=="CURRENT_DEFAULT_RULES"},
            operatingValue{it.purchase},operatingValue{it.expense},operatingValue{it.revenue},operatingValue{it.profit},
            operatingValue{it.balance},sent,received,if(sent!=null && received!=null)Math.addExact(sent,received) else null)
    }
    fun centerPending(funds:DirectFundBalanceV115.Result):CenterPending? {
        val center=funds.center ?: return null
        val balances=funds.balances ?: return null
        require(center in balances)
        val other=balances.filterKeys{it!=center}.values
        return CenterPending(other.filter{it<0}.fold(java.math.BigInteger.ZERO){s,v->s-java.math.BigInteger.valueOf(v)},
            other.filter{it>0}.fold(java.math.BigInteger.ZERO){s,v->s+java.math.BigInteger.valueOf(v)})
    }
    private val verified=setOf("VERIFIED_SAVED","CURRENT_PREVIEW","CURRENT_RAW_PREVIEW","GUARDED_HISTORY_AS_OF","LEGACY_DISPLAY")
    fun transfers(funds:DirectFundBalanceV115.Result):TransferSummary {
        val days=DirectFundBalanceV115.displayDays(funds).mapNotNull { d ->
            val people=d.people ?: return@mapNotNull null
            if(d.state !in verified || people.isEmpty() || people.map{it.id}.distinct().size!=people.size ||
                people.any{it.dailySent<0 || it.dailyReceived<0 || it.standaloneSent<0 || it.standaloneReceived<0})
                return@mapNotNull null
            val dailyOut=sum(people.map{it.dailySent});val dailyIn=sum(people.map{it.dailyReceived})
            val standaloneOut=sum(people.map{it.standaloneSent});val standaloneIn=sum(people.map{it.standaloneReceived})
            if(dailyOut!=dailyIn || standaloneOut!=standaloneIn)return@mapNotNull null
            // Count each real transfer once, using its outgoing side only.
            TransferDay(d.date,people,Math.addExact(dailyOut,standaloneOut))
        }
        return TransferSummary(days,funds.days.size)
    }
    fun operating(funds:DirectFundBalanceV115.Result,report:DirectUnifiedReportV115.Report?):OperatingSummary {
        if(report!=null) {
            require(report.days.map{it.date}==funds.days.map{it.date} && report.end==funds.through)
            require(report.days.count{it.totals!=null}==report.operatingCount)
        }
        val reported=report?.days.orEmpty().associateBy{it.date}
        val known=mutableListOf<Map<String,Long>>()
        var archiveDays=0
        for(day in funds.days) {
            val totals=reported[day.date]?.totals ?: funds.legacyDisplay?.days?.get(day.date)?.totals
            if(totals!=null) {
                // Never add two snapshots of the same day.
                known.add(totals)
            } else if(day.state in setOf("GUARDED_HISTORY_AS_OF","CURRENT_RAW_PREVIEW")) {
                val o=day.operating ?: continue
                known.add(mapOf("purchase" to o.purchase,"revenue" to o.revenue,"profit" to o.profit,"expense" to o.expense))
                if(day.state=="GUARDED_HISTORY_AS_OF")archiveDays++
            }
        }
        fun value(key:String)=known.takeIf{it.isNotEmpty()}?.let{sum(it.map{row->row.getValue(key)})}
        return OperatingSummary(funds.days.size,known.size,archiveDays,
            value("purchase"),value("revenue"),value("profit"),value("expense"))
    }
}
