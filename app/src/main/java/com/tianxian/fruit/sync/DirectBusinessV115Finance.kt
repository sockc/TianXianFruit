package com.tianxian.fruit.sync

import java.math.BigDecimal

/** UI-independent controller for the existing profit and settlement controls.
 * Run on IO; only server-confirmed results may be shown as saved. No local finance writes.
 * A preview is a one-shot proof bound to scope and exact ratio ordering. */
internal class DirectBusinessV115Finance(
    private val journal: DirectBusinessV115Operations.Journal,
    private val transport: DirectBusinessV115Operations.Transport
) {
    private val operations = DirectBusinessV115Operations(journal, transport)
    data class Transfer(val id:String?, val from:String, val to:String, val amount:Long, val paid:Long, val fromName:String=from, val toName:String=to)
    data class Partner(val id:String,val nativeId:String,val name:String)
    /** Presentation of the exact native cash preview, never a client calculation. */
    data class CashRow(val partner:String,val name:String,val purchasePaid:Long,val expensePaid:Long,
        val revenueReceived:Long,val profitShare:Long,val shouldKeep:Long,val balance:Long)
    data class Preview(val scope:DirectBusinessV115.Scope, val kind:String,
        val requested:List<DirectBusinessV115.Ratio>?, val value:DirectBusinessV115.FinancePreview,
        val transfers:List<Transfer>, val partners:List<Partner> = emptyList(),
        val suggested:List<DirectBusinessV115.Ratio> = emptyList(),
        val cashRows:List<CashRow> = emptyList(),val cashCenterName:String? = null)
    data class Payment(val scope:DirectBusinessV115.Scope, val value:DirectBusinessV115.Payment,
        val revenue:Long, val profit:Long, val transfers:List<Transfer>)
    private var preview:Preview?=null
    private var payment:Payment?=null
    private fun verifyScope(scope:DirectBusinessV115.Scope,r:Map<*,*>) {
        require(r["book_id"]==scope.book && r["day"]==scope.day) { "DIRECT_FINANCE_SCOPE_CHANGED" }
    }
    private fun obj(v:Any?)=v as? Map<*,*> ?: error("OBJECT_REQUIRED")
    private fun arr(v:Any?)=v as? List<*> ?: error("ARRAY_REQUIRED")
    private fun str(v:Any?)=(v as? String)?.takeIf { it.isNotBlank() && it.length<=80 } ?: error("IDENTITY_REQUIRED")
    private fun number(v:Any?):Long=when(v){is Long->v;is Int->v.toLong();else->error("INTEGER_REQUIRED")}
    private fun decimalFen(v:Any?):Long {
        val s=v as? String ?: error("DECIMAL_REQUIRED")
        require(s.matches(Regex("-?[0-9]+\\.[0-9]{2}")))
        return BigDecimal(s).movePointRight(2).longValueExact()
    }
    @Synchronized fun invalidate(){ preview=null; payment=null }
    @Synchronized fun hasPending(scope:DirectBusinessV115.Scope)=journal.load(scope)!=null
    @Synchronized fun readPreview(scope:DirectBusinessV115.Scope,kind:String,ratios:List<DirectBusinessV115.Ratio>?):Preview {
        invalidate()
        val requested=ratios?.toList()
        val r=transport.post(scope,"/finance/preview",DirectBusinessV115.financePreview(scope,kind,requested))
        verifyScope(scope,r);require(r["kind"]==kind)
        val parsed=DirectBusinessV115.parseFinancePreview(r)
        require(requested==null || parsed.ratios==requested) { "DIRECT_RATIOS_CHANGED" }
        val partners=r["partners"]?.let { raw -> arr(raw).map { v ->
            val p=obj(v);Partner(str(p["partner"]),str(p["native_id"]),str(p["name"]))
        }.also { entries ->
            require(entries.map{it.id}.distinct().size==entries.size && entries.map{it.nativeId}.distinct().size==entries.size)
            require(entries.map{it.id}.containsAll(parsed.ratios.map{it.partner}))
        } } ?: emptyList()
        var cashRows=emptyList<CashRow>()
        var cashCenterName:String?=null
        val transfers=if(kind=="cash") {
            val details=obj(r["details"])
            require(decimalFen(details["revenue"])==parsed.revenue && decimalFen(details["purchase"])==parsed.purchase &&
                decimalFen(details["expense"])==parsed.expense && decimalFen(details["profit"])==parsed.profit)
            val center=str(details["center_partner_id"])
            val rows=arr(details["rows"]).map(::obj)
            val ids=rows.map { str(it["partner_id"]) }
            require(ids.distinct().size==ids.size && center in ids)
            // Earlier minimal fixtures omitted all row amounts. Never turn
            // unavailable detail into zero; partial detail must fail closed.
            cashRows=parseCashRows(rows,parsed)
            cashCenterName=rows.single { it["partner_id"]==center }["partner_name"]?.let(::str)
            arr(details["transfers"]).map { raw ->
                val t=obj(raw);val from=str(t["from_partner_id"]);val to=str(t["to_partner_id"]);val amount=decimalFen(t["amount"])
                require(from!=to && from in ids && to in ids && amount>0 && (from==center || to==center))
                Transfer(null,from,to,amount,0,rows.first { it["partner_id"]==from }["partner_name"]?.let(::str) ?: from,rows.first { it["partner_id"]==to }["partner_name"]?.let(::str) ?: to)
            }.also { require(it.map { t->t.from to t.to }.distinct().size==it.size) }
        } else { require(r["details"]==null);emptyList() }
        val suggested=r["suggested_allocations"]?.let { raw -> arr(raw).map { v ->
            val a=obj(v);DirectBusinessV115.Ratio(str(a["partner"]),number(a["milli_percent"]))
        }.also { entries ->
            require(entries.isEmpty() || (entries.size<=100 && entries.map{it.partner}.distinct().size==entries.size &&
                partners.map{it.id}.containsAll(entries.map{it.partner}) && entries.sumOf{it.milliPercent}==100000L))
        } } ?: emptyList()
        return Preview(scope,kind,requested,parsed,transfers,partners,suggested,cashRows,cashCenterName).also { preview=it }
    }
    private fun parseCashRows(rows:List<Map<*,*>>,value:DirectBusinessV115.FinancePreview):List<CashRow> {
        val fields=listOf("purchase_paid","expense_paid","revenue_received","profit_share","should_keep","balance")
        if(rows.none { row->fields.any { row.containsKey(it) } }) return emptyList()
        val result=rows.map { row ->
            require(fields.all { row.containsKey(it) }) { "DIRECT_CASH_DETAIL_INCOMPLETE" }
            CashRow(str(row["partner_id"]),str(row["partner_name"]),
                decimalFen(row["purchase_paid"]),decimalFen(row["expense_paid"]),decimalFen(row["revenue_received"]),
                decimalFen(row["profit_share"]),decimalFen(row["should_keep"]),decimalFen(row["balance"])).also {
                require(it.purchasePaid>=0 && it.expensePaid>=0 && it.revenueReceived>=0 &&
                    Math.addExact(Math.addExact(it.purchasePaid,it.expensePaid),it.profitShare)==it.shouldKeep &&
                    Math.subtractExact(it.shouldKeep,it.revenueReceived)==it.balance) { "DIRECT_CASH_DETAIL_BALANCE" }
            }
        }
        fun sum(values:List<Long>)=values.fold(0L,Math::addExact)
        require(sum(result.map{it.purchasePaid})==value.purchase && sum(result.map{it.expensePaid})==value.expense &&
            sum(result.map{it.revenueReceived})==value.revenue && sum(result.map{it.profitShare})==value.profit) {
            "DIRECT_CASH_DETAIL_TOTAL"
        }
        return result
    }
    @Synchronized fun save(current:DirectBusinessV115.Scope,proof:Preview,operatingDay:String):Map<String,Any?> {
        check(current.day==operatingDay && current==proof.scope && preview===proof && !hasPending(current)) { "DIRECT_PREVIEW_REFRESH_REQUIRED" }
        val command=DirectBusinessV115.financeCommit(current,proof.kind,proof.value.token,proof.requested)
        invalidate() // never reuse after an attempted write, even on timeout
        return operations.submit(current,command)
    }
    @Synchronized fun readPayment(scope:DirectBusinessV115.Scope):Payment {
        invalidate()
        val r=transport.post(scope,"/payment/view",scope.body());verifyScope(scope,r)
        val parsed=DirectBusinessV115.payment(r)
        val transfers=arr(r["transfers"]).map { raw ->
            val t=obj(raw);val id=str(t["sync_id"]);val pair=parsed.transfers.getValue(id)
            val from=str(t["from_partner_id"]);val to=str(t["to_partner_id"]);require(from!=to)
            Transfer(id,from,to,pair.first,pair.second,t["from_partner_name"]?.let(::str) ?: from,t["to_partner_name"]?.let(::str) ?: to)
        }
        return Payment(scope,parsed,number(r["revenue"]).also{require(it>=0)},number(r["profit"]),transfers).also{payment=it}
    }
    @Synchronized fun record(current:DirectBusinessV115.Scope,proof:Payment,targets:Map<String,Long>,operatingDay:String):Map<String,Any?> {
        check(current.day==operatingDay && current==proof.scope && payment===proof && proof.value.mayPay(true) && !hasPending(current)) { "DIRECT_PAYMENT_REFRESH_REQUIRED" }
        require(targets.isNotEmpty() && targets.all { (id,v)->proof.value.transfers[id]?.let { v in 0..it.first }==true })
        val command=DirectBusinessV115.paymentCommit(current,proof.value.token,targets)
        invalidate()
        return operations.submit(current,command)
    }
    /** Complete only the outstanding transfers in ONE existing payment transaction.
     * Amounts are cumulative targets, not increments. A replay keeps the same UUID. */
    @Synchronized fun recordAll(current:DirectBusinessV115.Scope,proof:Payment,operatingDay:String):Map<String,Any?> =
        record(current,proof,DirectDailyPaymentTargets.outstanding(proof.value),operatingDay)
    @Synchronized fun deleteCash(current:DirectBusinessV115.Scope,proof:Payment,operatingDay:String,confirmed:Boolean):Map<String,Any?> {
        check(confirmed && current.day==operatingDay && current==proof.scope && payment===proof &&
            proof.value.mayDelete(true) && !hasPending(current)) { "DIRECT_CASH_DELETE_REFRESH_REQUIRED" }
        val command=DirectBusinessV115.cashDelete(current,proof.value)
        invalidate()
        return operations.submit(current,command)
    }
    @Synchronized fun pendingKind(scope:DirectBusinessV115.Scope)=journal.load(scope)?.kind
    @Synchronized fun recordCutoff(current:DirectBusinessV115.Scope,check:DirectFundBalanceV115.CutoffCheck,operatingDay:String,confirmed:Boolean):Map<String,Any?> {
        require(confirmed && check.ready && check.scope==current && current.day==operatingDay && !hasPending(current))
        val command=DirectBusinessV115.cutoffCommit(current,requireNotNull(check.expectedToken),check.transfer)
        invalidate()
        return operations.submit(current,command)
    }
    @Synchronized fun undoCutoff(current:DirectBusinessV115.Scope,check:DirectCutoffHistoryV115.UndoCheck,operatingDay:String,confirmed:Boolean):Map<String,Any?> {
        require(confirmed && check.ready && check.scope==current && current.day==operatingDay && !hasPending(current))
        val command=DirectBusinessV115.cutoffUndo(current,requireNotNull(check.expectedToken),check.entry)
        invalidate();return operations.submit(current,command)
    }
    @Synchronized fun recordProfitBatch(current:DirectBusinessV115.Scope,preview:DirectProfitBatchV115.Preview,operatingDay:String,confirmed:Boolean):Map<String,Any?> {
        require(confirmed && preview.ready && preview.scope==current && current.day==operatingDay && !hasPending(current))
        invalidate()
        return operations.submit(current,DirectProfitBatchV115.command(preview))
    }
    @Synchronized fun canReviewExpiry(current:DirectBusinessV115.Scope)=operations.canReviewExpiry(current)
    @Synchronized fun releaseExpired(current:DirectBusinessV115.Scope,acknowledged:Boolean):Map<String,Any?> {
        invalidate();return operations.releaseExpired(current,acknowledged)
    }
    @Synchronized fun retryCutoff(current:DirectBusinessV115.Scope,operatingDay:String):Map<String,Any?> {
        require(current.day==operatingDay && pendingKind(current) in setOf("cutoff","cutoff_undo","profit_batch"))
        invalidate();return operations.retrySameDay(current)
    }
    @Synchronized fun recover(current:DirectBusinessV115.Scope):Map<String,Any?>? { invalidate();return operations.recover(current) }
    @Synchronized fun retry(current:DirectBusinessV115.Scope,operatingDay:String):Map<String,Any?> {
        check(current.day==operatingDay && pendingKind(current) !in setOf("cutoff","cutoff_undo","profit_batch")) { "累计结清请在资金余额页面核对或重试原请求" }
        invalidate();return operations.retrySameDay(current)
    }
}
