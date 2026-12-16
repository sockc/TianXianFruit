package com.tianxian.fruit.sync

import java.math.BigInteger
import java.time.LocalDate

/** Display-only history. DAILY cash output and independently verified CUTOFF
 * receipts are disjoint server projections. Never turn their subtotal into a
 * cumulative balance, a transfer proposal, or authorization to mutate money. */
internal object DirectSettlementRecordsV115 {
    enum class Status { FULL, PARTIAL, UNPAID, UNDONE }
    data class Transfer(val from:String,val to:String,val planned:Long,val paid:Long,val confirmedAt:Long?)
    data class Record(val id:String,val date:String,val start:String,val businessDays:Long,
        val status:Status,val planned:Long,val paid:Long,val transfers:List<Transfer>,
        val confirmedAt:Long?,val cutoff:DirectCutoffHistoryV115.Entry?=null)
    data class View(val records:List<Record>, val requested:Int,val savedDays:Int?,val preCutoverDays:Int?,
        val cutoffRead:Boolean) {
        val actualRecords get()=records.filter{it.status!=Status.UNPAID}
        val fullySettled get()=actualRecords.count{it.status==Status.FULL}
        val partial get()=actualRecords.count{it.status==Status.PARTIAL}
        val undone get()=actualRecords.count{it.status==Status.UNDONE}
        val unpaid get()=records.count{it.status==Status.UNPAID}
        val actualTotal:BigInteger? get()=if(savedDays==null && !cutoffRead)null
            else actualRecords.fold(BigInteger.ZERO){sum,row->sum+BigInteger.valueOf(row.paid)}
    }
    private fun sum(list:Iterable<Long>):Long=list.fold(0L){sum,value->Math.addExact(sum,value)}
    fun build(start:String,end:String,report:DirectUnifiedReportV115.Report?,
        cutoffs:List<DirectCutoffHistoryV115.Entry>?):View {
        val range=DirectFundDateRange.Range(start,end)
        require(range.days in 1L..31L)
        val dates=(0 until range.days.toInt()).map{LocalDate.parse(start).plusDays(it.toLong()).toString()}
        if(report!=null) require(report.start==start && report.end==end && report.days.map{it.date}==dates &&
            report.cashCount==report.days.count{it.cash!=null})
        val daily=report?.days.orEmpty().mapNotNull { d ->
            val cash=d.cash ?: return@mapNotNull null
            require(d.state!="PRE_CUTOVER" && cash.planned>=0L && cash.paid in 0L..cash.planned)
            val names=cash.people.associate{it.id to it.name}
            require(names.size==cash.people.size && names.isNotEmpty())
            val transfers=cash.transfers.map { t ->
                require(t.from!=t.to && t.amount>0L && t.paid in 0L..t.amount)
                Transfer(names.getValue(t.from),names.getValue(t.to),t.amount,t.paid,t.confirmedAt)
            }
            require(sum(transfers.map{it.planned})==cash.planned && sum(transfers.map{it.paid})==cash.paid)
            val paid=transfers.filter{it.paid>0L}
            val confirmed=paid.takeIf{it.isNotEmpty() && it.all{t->t.confirmedAt!=null}}?.maxOf{requireNotNull(it.confirmedAt)}
            val status=when {
                cash.paid==0L->Status.UNPAID
                cash.paid==cash.planned->Status.FULL
                else->Status.PARTIAL
            }
            Record("daily:"+d.date,d.date,d.date,1L,status,cash.planned,cash.paid,transfers,confirmed)
        }
        if(cutoffs!=null)require(cutoffs.map{it.operation}.distinct().size==cutoffs.size &&
            cutoffs.all{it.date in start..end && it.amount>0L && it.confirmedAt>0L})
        val cumulative=cutoffs.orEmpty().map { e ->
            Record("cutoff:"+e.operation,e.date,e.start,e.businessDays,if(e.undone)Status.UNDONE else Status.FULL,
                e.amount,if(e.undone)0L else e.amount,
                listOf(Transfer(e.fromName,e.toName,e.amount,if(e.undone)0L else e.amount,e.confirmedAt)),e.confirmedAt,e)
        }
        return View((daily+cumulative).sortedWith(compareByDescending<Record>{it.date}
            .thenByDescending{it.confirmedAt ?: 0L}.thenBy{it.id}),range.days.toInt(),report?.cashCount,
            report?.days?.count{it.state=="PRE_CUTOVER"},cutoffs!=null)
    }
}
