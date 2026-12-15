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
    private fun sum(values:Iterable<Long>)=values.fold(0L,Math::addExact)
    private val verified=setOf("VERIFIED_SAVED","CURRENT_PREVIEW","CURRENT_RAW_PREVIEW","GUARDED_HISTORY_AS_OF")
    fun transfers(funds:DirectFundBalanceV115.Result):TransferSummary {
        val days=funds.days.mapNotNull { d ->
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
            val totals=reported[day.date]?.totals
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
