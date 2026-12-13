package com.tianxian.fruit.sync

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Read-only history and undo preview. No local finance mutation. */
internal object DirectCutoffHistoryV115 {
    data class Entry(val operation:String,val undone:Boolean,val date:String,val from:String,
        val to:String,val focus:String,val fromName:String,val toName:String,val amount:Long,
        val start:String,val businessDays:Long,val confirmedAt:Long,val undoOperation:String?)
    data class UndoCheck(val ready:Boolean,val reason:String?,val scope:DirectBusinessV115.Scope,
        val entry:Entry,val expectedToken:String?)
    private fun obj(v:Any?)=v as? Map<*,*> ?: error("CUTOFF_HISTORY_OBJECT")
    private fun str(v:Any?)=(v as? String)?.takeIf{it.isNotBlank()} ?: error("CUTOFF_HISTORY_TEXT")
    private fun num(v:Any?):Long=when(v){is Long->v;is Int->v.toLong();else->error("CUTOFF_HISTORY_INTEGER")}
    private fun uuid(v:Any?)=str(v).also{require(UUID.fromString(it).toString()==it)}
    private fun day(v:Any?)=str(v).also{require(LocalDate.parse(it).toString()==it)}
    private fun id(v:Any?)=str(v).also{require(it.toLongOrNull()?.let{n->n>0 && n.toString()==it}==true)}
    private fun scope(s:DirectBusinessV115.Scope,r:Map<*,*>) {
        require(num(r["protocol"])==115L && r["book_id"]==s.book && r["day"]==s.day && r["can_settle"]==false)
    }
    private fun transfer(op:String,undone:Boolean,undoOp:String?,t:Map<*,*>):Entry {
        require(num(t["settlement_id"])==0L && t["settlement_kind"]=="CUTOFF_CENTER" && t["batch_key"]==op)
        val d=day(t["date"]);val start=day(t["range_start_date"]);require(start<=d && t["range_end_date"]==d)
        val days=num(t["business_day_count"]);require(days in 1..(ChronoUnit.DAYS.between(LocalDate.parse(start),LocalDate.parse(d))+1))
        val from=id(t["from_partner_id"]);val to=id(t["to_partner_id"]);val focus=id(t["focus_partner_id"])
        require(from!=to && focus in setOf(from,to))
        val amount=num(t["amount_fen"]);require(amount>0 && num(t["settled_fen"])==amount)
        val at=num(t["confirmed_at"]);require(at>0 && (undoOp!=null)==undone && undoOp!=op)
        return Entry(op,undone,d,from,to,focus,str(t["from_partner_name"]),str(t["to_partner_name"]),
            amount,start,days,at,undoOp)
    }
    fun parse(s:DirectBusinessV115.Scope,start:String,end:String,r:Map<*,*>):List<Entry> {
        scope(s,r)
        require(day(start)<=day(end) && end<=s.day && ChronoUnit.DAYS.between(LocalDate.parse(start),LocalDate.parse(end)) in 0..30)
        require(r["start"]==start && r["end"]==end && r["can_undo"]==false)
        val rows=r["entries"] as? List<*> ?: error("CUTOFF_HISTORY_ARRAY")
        require(rows.size<=50000)
        return rows.map { v ->
            val row=obj(v);val op=uuid(row["operation_id"]);val state=str(row["state"])
            require(state in setOf("RECORDED","UNDONE"))
            transfer(op,state=="UNDONE",row["undo_operation_id"]?.let(::uuid),obj(row["transfer"])).also {
                require(it.date in start..end)
            }
        }.also { entries->
            val allIds=entries.flatMap{listOfNotNull(it.operation,it.undoOperation)}
            require(allIds.distinct().size==allIds.size)
        }
    }
    fun undoCheck(s:DirectBusinessV115.Scope,entry:Entry,r:Map<*,*>):UndoCheck {
        scope(s,r);require(!entry.undone && entry.date==s.day && r["target_operation_id"]==entry.operation)
        val ready=r["can_undo"] as? Boolean ?: error("CUTOFF_UNDO_BOOLEAN")
        if(!ready) {
            require(r["state"]=="BLOCKED" && r["expected"]==null && r["transfer"]==null)
            return UndoCheck(false,str(r["reason"]),s,entry,null)
        }
        require(r["state"]=="PREVIEW_READY" && r["reason"]==null &&
            str(r["expected"]).matches(Regex("[0-9a-f]{64}")))
        require(transfer(entry.operation,false,null,obj(r["transfer"]))==entry)
        return UndoCheck(true,null,s,entry,str(r["expected"]))
    }
}
