package com.tianxian.fruit.sync

import java.time.LocalDate

/** Read-only saved settlement report, not a current or available-to-transfer balance. */
internal object DirectFinanceHistoryReport {
    data class Day(val date:String,val state:String,val revenue:Long?,val profit:Long?,val planned:Long?,val paid:Long?)
    data class Partner(val id:String,val names:Set<String>,val remaining:Long)
    data class Report(val days:List<Day>,val saved:Int,val complete:Boolean,val totals:Map<String,Long>,val partners:List<Partner>)
    private val fields=listOf("revenue","purchase","expense","profit","planned","paid")
    private fun obj(v:Any?)=v as? Map<*,*> ?: error("REPORT_OBJECT_REQUIRED")
    private fun arr(v:Any?)=v as? List<*> ?: error("REPORT_ARRAY_REQUIRED")
    private fun number(v:Any?):Long=when(v){is Long->v;is Int->v.toLong();else->error("REPORT_INTEGER_REQUIRED")}
    private fun str(v:Any?)=(v as? String)?.takeIf{it.isNotBlank()} ?: error("REPORT_TEXT_REQUIRED")
    private fun sum(values:Iterable<Long>)=values.fold(0L,Math::addExact)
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
                require(number(row["status"]) in 0..2)
                fields.forEach{amounts[it]=Math.addExact(amounts.getValue(it),v.getValue(it))}
                val people=arr(row["partners"]).map(::obj);val ids=people.map{str(it["partner_id"])};require(ids.distinct().size==ids.size)
                val residuals=people.map{p->
                    val id=str(p["partner_id"]);val name=str(p["name"]);val balance=number(p["balance"]);val sent=number(p["sent"]);val received=number(p["received"]);val remaining=number(p["remaining"])
                    require(sent>=0 && received>=0 && Math.subtractExact(Math.addExact(balance,sent),received)==remaining)
                    names.getOrPut(id){linkedSetOf()}.add(name);balances[id]=Math.addExact(balances[id]?:0L,remaining)
                    remaining
                }
                require(sum(residuals) in -1L..1L)
                require(sum(people.map{number(it["sent"])})==v.getValue("paid") && sum(people.map{number(it["received"])})==v.getValue("paid"))
                Day(day,state,v.getValue("revenue"),v.getValue("profit"),v.getValue("planned"),v.getValue("paid"))
            }
        }
        val totals=obj(raw["saved_subtotal"]);require(totals.keys==fields.toSet() && fields.all{number(totals[it])==amounts.getValue(it)})
        require(number(raw["saved_count"])==saved.toLong() && raw["complete"]==(saved.toLong()==count))
        return Report(days,saved,saved.toLong()==count,amounts,balances.map{(id,amount)->Partner(id,names.getValue(id).toSet(),amount)})
    }
}
