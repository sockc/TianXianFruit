package com.tianxian.fruit.sync

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Strict read-only report adapter. Current operations and saved allocations
 * may refer to different revisions; never substitute one for the other. */
internal object DirectUnifiedReportV115 {
    val fields=listOf("revenue","own_revenue","shared_revenue","purchase","expense","opening","closing","profit","customers")
    data class Location(val book:String,val id:String,val name:String?,val shared:Boolean,val revenue:Long,
        val expense:Long,val customers:Long,val records:Long,val days:Long) {
        val label:String get()=(name ?: "位置 "+id.takeLast(8))+(if(shared)" · 共享 "+book.takeLast(6) else "")
    }
    data class Allocation(val id:String,val name:String,val amount:Long,val days:Long,val ratio:Long?=null)
    data class CashPerson(val id:String,val name:String,val purchase:Long,val expense:Long,val revenue:Long,val share:Long,val balance:Long,val remaining:Long)
    data class Cash(val revenue:Long,val purchase:Long,val expense:Long,val profit:Long,val planned:Long,val paid:Long,val transfers:List<Transfer>,val people:List<CashPerson>)
    data class Transfer(val from:String,val to:String,val amount:Long,val paid:Long,val confirmedAt:Long?=null)
    data class Day(val date:String,val state:String,val totals:Map<String,Long>?,val locations:List<Location>,
        val allocations:List<Allocation>?,val cash:Cash?)
    data class Report(val start:String,val end:String,val days:List<Day>,val totals:Map<String,Long>,
        val locations:List<Location>,val allocations:List<Allocation>,val operatingCount:Int,val allocationCount:Int,val cashCount:Int,val effectiveDay:String?=null)
    private fun obj(v:Any?)=v as? Map<*,*> ?: error("REPORT_OBJECT")
    private fun arr(v:Any?)=v as? List<*> ?: error("REPORT_ARRAY")
    private fun str(v:Any?)=(v as? String)?.takeIf{it.isNotBlank()} ?: error("REPORT_TEXT")
    private fun num(v:Any?):Long=when(v){is Long->v;is Int->v.toLong();else->error("REPORT_INTEGER")}
    private fun pos(v:Any?)=num(v).also{require(it>=0)}
    private fun id(v:Any?)=str(v).also{require(it.toLongOrNull()?.let{n->n>0 && n.toString()==it}==true)}
    private fun date(v:Any?)=str(v).also{require(LocalDate.parse(it).toString()==it)}
    private fun sum(values:Iterable<Long>)=values.fold(0L){s,v->Math.addExact(s,v)}
    private fun totals(x:Map<*,*>)=fields.associateWith{if(it=="profit")num(x[it]) else pos(x[it])}.also{v->
        require(v.getValue("revenue")==sum(listOf(v.getValue("own_revenue"),v.getValue("shared_revenue"))))
        require(v.getValue("profit")==sum(listOf(v.getValue("revenue"),v.getValue("closing"),-v.getValue("opening"),-v.getValue("purchase"),-v.getValue("expense"))))
    }
    private fun location(x:Map<*,*>,scope:DirectBusinessV115.Scope,period:Boolean):Location {
        val book=str(x["source_book"]);val shared=x["shared"] as? Boolean ?: error("REPORT_SHARED")
        require(shared==(book!=scope.book))
        val customers=pos(x["customers"]);require(!shared || customers==0L)
        val records=pos(x["records"]);val days=if(period)pos(x["business_days"]) else 1L
        require(records>0 && days in 1..records)
        return Location(book,str(x["location_id"]),x["name"]?.let(::str),shared,pos(x["revenue"]),pos(x["expense"]),customers,records,days)
    }
    private fun locations(v:Any?,scope:DirectBusinessV115.Scope,period:Boolean)=arr(v).map{location(obj(it),scope,period)}.also{
        require(it.map{l->l.book to l.id}.distinct().size==it.size)
    }
    private fun checkLocations(t:Map<String,Long>,ls:List<Location>) {
        require(sum(ls.map{it.revenue})==t["revenue"] && sum(ls.filter{it.shared}.map{it.revenue})==t["shared_revenue"] &&
            sum(ls.map{it.expense})==t["expense"] && sum(ls.map{it.customers})==t["customers"])
    }
    private fun cash(x:Map<*,*>,d:String):Cash {
        require(x["state"]=="SAVED" && x["day"]==d)
        val people=arr(x["partners"]).map(::obj);val ids=people.map{id(it["partner_id"])}
        require(ids.isNotEmpty() && ids.distinct().size==ids.size)
        val transfers=arr(x["transfers"]).map{v->val t=obj(v);val a=pos(t["amount"]);val p=pos(t["paid"])
            val f=id(t["from_partner_id"]);val to=id(t["to_partner_id"])
            require(f!=to && f in ids && to in ids && a>0 && p<=a)
            val at=t["confirmed_at"]?.let{runCatching{num(it).takeIf{n->n>0 && p>0}}.getOrNull()}
            Transfer(f,to,a,p,at)}
        val planned=pos(x["planned"]);val paid=pos(x["paid"])
        require(sum(transfers.map{it.amount})==planned && sum(transfers.map{it.paid})==paid)
        val revenue=pos(x["revenue"]);val purchase=pos(x["purchase"]);val expense=pos(x["expense"]);val profit=num(x["profit"])
        require(sum(people.map{pos(it["revenue_received"])})==revenue && sum(people.map{pos(it["purchase_paid"])})==purchase &&
            sum(people.map{pos(it["expense_paid"])})==expense && sum(people.map{num(it["profit_share"])})==profit)
        val detail=people.map{p->val pid=id(p["partner_id"])
            val sent=sum(transfers.filter{it.from==pid}.map{it.paid});val received=sum(transfers.filter{it.to==pid}.map{it.paid})
            val pur=pos(p["purchase_paid"]);val exp=pos(p["expense_paid"]);val rev=pos(p["revenue_received"]);val share=num(p["profit_share"])
            val bal=num(p["balance"]);val rem=num(p["remaining"])
            require(sent==pos(p["sent"]) && received==pos(p["received"]) &&
                num(p["should_keep"])==sum(listOf(pur,exp,share)) && bal==sum(listOf(pur,exp,share,-rev)) &&
                rem==sum(listOf(bal,sent,-received)))
            CashPerson(pid,str(p["name"]),pur,exp,rev,share,bal,rem)
        }
        return Cash(revenue,purchase,expense,profit,planned,paid,transfers,detail)
    }
    fun parse(scope:DirectBusinessV115.Scope,start:String,end:String,raw:Map<*,*>):Report {
        val a=LocalDate.parse(date(start));val b=LocalDate.parse(date(end));val length=ChronoUnit.DAYS.between(a,b)+1
        require(length in 1..31 && end<=scope.day && num(raw["protocol"])==115L && raw["book_id"]==scope.book &&
            raw["day"]==scope.day && raw["start"]==start && raw["end"]==end && raw["can_settle"]==false && raw["all_devices_synced"]==false)
        val cutover=date(raw["effective_day"]);require(cutover<=scope.day)
        val rows=arr(raw["days"]);require(rows.size.toLong()==length)
        val days=rows.mapIndexed{i,v->
            val x=obj(v);val d=date(x["day"]);require(d==a.plusDays(i.toLong()).toString())
            val state=str(x["operating_state"]);val op=x["operating"]?.let(::obj)
            require(state in setOf("PRE_CUTOVER","MISSING","CURRENT_SERVER","COMMITTED_PROFIT","COMMITTED_CASH"))
            require((state=="PRE_CUTOVER")== (d<cutover) && (op==null)==(state in setOf("PRE_CUTOVER","MISSING")))
            require(state!="CURRENT_SERVER" || d==scope.day)
            val t=op?.let(::totals);val ls=op?.let{locations(it["locations"],scope,false)}?:emptyList()
            if(t!=null)checkLocations(t,ls)
            val alloc=x["allocations"]?.let(::arr)?.map{r->val p=obj(r);require(p["date"]==d)
                Allocation(id(p["partner_id"]),str(p["name"]),num(p["earned"]),1,pos(p["milli_percent"]).also{require(it<=100000)})}
            if(alloc!=null)require(alloc.isNotEmpty() && alloc.map{it.id}.distinct().size==alloc.size && sum(alloc.map{requireNotNull(it.ratio)})==100000L)
            val c=x["cash"]?.let{cash(obj(it),d)}
            if(state=="PRE_CUTOVER")require(alloc==null && c==null)
            if(state=="COMMITTED_CASH")require(c!=null && t!=null && c.revenue==t["revenue"] && c.purchase==t["purchase"] && c.expense==t["expense"] && c.profit==t["profit"])
            if(state in setOf("COMMITTED_PROFIT","COMMITTED_CASH") && alloc!=null)require(sum(alloc.map{it.amount})==t?.get("profit"))
            if(c!=null && alloc!=null)require(sum(alloc.map{it.amount})==c.profit)
            Day(d,state,t,ls,alloc,c)
        }
        val t=totals(obj(raw["operating_subtotal"]));require(fields.all{k->sum(days.mapNotNull{it.totals?.get(k)})==t[k]})
        val count=days.count{it.totals!=null};val allocationCount=days.count{it.allocations!=null};val cashCount=days.count{it.cash!=null}
        require(num(raw["operating_count"])==count.toLong() && num(raw["allocation_count"])==allocationCount.toLong() &&
            num(raw["cash_count"])==cashCount.toLong() && raw["complete"]==(count==days.size))
        val rank=locations(raw["locations"],scope,true);checkLocations(t,rank)
        val grouped=days.flatMap{it.locations}.groupBy{it.book to it.id}
        require(rank.map{it.book to it.id}.toSet()==grouped.keys)
        rank.forEach{l->val list=grouped.getValue(l.book to l.id)
            require(list.all{it.name==l.name && it.shared==l.shared} && l.revenue==sum(list.map{it.revenue}) &&
                l.expense==sum(list.map{it.expense}) && l.customers==sum(list.map{it.customers}) &&
                l.records==sum(list.map{it.records}) && l.days==list.size.toLong())}
        require(rank.zipWithNext().all{(x,y)->x.revenue>=y.revenue})
        val allocations=arr(raw["actual_allocations"]).map{v->val p=obj(v);Allocation(id(p["partner_id"]),str(p["name"]),num(p["allocated"]),pos(p["days"]))}
        val byPerson=days.flatMap{it.allocations.orEmpty()}.groupBy{it.id}
        require(allocations.map{it.id}.distinct().size==allocations.size && allocations.map{it.id}.toSet()==byPerson.keys)
        allocations.forEach{p->val list=byPerson.getValue(p.id);require(p.days==list.size.toLong() && p.amount==sum(list.map{it.amount}) && p.name==list.last().name)}
        return Report(start,end,days,t,rank,allocations,count,allocationCount,cashCount,cutover)
    }
}
