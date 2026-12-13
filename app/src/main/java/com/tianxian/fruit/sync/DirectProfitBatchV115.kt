package com.tianxian.fruit.sync

import java.math.BigDecimal
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Integer-cent parity with the original per-partner net-positive batch policy. */
internal object DirectProfitBatchV115 {
    data class Item(val date:String,val partner:String,val name:String,val amount:Long) {
        fun local():Map<String,Any?> = mapOf("date" to date,"partner" to partner,"name" to name,"amount" to amount)
    }
    data class Preview(val scope:DirectBusinessV115.Scope,val start:String,val end:String,val partners:List<String>,
        val net:Map<String,Long>,val items:List<Item>,val total:Long,val missing:List<String>,val ready:Boolean,val expected:String?)
    private fun obj(v:Any?)=v as? Map<*,*> ?: error("PROFIT_BATCH_OBJECT")
    private fun arr(v:Any?)=v as? List<*> ?: error("PROFIT_BATCH_ARRAY")
    private fun str(v:Any?)=v as? String ?: error("PROFIT_BATCH_TEXT")
    private fun num(v:Any?):Long=when(v){is Long->v;is Int->v.toLong();else->error("PROFIT_BATCH_INTEGER")}
    private fun date(v:Any?)=str(v).also{require(LocalDate.parse(it).toString()==it)}
    private fun id(v:Any?)=str(v).also{require(it.toLongOrNull()?.let{n->n>0 && n.toString()==it}==true)}
    private fun token(v:Any?)=str(v).also{require(it.matches(Regex("[0-9a-f]{64}")))}
    private fun uuid(v:Any?)=str(v).also{require(UUID.fromString(it).toString()==it)}
    private fun add(a:Long,b:Long)=Math.addExact(a,b)
    private fun selection(v:List<String>)=v.map(::id).sorted().also{require(it.size in 1..100 && it.distinct().size==it.size)}
    private fun dates(scope:DirectBusinessV115.Scope,start:String,end:String) {
        require(date(start)<=date(end) && end<=scope.day && ChronoUnit.DAYS.between(LocalDate.parse(start),LocalDate.parse(end)) in 0..30)
    }
    private fun nativeFen(v:Any?):Long {
        require(v is Number || v is String)
        return BigDecimal(v.toString()).movePointRight(2).longValueExact()
    }
    fun parse(scope:DirectBusinessV115.Scope,start:String,end:String,partners:List<String>,raw:Map<*,*>):Preview {
        dates(scope,start,end);val selected=selection(partners)
        require(num(raw["protocol"])==115L && raw["book_id"]==scope.book && raw["day"]==scope.day &&
            raw["start"]==start && raw["end"]==end && raw["identity_kind"]=="NATIVE_PARTNER_ID" && raw["all_devices_synced"]==false)
        val net=selected.associateWith{0L}.toMutableMap();val keys=mutableSetOf<Pair<String,String>>()
        val pending=arr(raw["rows"]).map { v->
            val r=obj(v);val d=date(r["date"]);val p=id(r["partner_id"]);val name=str(r["name"]);val a=num(r["pending"])
            require(d in start..end && p in selected && keys.add(d to p) && name.isNotBlank() &&
                Math.subtractExact(num(r["earned"]),num(r["settled"]))==a)
            net[p]=add(net.getValue(p),a);Item(d,p,name,a)
        }
        require(obj(raw["net"]).entries.associate{id(it.key) to num(it.value)}==net)
        val payable=net.filterValues{it>0}.keys.sorted()
        require(arr(raw["payable"]).map(::id)==payable)
        val items=arr(raw["items"]).map{v->val r=obj(v);Item(date(r["profit_date"]),id(r["partner_id"]),str(r["partner_name"]),num(r["profit_amount"]))}
        require(items==pending.filter{it.partner in payable && it.amount!=0L})
        val total=items.fold(0L){sum,i->add(sum,i.amount)};require(total==num(raw["total"]) && total>=0)
        val missing=arr(raw["missing_days"]).map(::date);require(missing.distinct().size==missing.size && missing.all{it in start..end})
        require(raw["complete"]==missing.isEmpty())
        val ready=raw["can_commit"] as? Boolean ?: error("PROFIT_BATCH_BOOLEAN")
        require(raw["state"]==(if(ready)"PREVIEW_READY" else if(missing.isEmpty())"PREVIEW_ONLY" else "BLOCKED"))
        val expected=if(ready){require(missing.isEmpty() && total>0);token(raw["expected"])}else{require(raw["expected"]==null);null}
        return Preview(scope,start,end,selected,net.toMap(),items,total,missing,ready,expected)
    }
    fun command(p:Preview,operation:String=UUID.randomUUID().toString()):DirectBusinessV115.Pending {
        require(p.ready && p.expected!=null && p.total>0 && p.missing.isEmpty())
        return DirectBusinessV115.Pending(p.scope,"/finance/profit-batch/commit",uuid(operation),"profit_batch",p.scope.body()+mapOf(
            "operation_id" to operation,"start" to p.start,"end" to p.end,"partners" to p.partners,
            "expected" to p.expected,"note" to "","accept_server_revision" to true,
            "local_total" to p.total,"local_items" to p.items.map{it.local()}))
    }
    private fun localItems(body:Map<*,*>):List<Item> = arr(body["local_items"]).map{v->
        val r=obj(v);Item(date(r["date"]),id(r["partner"]),str(r["name"]),num(r["amount"]))
    }
    fun verifyCommand(scope:DirectBusinessV115.Scope,b:Map<String,Any?>) {
        require(b.keys==scope.body().keys+setOf("operation_id","start","end","partners","expected","note","accept_server_revision","local_total","local_items"))
        val start=date(b["start"]);val end=date(b["end"]);dates(scope,start,end);token(b["expected"])
        val selected=selection(arr(b["partners"]).map(::str));require(arr(b["partners"])==selected && b["accept_server_revision"]==true && str(b["note"]).length<=256)
        val items=localItems(b);require(items.isNotEmpty() && items.map{it.date to it.partner}.distinct().size==items.size &&
            items.all{it.date in start..end && it.partner in selected && it.name.isNotBlank() && it.amount!=0L})
        require(items.groupBy{it.partner}.values.all{it.fold(0L){s,i->add(s,i.amount)}>0})
        require(items.fold(0L){s,i->add(s,i.amount)}==num(b["local_total"]) && num(b["local_total"])>0)
    }
    fun verifyResult(current:DirectBusinessV115.Scope,p:DirectBusinessV115.Pending,r:Map<*,*>) {
        require(p.kind=="profit_batch" && DirectBusinessV115.canRecover(current,p))
        val b=p.body;verifyCommand(p.scope,b)
        require(r["status"]=="committed" && num(r["protocol"])==115L && r["kind"]=="profit_batch" &&
            r["book_id"]==p.scope.book && r["day"]==p.scope.day && r["device_id"]==p.scope.device &&
            r["operation_id"]==p.operationId && r["expected"]==b["expected"] && r["partners"]==b["partners"] &&
            r["start"]==b["start"] && r["end"]==b["end"] && num(r["total"])==num(b["local_total"]))
        val output=arr(r["output_events"]).map(::obj);val ids=output.map{uuid(it["sync_id"])}
        require(ids.distinct().size==ids.size && output.all{num(it["row_version"])==1L && num(it["cursor"])>0 && it["operation"]=="UPSERT"})
        val parent=output.single{it["table_name"]=="profit_settlement_batch"}
        require(parent["sync_id"]==p.operationId)
        val batch=num(r["batch_id"]);val bp=obj(parent["payload"])
        require(batch>0 && num(bp["id"])==batch && bp["settlement_date"]==p.scope.day &&
            bp["period_start"]==b["start"] && bp["period_end"]==b["end"] && bp["note"]==b["note"] && nativeFen(bp["total_amount"])==num(b["local_total"]))
        val items=output.filter{it["table_name"]=="profit_settlement_item"}.map{event->
            val x=obj(event["payload"]);require(num(x["batch_id"])==batch && num(x["id"])>0)
            Item(date(x["profit_date"]),id(num(x["partner_id"]).toString()),str(x["partner_name"]),nativeFen(x["profit_amount"]))
        }
        require(output.size==items.size+1 && num(r["item_count"])==items.size.toLong() &&
            items.sortedWith(compareBy({it.date},{it.partner}))==localItems(b).sortedWith(compareBy({it.date},{it.partner})))
    }
}
