package com.tianxian.fruit.sync

import java.time.LocalDate

/** Verified saved daily settlement only. Missing dates are not zero.
 * Never use the reported subtotal or the daily-only checkpoint trace to
 * generate actual cumulative payments: standalone transfers and pre-window
 * balances are not part of this endpoint.
 */
internal object DirectFinanceHistoryReport {
    data class Person(
        val id:String,val name:String,val purchase:Long,val expense:Long,
        val revenue:Long,val profit:Long,val shouldKeep:Long,val balance:Long,
        val sent:Long,val received:Long,val remaining:Long
    )
    data class Day(val date:String,val state:String,val revenue:Long?,val profit:Long?,
        val planned:Long?,val paid:Long?,val purchase:Long?=null,val expense:Long?=null,
        val status:Long?=null,val people:List<Person> = emptyList())
    data class Partner(val id:String,val names:Set<String>,val remaining:Long)
    data class Report(val days:List<Day>,val saved:Int,val complete:Boolean,val totals:Map<String,Long>,val partners:List<Partner>)
    /** Native daily settlement has a clear checkpoint when a nonzero partner
     * balance was fully cleared. It resets preceding daily carry, rather than
     * summing historical debts again. This is a DAILY-only trace, not a fund
     * balance. Unknown days or missing partners break continuity.
     */
    data class Checkpoint(val id:String,val names:Set<String>,val clearedOn:String?,val through:String?,val dailyCarry:Long?)
    private val fields=listOf("revenue","purchase","expense","profit","planned","paid")
    private fun obj(v:Any?)=v as? Map<*,*> ?: error("REPORT_OBJECT_REQUIRED")
    private fun arr(v:Any?)=v as? List<*> ?: error("REPORT_ARRAY_REQUIRED")
    private fun number(v:Any?):Long=when(v){is Long->v;is Int->v.toLong();else->error("REPORT_INTEGER_REQUIRED")}
    private fun str(v:Any?)=(v as? String)?.takeIf{it.isNotBlank()} ?: error("REPORT_TEXT_REQUIRED")
    private fun sum(values:Iterable<Long>)=values.fold(0L,Math::addExact)
    fun checkpoints(report:Report):List<Checkpoint> = report.partners.map { partner ->
        var clear:String?=null
        var through:String?=null
        var carry:Long?=null
        for(day in report.days) {
            val p=day.people.singleOrNull { it.id==partner.id }
            if(day.state!="SAVED" || p==null) {
                clear=null;through=null;carry=null
                continue
            }
            // Same cent-level rule as the native buildPartnerFundLedger:
            // a fully settled day contributes zero residual; a partner with
            // nonzero original balance and an actual clearing is a reset.
            val residual=if(day.status==1L) 0L else p.remaining
            val cleared=p.balance!=0L && (day.status==1L ||
                ((p.sent>0L || p.received>0L) && residual==0L))
            if(cleared) { clear=day.date;carry=0L }
            else carry=carry?.let { Math.addExact(it,residual) }
            through=day.date
        }
        Checkpoint(partner.id,partner.names,clear,through,carry)
    }
    fun parse(scope:DirectBusinessV115.Scope,start:String,end:String,raw:Map<*,*>):Report {
        require(raw["book_id"]==scope.book && raw["day"]==scope.day && raw["start"]==start && raw["end"]==end)
        val a=LocalDate.parse(start);val b=LocalDate.parse(end)
        require(a.toString()==start && b.toString()==end && a<=b && b<LocalDate.parse(scope.day))
        val count=java.time.temporal.ChronoUnit.DAYS.between(a,b)+1;require(count in 1..31)
        val rows=arr(raw["days"]).map(::obj);require(rows.size.toLong()==count && number(raw["requested_count"])==count)
        val amounts=fields.associateWith{0L}.toMutableMap();val names=linkedMapOf<String,MutableSet<String>>();val balances=linkedMapOf<String,Long>()
        var saved=0
        val days=rows.mapIndexed { index,row ->
            val day=a.plusDays(index.toLong()).toString();require(row["day"]==day)
            val state=str(row["state"])
            if(state!="SAVED") {
                require(state in setOf("PRE_CUTOVER","NO_SAVED_SETTLEMENT") && row.keys==setOf("day","state"))
                Day(day,state,null,null,null,null)
            } else {
                saved++
                val v=fields.associateWith{number(row[it])}
                require(v.filterKeys{it!="profit"}.values.all{it>=0} && v.getValue("paid")<=v.getValue("planned"))
                val status=number(row["status"])
                val planned=v.getValue("planned");val paid=v.getValue("paid")
                require(status==when { paid==0L->0L;paid==planned->1L;else->2L } || (planned==0L && status==1L))
                fields.forEach{amounts[it]=Math.addExact(amounts.getValue(it),v.getValue(it))}
                val people=arr(row["partners"]).map(::obj);val ids=people.map{str(it["partner_id"])};require(ids.distinct().size==ids.size)
                val persons=people.map{p->
                    val id=str(p["partner_id"]);val name=str(p["name"])
                    val purchase=number(p["purchase_paid"]);val expense=number(p["expense_paid"])
                    val revenue=number(p["revenue_received"]);val profit=number(p["profit_share"])
                    val keep=number(p["should_keep"]);val balance=number(p["balance"])
                    val sent=number(p["sent"]);val received=number(p["received"]);val remaining=number(p["remaining"])
                    require(listOf(purchase,expense,revenue,sent,received).all{it>=0})
                    require(Math.addExact(Math.addExact(purchase,expense),profit)==keep)
                    require(Math.subtractExact(keep,revenue)==balance)
                    require(Math.subtractExact(Math.addExact(balance,sent),received)==remaining)
                    names.getOrPut(id){linkedSetOf()}.add(name);balances[id]=Math.addExact(balances[id]?:0L,remaining)
                    Person(id,name,purchase,expense,revenue,profit,keep,balance,sent,received,remaining)
                }
                require(sum(persons.map{it.balance}) in -1L..1L && sum(persons.map{it.remaining}) in -1L..1L)
                require(sum(persons.map{it.sent})==paid && sum(persons.map{it.received})==paid)
                require(sum(persons.map{it.purchase})==v.getValue("purchase") &&
                    sum(persons.map{it.expense})==v.getValue("expense") &&
                    sum(persons.map{it.revenue})==v.getValue("revenue"))
                Day(day,state,v.getValue("revenue"),v.getValue("profit"),planned,paid,
                    v.getValue("purchase"),v.getValue("expense"),status,persons)
            }
        }
        val totals=obj(raw["saved_subtotal"]);require(totals.keys==fields.toSet() && fields.all{number(totals[it])==amounts.getValue(it)})
        require(number(raw["saved_count"])==saved.toLong() && raw["complete"]==(saved.toLong()==count))
        return Report(days,saved,saved.toLong()==count,amounts,balances.map{(id,amount)->Partner(id,names.getValue(id).toSet(),amount)})
    }
}
