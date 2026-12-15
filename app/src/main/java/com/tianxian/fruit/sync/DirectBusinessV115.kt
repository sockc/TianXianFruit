package com.tianxian.fruit.sync

import java.time.LocalDate
import java.util.UUID

/** RC4A candidate wire and policy. No fallback to old financial writer on failure. */
internal object DirectBusinessV115 {
    const val BASE = "/api/v1/direct-business-v115"
    val endpoints = setOf("/mode", "/preferences", "/preferences/set", "/cutover/preview", "/cutover/commit", "/effective", "/finance/preview", "/finance/commit", "/payment/view", "/payment/commit", "/payment/delete", "/finance/result", "/finance/history-report", "/finance/fund-capture", "/finance/fund-evidence", "/finance/cutoff/preflight", "/finance/cutoff/commit", "/finance/cutoff/result", "/finance/cutoff/history", "/finance/cutoff/undo-preflight", "/finance/cutoff/undo", "/finance/cutoff/expired", "/finance/profit-batch/preview", "/finance/profit-batch/commit", "/finance/profit-batch/result", "/finance/unified-report")
    // At most one background observation attempt per account/book/day every
    // two minutes, even if the finance tabs are recreated. Not a finance write.
    private val captureAttempts = LinkedHashMap<Scope, Long>()
    @Synchronized fun claimFundCapture(scope: Scope, elapsedMs: Long): Boolean {
        require(elapsedMs >= 0)
        val previous = captureAttempts[scope]
        if (previous != null && elapsedMs >= previous && elapsedMs - previous < 120_000L) return false
        captureAttempts.remove(scope)
        captureAttempts[scope] = elapsedMs
        while (captureAttempts.size > 128) captureAttempts.remove(captureAttempts.keys.first())
        return true
    }
    private fun uuid(v: String): String = UUID.fromString(v).toString().also { require(it == v) }
    private fun date(v: String): String = LocalDate.parse(v).toString().also { require(it == v) }
    private fun token(v: String): String = v.also { require(it.matches(Regex("[0-9a-f]{64}"))) }
    private fun ident(v: String): String = v.also { require(it.length in 1..80 && it.trim() == it) }
    internal data class Scope(val sessionKey: String, val book: String, val day: String, val device: String) {
        init { require(sessionKey.isNotBlank()); uuid(book); date(day); require(device.length in 1..128) }
        fun body(): Map<String, Any?> = mapOf("book_id" to book, "day" to day, "device_id" to device)
    }
    enum class Mode { UNKNOWN, LEGACY, DIRECT }
    /** Persist known DIRECT per account+book, not per page. An offline read never proves LEGACY. */
    fun resolveMode(previous: Mode, reply: Mode?): Mode = when {
        previous == Mode.DIRECT -> Mode.DIRECT
        reply == null -> previous
        reply == Mode.UNKNOWN -> previous
        else -> reply
    }
    enum class Writer { BLOCK, LEGACY, DIRECT }
    fun writer(mode: Mode, authoritativeLegacy: Boolean, fresh: Boolean, pending: Boolean, currentDay: Boolean): Writer = when {
        pending || !fresh || !currentDay -> Writer.BLOCK
        mode == Mode.DIRECT -> Writer.DIRECT
        mode == Mode.LEGACY && authoritativeLegacy -> Writer.LEGACY
        else -> Writer.BLOCK
    }
    data class Preference(val source: String, val enabled: Boolean, val revision: Long, val grant: Long, val usable: Boolean)
    data class Preferences(val mode: Mode, val effectiveDay: String?, val entries: List<Preference>)
    private fun obj(v: Any?): Map<*, *> = v as? Map<*, *> ?: error("OBJECT_REQUIRED")
    private fun arr(v: Any?): List<*> = v as? List<*> ?: error("ARRAY_REQUIRED")
    private fun str(v: Any?): String = v as? String ?: error("STRING_REQUIRED")
    private fun bool(v: Any?): Boolean = v as? Boolean ?: error("BOOL_REQUIRED")
    private fun num(v: Any?): Long = when(v) { is Long -> v; is Int -> v.toLong(); else -> error("INTEGER_REQUIRED") }
    private fun money(v: Any?): Long = num(v).also { require(it >= 0) }
    private fun sum(v: Iterable<Long>): Long = v.fold(0L, Math::addExact)
    fun mode(scope: Scope, data: Map<*, *>): Mode {
        require(num(data["protocol"]) == 115L && data["book_id"] == scope.book && data["day"] == scope.day) { "DIRECT_MODE_SCOPE" }
        val mode = Mode.valueOf(str(data["mode"])); require(mode != Mode.UNKNOWN)
        val start = data["effective_day"]?.let { date(str(it)) }
        require((mode == Mode.DIRECT) == (start != null) && (start == null || start <= scope.day))
        return mode
    }
    fun preferences(scope: Scope, data: Map<*, *>): Preferences {
        val mode = mode(scope,data)
        val start = data["effective_day"]?.let { date(str(it)) }
        val grants = obj(data["grants"]); val entries = arr(data["preferences"]).map { raw ->
            val p = obj(raw); val source = uuid(str(p["source"])); require(source != scope.book)
            val enabled = bool(p["enabled"]); val rev = money(p["revision"]); val grant = money(p["grant"]); require(rev > 0 && grant > 0)
            val g = grants[source]?.let(::arr); val usable = enabled && date(str(p["day"])) <= scope.day && g?.size == 2 && g[0] == "ACTIVE" && num(g[1]) == grant
            Preference(source, enabled, rev, grant, usable)
        }
        require(entries.map { it.source }.distinct().size == entries.size)
        return Preferences(mode, start, entries)
    }
    data class Totals(val own: Long, val shared: Long, val total: Long, val fingerprint: String)
    fun effective(scope: Scope, data: Map<*, *>): Totals {
        val day = obj(data["day"]); val s = obj(day["scope"]); require(s["book"] == scope.book && s["day"] == scope.day)
        val subs = arr(day["subscriptions"]).map { uuid(str(obj(it)["source"])) }; require(subs.distinct().size == subs.size && scope.book !in subs)
        val seen = mutableSetOf<Pair<String,String>>(); var own=0L; var shared=0L
        for (raw in arr(day["rows"])) {
            val r=obj(raw); val origin=obj(r["origin"]); val book=uuid(str(origin["book"])); val record=ident(str(origin["record"]))
            require(seen.add(book to record)); require(book == scope.book || book in subs)
            val location=arr(r["location"]); require(location.size == 2 && location[0] == book); ident(str(location[1]))
            val a=obj(r["amounts"]); val v=sum(listOf(money(a["wechat"]),money(a["alipay"]),money(a["cash"])))
            if(book == scope.book) own=Math.addExact(own,v) else shared=Math.addExact(shared,v)
        }
        val total=Math.addExact(own,shared); require(own==money(data["own_revenue"]) && shared==money(data["shared_revenue"]) && total==money(data["revenue"]))
        return Totals(own,shared,total,token(str(data["fingerprint"])))
    }
    data class Ratio(val partner: String, val milliPercent: Long) { init { ident(partner); require(milliPercent in 0..100000) } }
    private fun allocations(v: List<Ratio>?): List<Map<String, Any>>? = v?.also { require(it.size in 1..100 && it.map(Ratio::partner).distinct().size == it.size && sum(it.map(Ratio::milliPercent)) == 100000L) }?.map { mapOf("partner" to it.partner,"milli_percent" to it.milliPercent) }
    fun preferenceRequest(scope: Scope, source: String, enabled: Boolean, revision: Long): Map<String,Any?> {
        require(uuid(source) != scope.book && revision >= 0); return scope.body() + mapOf("source_book_id" to source,"enabled" to enabled,"expected_revision" to revision)
    }
    fun financePreview(scope: Scope, kind: String, ratios: List<Ratio>?): Map<String,Any?> {
        require(kind in setOf("profit","cash")); return scope.body() + mapOf("kind" to kind,"allocations" to allocations(ratios))
    }
    data class FinancePreview(val token: String, val revenue: Long, val purchase: Long, val expense: Long, val profit: Long, val ratios: List<Ratio>, val shares: Map<String,Long>, val unresolved: List<String>)
    fun parseFinancePreview(data: Map<*,*>): FinancePreview {
        val ratios=arr(data["allocations"]).map { raw -> val a=obj(raw); Ratio(str(a["partner"]),money(a["milli_percent"])) }
        require(ratios.size<=100 && ratios.map(Ratio::partner).distinct().size==ratios.size)
        require(ratios.isEmpty() || kotlin.math.abs(sum(ratios.map(Ratio::milliPercent))-100000L)<10L)
        val shares=obj(data["shares"]).entries.associate { ident(str(it.key)) to num(it.value) }
        val profit=num(data["profit"]); require(shares.keys==ratios.map(Ratio::partner).toSet()); require(shares.isEmpty() || sum(shares.values)==profit)
        val unresolved=arr(data["unresolved_collectors"]).map { ident(str(it)) }; require(unresolved.distinct().size==unresolved.size)
        return FinancePreview(token(str(data["expected"])),money(data["revenue"]),money(data["purchase"]),money(data["expense"]),profit,ratios,shares,unresolved)
    }
    data class Pending(val scope: Scope, val endpoint: String, val operationId: String, val kind: String, val body: Map<String,Any?>) {
        init {
            uuid(operationId)
            require(when(kind) {
                "profit","cash" -> endpoint=="/finance/commit"
                "payment" -> endpoint=="/payment/commit"
                "cash_delete" -> endpoint=="/payment/delete"
                "cutoff" -> endpoint=="/finance/cutoff/commit"
                "cutoff_undo" -> endpoint=="/finance/cutoff/undo"
                "profit_batch" -> endpoint=="/finance/profit-batch/commit"
                else -> false
            })
            require(body["operation_id"] == operationId && scope.body().all { body[it.key]==it.value })
            if(kind=="cutoff") {
                require(body.keys==scope.body().keys+setOf("operation_id","expected","focus_partner_id","confirmed_amount","accept_server_revision","local_from","local_to"))
                token(str(body["expected"]));require(body["accept_server_revision"]==true && money(body["confirmed_amount"])>0)
                val focus=nativePartner(body["focus_partner_id"]);val from=nativePartner(body["local_from"]);val to=nativePartner(body["local_to"])
                require(from!=to && focus in setOf(from,to))
            } else if(kind=="cutoff_undo") {
                require(body.keys==scope.body().keys+setOf("operation_id","expected","target_operation_id","local_focus","local_from","local_to","local_amount","local_start","local_days","local_at"))
                token(str(body["expected"]));require(uuid(str(body["target_operation_id"]))!=operationId)
                val focus=nativePartner(body["local_focus"]);val from=nativePartner(body["local_from"]);val to=nativePartner(body["local_to"])
                val start=date(str(body["local_start"]))
                require(from!=to && focus in setOf(from,to) && money(body["local_amount"])>0 && num(body["local_at"])>0 &&
                    start<=scope.day && num(body["local_days"]) in 1..(java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(start),LocalDate.parse(scope.day))+1))
            } else if(kind=="cash_delete") {
                require(body.keys==scope.body().keys+setOf("operation_id","expected","local_settlement_sync_id","local_transfer_sync_ids"))
                token(str(body["expected"]));ident(str(body["local_settlement_sync_id"]))
                val transfers=arr(body["local_transfer_sync_ids"]).map { ident(str(it)) }
                require(transfers.distinct().size==transfers.size)
            } else if(kind=="profit_batch") {
                DirectProfitBatchV115.verifyCommand(scope,body)
            }
        }
        val isCutoff:Boolean get()=kind in setOf("cutoff","cutoff_undo")
        val isNativeJournal:Boolean get()=isCutoff || kind=="profit_batch"
        fun wireBody():Map<String,Any?> = if(isNativeJournal || kind=="cash_delete")body.filterKeys{!it.startsWith("local_")} else body
        fun expiryRequest(current:Scope):Map<String,Any?> {
            require(isNativeJournal && canRecover(current,this) && current.day>scope.day)
            return current.body()+mapOf("operation_id" to operationId,"original_day" to scope.day,
                "kind" to when(kind){"cutoff"->"confirm";"cutoff_undo"->"undo";else->"profit_batch"},
                "target" to body[when(kind){"cutoff"->"focus_partner_id";"cutoff_undo"->"target_operation_id";else->"expected"}])
        }
        fun resultRequest(): Map<String,Any?> = scope.body() + ("operation_id" to operationId)
    }
    fun financeCommit(scope: Scope, kind: String, expected: String, ratios: List<Ratio>?, op: String=UUID.randomUUID().toString()): Pending =
        Pending(scope,"/finance/commit",op,kind,financePreview(scope,kind,ratios)+mapOf("expected" to token(expected),"operation_id" to uuid(op)))
    fun paymentCommit(scope: Scope, expected: String, targets: Map<String,Long>, op: String=UUID.randomUUID().toString()): Pending {
        require(targets.size in 1..100); targets.forEach { (k,v)->ident(k); require(v>=0) }
        return Pending(scope,"/payment/commit",op,"payment",scope.body()+mapOf("expected" to token(expected),"operation_id" to uuid(op),"targets" to targets.toMap()))
    }
    /** Expected token authorizes the exact saved plan. Local identities bind
     * the receipt only; the server never accepts them as delete targets. */
    fun cashDelete(scope: Scope, proof: Payment, op: String=UUID.randomUUID().toString()): Pending {
        require(proof.mayDelete(true))
        return Pending(scope,"/payment/delete",op,"cash_delete",scope.body()+mapOf(
            "expected" to token(proof.token),"operation_id" to uuid(op),
            "local_settlement_sync_id" to requireNotNull(proof.settlementSyncId),
            "local_transfer_sync_ids" to proof.transfers.keys.sorted()))
    }
    private fun nativePartner(v:Any?):String = str(v).also { require(it.toLongOrNull()?.let{n->n>0 && n.toString()==it}==true) }
    fun cutoffCommit(scope:Scope, expected:String, transfer:DirectFundBalanceV115.Transfer, op:String=UUID.randomUUID().toString()):Pending =
        Pending(scope,"/finance/cutoff/commit",op,"cutoff",scope.body()+mapOf("operation_id" to uuid(op),
            "expected" to token(expected),"focus_partner_id" to transfer.focus,"confirmed_amount" to transfer.amount,
            "accept_server_revision" to true,"local_from" to transfer.from,"local_to" to transfer.to))
    fun cutoffUndo(scope:Scope, expected:String, entry:DirectCutoffHistoryV115.Entry, op:String=UUID.randomUUID().toString()):Pending {
        require(!entry.undone && entry.date==scope.day)
        return Pending(scope,"/finance/cutoff/undo",op,"cutoff_undo",scope.body()+mapOf(
            "operation_id" to uuid(op),"expected" to token(expected),"target_operation_id" to entry.operation,
            "local_focus" to entry.focus,"local_from" to entry.from,"local_to" to entry.to,
            "local_amount" to entry.amount,"local_start" to entry.start,"local_days" to entry.businessDays,"local_at" to entry.confirmedAt))
    }
    fun verifyExpiry(current:Scope,pending:Pending,reply:Map<*,*>) {
        val request=pending.expiryRequest(current)
        require(num(reply["protocol"])==115L && reply["book_id"]==current.book && reply["day"]==current.day &&
            reply["device_id"]==current.device && reply["state"]=="EXPIRED_NOT_RECORDED" &&
            reply["can_settle"]==false && reply["can_undo"]==false && reply["actual_transfer_known"]==false &&
            listOf("operation_id","original_day","kind","target").all{reply[it]==request[it]})
    }
    /** A successful HTTP commit response alone is not enough. Verify the native
     * result against the original request, not a new preview or today balance. */
    fun verifyCutoffResult(current:Scope,pending:Pending,reply:Map<*,*>) {
        require(pending.isCutoff && canRecover(current,pending))
        require(num(reply["protocol"])==115L && reply["book_id"]==current.book && reply["day"]==current.day &&
            reply["operation_id"]==pending.operationId && reply["can_settle"]==false && reply["can_undo"]==false)
        require(reply["state"] in setOf("RECORDED","UNDONE")) { "CUTOFF_RESULT_UNCONFIRMED" }
        val r=obj(reply["receipt"]);val b=pending.body;val t=obj(r["transfer"])
        val undo=pending.kind=="cutoff_undo"
        val original=if(undo)b["target_operation_id"] else pending.operationId
        val focus=if(undo)b["local_focus"] else b["focus_partner_id"]
        val amount=if(undo)b["local_amount"] else b["confirmed_amount"]
        require(!undo || reply["state"]=="UNDONE")
        require(r["operation_id"]==pending.operationId && r["kind"]==(if(undo)"undo" else "confirm") &&
            r["target"]==(if(undo)original else focus) &&
            r["business_day"]==pending.scope.day && r["device_id"]==pending.scope.device && r["expected"]==b["expected"])
        token(str(r["output_proof"]))
        require(num(t["settlement_id"])==0L && t["settlement_kind"]=="CUTOFF_CENTER" && t["batch_key"]==original &&
            t["date"]==pending.scope.day && t["range_end_date"]==pending.scope.day &&
            t["focus_partner_id"]==focus && t["from_partner_id"]==b["local_from"] && t["to_partner_id"]==b["local_to"] &&
            money(t["amount_fen"])==money(amount) && money(t["settled_fen"])==money(amount))
        if(undo)require(t["range_start_date"]==b["local_start"] && num(t["business_day_count"])==num(b["local_days"]) &&
            num(t["confirmed_at"])==num(b["local_at"]))
        val start=date(str(t["range_start_date"]));require(start<=pending.scope.day)
        require(num(t["business_day_count"]) in 1..(java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(start),LocalDate.parse(pending.scope.day))+1))
        require(num(t["confirmed_at"])>0)
    }
    /** Recovered operation may belong to yesterday, but never another session/book/device. */
    fun canRecover(current: Scope, pending: Pending): Boolean = current.sessionKey == pending.scope.sessionKey && current.book == pending.scope.book && current.device == pending.scope.device && current.day >= pending.scope.day
    fun verifyReceipt(pending: Pending, reply: Map<*,*>) {
        require(reply["status"] in setOf("committed","already_committed") && reply["book_id"]==pending.scope.book && reply["date"]==pending.scope.day && reply["kind"]==pending.kind && reply["operation_id"]==pending.operationId)
        if(pending.kind=="cash_delete") {
            val parent=ident(str(pending.body["local_settlement_sync_id"]))
            val transfers=arr(pending.body["local_transfer_sync_ids"]).map { ident(str(it)) }.toSet()
            require(reply["settlement_sync_id"]==parent)
            val rows=arr(reply["changes"]).map(::obj)
            val keys=rows.map { row ->
                val table=str(row["table_name"]);val id=ident(str(row["sync_id"]))
                require(table in setOf("daily_cash_settlement","settlement_partner","settlement_transfer") &&
                    row["operation"]=="DELETE" && num(row["row_version"])>=2L && num(row["cursor"])>0L)
                table to id
            }
            require(keys.distinct().size==keys.size && rows.map{num(it["cursor"])}.distinct().size==rows.size)
            require(keys.filter{it.first=="daily_cash_settlement"}.map{it.second}==listOf(parent))
            require(keys.any{it.first=="settlement_partner"} &&
                keys.filter{it.first=="settlement_transfer"}.map{it.second}.toSet()==transfers)
        }
    }
    data class Payment(val token: String, val status: Long, val frozen: Boolean, val stale: Boolean, val historical: Boolean, val transfers: Map<String,Pair<Long,Long>>,val cutoffActive:Boolean=false,
        val canDelete:Boolean=false,val settlementSyncId:String?=null) {
        fun mayPay(fresh: Boolean): Boolean = fresh && !stale && !historical && !cutoffActive
        // Stale source data does not authorize payment, but can be the reason
        // to delete this exact unpaid saved plan. It must still be server-admitted.
        fun mayDelete(fresh:Boolean):Boolean = fresh && canDelete && settlementSyncId!=null &&
            !historical && !cutoffActive && !frozen && status==0L &&
            transfers.values.all { it.first>0L && it.second==0L }
    }
    fun payment(data: Map<*,*>): Payment {
        val rows=arr(data["transfers"]); val transfers=rows.associate { raw -> val r=obj(raw); val amount=money(r["amount"]); val paid=money(r["settled_amount"]); require(paid<=amount); ident(str(r["sync_id"])) to (amount to paid) }; require(transfers.size==rows.size)
        val status=num(data["status"]); val frozen=bool(data["frozen"]); val stale=bool(data["needs_rebuild"]); val historical=bool(data["historical"])
        val total=sum(transfers.values.map { it.first }); val paid=sum(transfers.values.map { it.second }); require(frozen==(paid>0)); require(!stale || !frozen)
        val expected=if(paid==0L) 0L else if(paid==total) 1L else 2L; require(status==expected || (total==0L && status==1L))
        val cutoffActive=if(data.containsKey("cutoff_active"))bool(data["cutoff_active"]) else false
        // Old V115 servers omit can_delete. Do not infer write authority from
        // local payment status; an explicit server capability is required.
        val canDelete=if(data.containsKey("can_delete"))bool(data["can_delete"]) else false
        val settlementId=data["settlement_sync_id"]?.let { ident(str(it)) }
        val result=Payment(token(str(data["settlement_token"])),status,frozen,stale,historical,transfers,cutoffActive,canDelete,settlementId)
        require(!canDelete || result.mayDelete(true)) { "DIRECT_CASH_DELETE_CAPABILITY_INVALID" }
        return result
    }
}
