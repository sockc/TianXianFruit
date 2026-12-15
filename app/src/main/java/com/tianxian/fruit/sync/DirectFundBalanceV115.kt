package com.tianxian.fruit.sync

import java.math.BigInteger
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** RC5D: strict adapter for the read-only RC5C5 server snapshot.
 * A complete daily evidence list is NOT a transferable funds balance.
 * Never fall back to native totals for a DIRECT ledger.
 */
internal object DirectFundBalanceV115 {
    data class Person(val id: String, val name: String, val residual: Long,
        val dailySent: Long, val dailyReceived: Long, val standaloneSent: Long,
        val standaloneReceived: Long, val cleared: Boolean, val savedBalance: Long? = null)
    data class Operating(val purchase:Long,val expense:Long,val revenue:Long,val profit:Long,
        val opening:Long,val closing:Long,val ownRevenue:Long,val sharedRevenue:Long)
    data class PersonalOperating(val id:String,val purchase:Long,val expense:Long,val revenue:Long,
        val profit:Long,val balance:Long)
    data class Day(val date: String, val state: String, val people: List<Person>?,
        val ratioSource: String?,val operating:Operating?=null,val personalOperating:List<PersonalOperating>?=null)
    data class Transfer(val focus: String, val from: String, val to: String, val amount: Long)
    data class TransferPlan(val transfers: List<Transfer>, val total: Long)
    data class DisplayWindow(val rangeStart:String?,val businessDays:Long,val lastCheckpoint:String?,
        val executedSinceCheckpoint:Long,val totalSent:Long,val totalReceived:Long,
        val verifiedSharedDays:Long?=null,val verifiedCombinedDays:Long?=null)
    data class DisplayHistory(val days:Map<String,Map<String,Long>>,val windows:Map<String,DisplayWindow>)
    data class LegacyTransfer(val id:String,val kind:String,val from:String,val to:String,val amount:Long,val confirmedAt:Long?)
    data class LegacyDay(val day:Day,val balances:Map<String,Long>,val totals:Map<String,Long>?,val transfers:List<LegacyTransfer> = emptyList())
    data class LegacyDisplay(val firstActivity:String?,val basis:String,val days:Map<String,LegacyDay>)
    data class Result(val through: String, val balances: Map<String, Long>?,
        val center: String?, val blockedDay: String?, val reason: String?,
        val days: List<Day>, val guardedCount: Int, val openingDefaultRuleCount: Int,
        val transferPlan: TransferPlan? = null, val openingBasis:String?=null, val effectiveDay:String?=null,
        val displayHistory:DisplayHistory?=null,val legacyDisplay:LegacyDisplay?=null)
    /** Supplement display only: match saved snapshot to independently validated fund evidence.
     * Never derive a cumulative balance or finance write proof here. */
    fun savedDetail(day:Day,person:Person,report:DirectFinanceHistoryReport.Report?):DirectFinanceHistoryReport.Person? {
        if(day.state!="VERIFIED_SAVED" || person.savedBalance==null || report==null)return null
        val row=report.days.singleOrNull{it.date==day.date && it.state=="SAVED"} ?: return null
        val detail=row.people.singleOrNull{it.id==person.id} ?: return null
        return detail.takeIf {
            it.balance==person.savedBalance && it.sent==person.dailySent && it.received==person.dailyReceived &&
                (if(row.status==1L) 0L else it.remaining)==person.residual
        }
    }
    // Guarded archive/current raw evidence retains these fields. Older
    // responses and ordinary saved/current-cash rows may not supply them.
    private fun operating(row:Map<*,*>,state:String):Operating? {
        if(state !in setOf("CURRENT_RAW_PREVIEW","GUARDED_HISTORY_AS_OF"))return null
        val fields=listOf("purchase","expense","revenue","profit","opening","closing","own_revenue","shared_revenue")
        if(fields.none{row.containsKey(it)})return null
        require(fields.all{row.containsKey(it)})
        val v=Operating(nonneg(row["purchase"]),nonneg(row["expense"]),nonneg(row["revenue"]),num(row["profit"]),
            nonneg(row["opening"]),nonneg(row["closing"]),nonneg(row["own_revenue"]),nonneg(row["shared_revenue"]))
        fun sum(values:Iterable<Long>)=values.fold(0L,Math::addExact)
        require(sum(listOf(v.ownRevenue,v.sharedRevenue))==v.revenue &&
            sum(listOf(v.revenue,v.closing,-v.opening,-v.purchase,-v.expense))==v.profit)
        val people=arr(row["people"]).map(::obj)
        require(people.isNotEmpty())
        for(p in people) {
            val buy=nonneg(p["purchase_paid"]);val expense=nonneg(p["expense_paid"])
            val revenue=nonneg(p["revenue_received"]);val share=num(p["profit_share"])
            require(sum(listOf(buy,expense,share))==num(p["should_keep"]) &&
                Math.subtractExact(num(p["should_keep"]),revenue)==num(p["raw_balance"]))
        }
        for((field,total) in listOf("purchase_paid" to v.purchase,"expense_paid" to v.expense,
            "revenue_received" to v.revenue,"profit_share" to v.profit))
            require(sum(people.map{num(it[field])})==total)
        require(sum(people.map{num(it["raw_balance"])})==Math.subtractExact(v.closing,v.opening))
        return v
    }
    // Optional same-transaction display extension. Fail closed on malformed
    // evidence without affecting the existing validated balance or preflight.
    private fun displayHistory(value:Any?,start:String,end:String,effective:String,
        basis:String,center:String,balances:Map<String,Long>):DisplayHistory? {
        if(value==null)return null
        val x=obj(value)
        require(x["through"]==end && x["opening_basis"]==basis && x["center_partner_id"]==center &&
            x["can_settle"]==false && x["count_policy"]=="NATIVE_BUSINESS_OR_FINANCIAL_ACTIVITY")
        fun checkedBalances(v:Any?):Map<String,Long> {
            val map=obj(v).entries.associate{id(it.key) to num(it.value)}
            require(map.keys==balances.keys && map.values.fold(BigInteger.ZERO){s,n->s+BigInteger.valueOf(n)}==BigInteger.ZERO)
            return map
        }
        val rows=arr(x["days"])
        val dates=generateSequence(LocalDate.parse(maxOf(start,effective))){it.plusDays(1)}
            .takeWhile{it.toString()<=end}.map{it.toString()}.toList()
        require(rows.size==dates.size)
        val daily=rows.mapIndexed{i,v->val d=obj(v);require(day(d["day"])==dates[i])
            dates[i] to checkedBalances(d["balances"])}.toMap()
        require(daily[end]==balances)
        val windows=obj(x["windows"]).entries.associate{(key,value)->
            val pid=id(key);val w=obj(value)
            val first=w["range_start"]?.let(::day);val last=w["last_checkpoint"]?.let(::day)
            val count=nonneg(w["business_days"])
            require(first==null || first<=end);require(last==null || last<=end)
            require(first==null || last==null || last<=first)
            require(if(first==null)count==0L else count<=ChronoUnit.DAYS.between(LocalDate.parse(first),LocalDate.parse(end))+1)
            val shared=w["verified_shared_business_days"]?.let(::nonneg)
            val combined=w["verified_combined_business_days"]?.let(::nonneg)
            require((shared==null)==(combined==null))
            if(shared!=null && combined!=null)require(shared<=combined &&
                (if(first==null)combined==0L else combined<=ChronoUnit.DAYS.between(LocalDate.parse(first),LocalDate.parse(end))+1))
            pid to DisplayWindow(first,count,last,nonneg(w["executed_since_checkpoint"]),nonneg(w["total_sent"]),nonneg(w["total_received"]),shared,combined)
        }
        require(windows.keys==balances.keys)
        val others=windows.filterKeys{it!=center}
        require(others.all{(id,w)->(w.rangeStart!=null)==(balances.getValue(id)!=0L)})
        val open=others.values.filter{it.rangeStart!=null}
        val cw=windows.getValue(center)
        require(cw.rangeStart==open.mapNotNull{it.rangeStart}.minOrNull())
        require(cw.lastCheckpoint==(if(open.isEmpty())end else if(open.any{it.lastCheckpoint==null})null else open.mapNotNull{it.lastCheckpoint}.minOrNull()))
        fun sum(values:Iterable<Long>)=values.fold(BigInteger.ZERO){s,n->s+BigInteger.valueOf(n)}
        require(BigInteger.valueOf(cw.executedSinceCheckpoint)==sum(others.values.map{it.executedSinceCheckpoint}))
        require(sum(windows.values.map{it.totalSent})==sum(windows.values.map{it.totalReceived}))
        return DisplayHistory(daily,windows)
    }
    /** Legacy view is bound to the independently validated server opening.
     * It can supplement old dates, never enable historical financial writes. */
    private fun legacyDisplay(value:Any?,opening:Map<*,*>,start:String,end:String,effective:String):LegacyDisplay? {
        if(value==null)return null
        val x=obj(value);val through=LocalDate.parse(effective).minusDays(1).toString()
        val basis=proof(opening["basis"]);val directory=obj(opening["balances"]).entries.associate{id(it.key) to num(it.value)}
        val center=id(opening["center_partner_id"])
        require(opening["state"]=="SERVER_SNAPSHOT_ONLY" && opening["through"]==through && center in directory &&
            x["through"]==through && x["opening_basis"]==basis && x["center_partner_id"]==center &&
            x["start"]==start && x["end"]==end && x["can_settle"]==false)
        fun sum(values:Iterable<Long>)=values.fold(0L,Math::addExact)
        fun balanced(values:Map<String,Long>)=values.values.fold(BigInteger.ZERO){s,n->s+BigInteger.valueOf(n)}==BigInteger.ZERO
        require(balanced(directory))
        val first=x["first_activity"]?.let(::day);require(first==null || first<=through)
        val list=arr(x["days"]).map{v->
            val q=obj(v);val date=day(q["day"])
            require(first!=null && date>=first && date in start..end && date<=through)
            val balances=obj(q["balances"]).entries.associate{id(it.key) to num(it.value)}
            require(balances.keys==directory.keys && balanced(balances))
            if(date==through)require(balances==directory)
            val detail=mutableListOf<PersonalOperating>()
            val people=arr(q["people"]).map{raw->
                val t=obj(raw);val pid=id(t["partner_id"]);val saved=t["saved_balance"]?.let(::num)
                t["operating"]?.let{v->
                    val z=obj(v);val buy=nonneg(z["purchase_paid"]);val expense=nonneg(z["expense_paid"])
                    val revenue=nonneg(z["revenue_received"]);val profit=num(z["profit_share"]);val balance=num(z["balance"])
                    require(saved==balance && sum(listOf(buy,expense,profit,-revenue))==balance)
                    detail.add(PersonalOperating(pid,buy,expense,revenue,profit,balance))
                }
                Person(pid,str(t["name"]),num(t["residual"]),nonneg(t["daily_sent"]),nonneg(t["daily_received"]),
                    nonneg(t["standalone_sent"]),nonneg(t["standalone_received"]),bool(t["cleared"]),saved)
            }
            require(people.map{it.id}.distinct().size==people.size && people.map{it.id}.toSet()==directory.keys)
            require(sum(people.map{it.dailySent})==sum(people.map{it.dailyReceived}) &&
                sum(people.map{it.standaloneSent})==sum(people.map{it.standaloneReceived}))
            val totals=q["operating"]?.let{v->
                val z=obj(v);val m=mapOf("purchase" to nonneg(z["purchase"]),"expense" to nonneg(z["expense"]),
                    "revenue" to nonneg(z["revenue"]),"profit" to num(z["profit"]))
                require(detail.isNotEmpty() && sum(detail.map{it.purchase})==m["purchase"] &&
                    sum(detail.map{it.expense})==m["expense"] && sum(detail.map{it.revenue})==m["revenue"] &&
                    sum(detail.map{it.profit})==m["profit"])
                m
            }
            require(totals!=null || detail.isEmpty())
            val transfers=arr(q["transfers"]).map{raw->
                val t=obj(raw);val kind=str(t["kind"]);val from=id(t["from_partner_id"]);val to=id(t["to_partner_id"])
                require(kind in setOf("DAILY","STANDALONE") && from!=to && from in directory && to in directory)
                val amount=nonneg(t["amount"]);require(amount>0)
                val at=t["confirmed_at"]?.let(::nonneg);require(at==null || at>0)
                LegacyTransfer(id(t["id"]),kind,from,to,amount,at)
            }
            require(transfers.map{it.id}.distinct().size==transfers.size)
            for(p in people) {
                fun flow(kind:String,out:Boolean)=sum(transfers.filter{it.kind==kind && (if(out)it.from==p.id else it.to==p.id)}.map{it.amount})
                require(flow("DAILY",true)==p.dailySent && flow("DAILY",false)==p.dailyReceived &&
                    flow("STANDALONE",true)==p.standaloneSent && flow("STANDALONE",false)==p.standaloneReceived)
            }
            LegacyDay(Day(date,"LEGACY_DISPLAY",people,null,personalOperating=detail.takeIf{it.isNotEmpty()}),balances,totals,transfers)
        }
        require(list.map{it.day.date}==list.map{it.day.date}.distinct().sorted())
        return LegacyDisplay(first,basis,list.associateBy{it.day.date})
    }
    fun displayDays(r:Result):List<Day> = r.days.map{d->
        if(d.state=="PRE_CUTOVER")r.legacyDisplay?.days?.get(d.date)?.day ?: d else d
    }
    private fun obj(v: Any?) = v as? Map<*, *> ?: error("FUND_OBJECT")
    private fun arr(v: Any?) = v as? List<*> ?: error("FUND_ARRAY")
    private fun str(v: Any?) = (v as? String)?.takeIf { it.isNotBlank() } ?: error("FUND_TEXT")
    private fun num(v: Any?): Long = when(v) {
        is Long -> v
        is Int -> v.toLong()
        else -> error("FUND_INTEGER")
    }
    private fun nonneg(v: Any?) = num(v).also { require(it >= 0L) }
    private fun bool(v: Any?) = v as? Boolean ?: error("FUND_BOOL")
    private fun day(v: Any?) = str(v).also { require(LocalDate.parse(it).toString() == it) }
    private fun id(v: Any?) = str(v).also { require(it.toLongOrNull()?.let { n -> n > 0 && n.toString() == it } == true) }
    private fun proof(v: Any?) = str(v).also { require(it.matches(Regex("[0-9a-f]{64}"))) }
    private val verified = setOf("VERIFIED_SAVED", "CURRENT_PREVIEW", "CURRENT_RAW_PREVIEW", "GUARDED_HISTORY_AS_OF")
    private val absent = setOf("PRE_CUTOVER", "UNSAVED_CURRENT", "UNSAVED_HISTORY")
    private val ratios = setOf("SAVED_RATIOS", "CURRENT_DEFAULT_RULES", "ZERO_PROFIT")

    /** Validate the server's center-constrained proposal against the exact
     * displayed balances. No authority token, no local writer or execution. */
    private fun plan(value: Any?, end: String, today: String, balances: Map<String, Long>?,
                     center: String?): TransferPlan? {
        // Older read-only server snapshots may lack this optional extension.
        if(value==null)return null
        val p=obj(value)
        require(p["through"]==end && p["can_settle"]==false)
        if(balances==null || end!=today) {
            require(p["state"]=="BLOCKED" && p["reason"]==
                (if(balances==null)"FUND_EVIDENCE_INCOMPLETE" else "FUND_PLAN_CURRENT_DAY_ONLY") &&
                p["center_partner_id"]==null && p["total"]==null && p["count"]==null &&
                arr(p["transfers"]).isEmpty())
            return null
        }
        require(center!=null && center in balances && p["state"]=="PREVIEW_ONLY" &&
            p["reason"]==null && p["center_partner_id"]==center)
        val expected=balances.entries.filter{it.key!=center && it.value!=0L}
            .sortedBy{it.key.toLong()}.map { (id,v)->
                Transfer(id,if(v>0)center else id,if(v>0)id else center,
                    if(v>0)v else Math.negateExact(v))
            }
        val actual=arr(p["transfers"]).map { v->
            val row=obj(v)
            Transfer(id(row["focus_partner_id"]),id(row["from_partner_id"]),
                id(row["to_partner_id"]),nonneg(row["amount"]))
        }
        require(actual==expected && num(p["count"])==actual.size.toLong())
        val total=actual.fold(0L){sum,row->Math.addExact(sum,row.amount)}
        require(num(p["total"])==total)
        return TransferPlan(actual,total)
    }

    data class CutoffCheck(val ready: Boolean,val reason:String?,val amount:Long?,
        val scope:DirectBusinessV115.Scope,val transfer:Transfer,val expectedToken:String?)
    /** Preflight may report candidate eligibility. No authorization token is
     * exposed to UI or retained; actual write requires a separate journal. */
    fun cutoffCheck(scope:DirectBusinessV115.Scope, focus:String, expected:Transfer, raw:Map<*,*>):CutoffCheck {
        require(num(raw["protocol"])==115L && raw["book_id"]==scope.book && raw["day"]==scope.day &&
            raw["focus_partner_id"]==focus && expected.focus==focus && raw["can_undo"]==false)
        val ready=bool(raw["can_settle"])
        require(raw["state"]==(if(ready)"PREVIEW_READY" else "BLOCKED"))
        val reason=raw["reason"]?.let(::str)
        require((reason==null)==ready)
        val proposal=raw["proposal"]?.let(::obj)
        if(proposal!=null)require(id(proposal["focus_partner_id"])==focus &&
            id(proposal["from_partner_id"])==expected.from && id(proposal["to_partner_id"])==expected.to &&
            nonneg(proposal["amount"])==expected.amount && expected.amount>0)
        val revision=raw["accepted_revision"]?.let(::obj)
        if(revision!=null) {
            require(revision["policy"]=="ACCEPTED_REVISION_DELTA" && revision["book_id"]==scope.book &&
                revision["day"]==scope.day && revision["focus_partner_id"]==focus &&
                revision["all_devices_synced"]==false && revision["can_settle"]==false)
            proof(revision["revision_proof"]);nonneg(revision["accepted_cursor"])
            require(nonneg(revision["amount"])==expected.amount &&
                num(revision["balance"])==(if(expected.to==focus)expected.amount else -expected.amount))
        }
        if(ready) {
            require(proposal!=null && revision!=null && raw["blocked_day"]==null)
            proof(raw["expected"])
        } else require(raw["expected"]==null)
        return CutoffCheck(ready,reason,proposal?.let{expected.amount},scope,expected,
            if(ready)proof(raw["expected"]) else null)
    }

    fun parse(scope: DirectBusinessV115.Scope, start: String, end: String, raw: Map<*, *>): Result {
        val a = LocalDate.parse(day(start)); val b = LocalDate.parse(day(end))
        val length = ChronoUnit.DAYS.between(a,b)+1
        require(length in 1..31 && end <= scope.day)
        require(num(raw["protocol"])==115L && raw["book_id"]==scope.book && raw["day"]==scope.day &&
            raw["start"]==start && raw["end"]==end && raw["identity_kind"]=="NATIVE_PARTNER_ID")
        require(raw["can_settle"]==false && raw["complete"]==false &&
            raw.containsKey("opening") && raw["opening"]==null &&
            raw.containsKey("cumulative_balance") && raw["cumulative_balance"]==null)
        val effective=day(raw["effective_day"]); require(effective<=scope.day)
        val rows=arr(raw["days"]);require(rows.size.toLong()==length)
        val days=rows.mapIndexed { i,v ->
            val r=obj(v); val d=day(r["day"]); require(d==a.plusDays(i.toLong()).toString())
            val state=str(r["state"]);require(state in verified || state in absent)
            require((d<effective)==(state=="PRE_CUTOVER"))
            require(state!="GUARDED_HISTORY_AS_OF" || (d<scope.day && r["can_settle"]==false))
            require(state !in setOf("CURRENT_PREVIEW","CURRENT_RAW_PREVIEW","UNSAVED_CURRENT") || d==scope.day)
            require(state!="UNSAVED_HISTORY" || d<scope.day)
            val ratio=r["ratio_source"]?.let(::str);require(ratio==null || ratio in ratios)
            if(state=="GUARDED_HISTORY_AS_OF") { proof(r["archive_proof"]);require(ratio!=null) }
            val people=if(state in absent) {
                require(r.containsKey("people") && r["people"]==null);null
            } else arr(r["people"]).map { x ->
                val p=obj(x)
                val sent=nonneg(p["daily_sent"]);val received=nonneg(p["daily_received"])
                val ss=nonneg(p["standalone_sent"]);val sr=nonneg(p["standalone_received"])
                val residual=num(p["daily_residual"]);val full=bool(p["settlement_fully_cleared"])
                val clear=bool(p["daily_clear_checkpoint"]);val cutoff=bool(p["cutoff_cleared"])
                val saved=p["settlement_balance"]?.let(::num)
                val base=if(state=="VERIFIED_SAVED") requireNotNull(saved) else {
                    require(saved==null && !full && sent==0L && received==0L && ss==0L && sr==0L && !cutoff)
                    num(p["raw_balance"])
                }
                require(residual==if(full) 0L else Math.subtractExact(Math.addExact(base,sent),received))
                require(clear==(saved!=null && saved!=0L && (full || ((sent>0L || received>0L) && residual==0L))))
                Person(id(p["partner_id"]),str(p["name"]),residual,sent,received,ss,sr,clear||cutoff,saved)
            }.also { require(it.map { p->p.id }.distinct().size==it.size) }
            // Optional period display evidence is independent of the existing
            // verified fund snapshot. A malformed/old extension must never
            // block the original cumulative balance or its write preflight.
            val op=runCatching{operating(r,state)}.getOrNull()
            val details=if(op==null)null else runCatching {
                arr(r["people"]).map { x->
                    val q=obj(x)
                    PersonalOperating(id(q["partner_id"]),nonneg(q["purchase_paid"]),nonneg(q["expense_paid"]),
                        nonneg(q["revenue_received"]),num(q["profit_share"]),num(q["raw_balance"]))
                }.also { details->require(details.map{it.id}.distinct().size==details.size &&
                    details.map{it.id}.toSet()==people.orEmpty().map{it.id}.toSet()) }
            }.getOrNull()
            Day(d,state,people,ratio,op,details)
        }
        val snapshot=obj(raw["server_fund_snapshot"]);require(snapshot["through"]==end)
        val opening=obj(raw["legacy_opening"])
        val legacy=runCatching{legacyDisplay(raw["display_legacy_history"],opening,start,end,effective)}.getOrNull()
        val defaultRules=opening["unsaved_days"]?.let { arr(it).count { v->obj(v)["source"]=="CURRENT_DEFAULT_RULES" } } ?: 0
        if(snapshot["state"]=="BLOCKED") {
            require(snapshot["balances"]==null && snapshot["center_partner_id"]==null)
            require(snapshot["can_settle"]==null || snapshot["can_settle"]==false)
            val blocked=snapshot["blocked_day"]?.let(::day);require(blocked==null || blocked<=end)
            return Result(end,null,null,blocked,str(snapshot["reason"]),days,0,defaultRules,
                plan(raw["fund_transfer_plan"],end,scope.day,null,null),openingBasis=legacy?.basis,effectiveDay=effective,legacyDisplay=legacy)
        }
        require(snapshot["state"]=="SERVER_SNAPSHOT_ONLY" && snapshot["can_settle"]==false &&
            snapshot["reason"]==null && snapshot["blocked_day"]==null && end>=effective)
        require(days.filter{it.date>=effective}.all{it.state in verified})
        require(opening["state"]=="SERVER_SNAPSHOT_ONLY" &&
            opening["through"]==LocalDate.parse(effective).minusDays(1).toString())
        require(proof(snapshot["opening_basis"])==proof(opening["basis"]))
        val balances=obj(snapshot["balances"]).entries.associate { id(it.key) to num(it.value) }
        val center=id(snapshot["center_partner_id"])
        require(center in balances && opening["center_partner_id"]==center)
        require(obj(opening["balances"]).keys==balances.keys)
        require(balances.values.fold(BigInteger.ZERO) { total,v->total+BigInteger.valueOf(v) }==BigInteger.ZERO)
        val guarded=arr(snapshot["guarded_days"]).map { v->
            val g=obj(v); val d=day(g["day"]);require(d>=effective && d<=end && d<scope.day)
            proof(g["proof"]);require(str(g["ratio_source"]) in ratios);d
        }
        require(guarded.distinct().size==guarded.size &&
            guarded.filter{it>=start}.toSet()==days.filter{it.state=="GUARDED_HISTORY_AS_OF"}.map{it.date}.toSet())
        return Result(end,balances,center,null,null,days,guarded.size,defaultRules,
            plan(raw["fund_transfer_plan"],end,scope.day,balances,center),proof(snapshot["opening_basis"]),effective,
            runCatching{displayHistory(raw["display_fund_history"],start,end,effective,proof(snapshot["opening_basis"]),center,balances)}.getOrNull(),legacy)
    }
}
