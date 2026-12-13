package com.tianxian.fruit.sync

/** One pending financial command per account/book/device. Persist before sending.
 * Caller executes on IO dispatcher. A missing result is NOT a failed mutation. */
internal class DirectBusinessV115Operations(private val journal: Journal, private val transport: Transport) {
    interface Journal {
        fun load(scope: DirectBusinessV115.Scope): DirectBusinessV115.Pending?
        fun save(pending: DirectBusinessV115.Pending)
        fun clear(pending: DirectBusinessV115.Pending)
    }
    fun interface Transport { fun post(scope: DirectBusinessV115.Scope, endpoint: String, body: Map<String,Any?>): Map<String,Any?> }
    @Synchronized fun submit(current: DirectBusinessV115.Scope, command: DirectBusinessV115.Pending): Map<String,Any?> {
        require(current == command.scope)
        check(journal.load(current)==null) { "DIRECT_OPERATION_PENDING" }
        journal.save(command) // if durable save fails, do not send
        check(journal.load(current)?.let { same(it,command) } == true) { "DIRECT_JOURNAL_READBACK_FAILED" }
        return send(current,command)
    }
    @Synchronized fun recover(current: DirectBusinessV115.Scope): Map<String,Any?>? {
        val pending=journal.load(current) ?: return null
        check(DirectBusinessV115.canRecover(current,pending)) { "DIRECT_OPERATION_SCOPE_CHANGED" }
        // Even on 404 or timeout keep the exact original journal. Never submit
        // a new UUID automatically, especially after operating day rollover.
        if(pending.isCutoff)return cutoffResult(current,pending)
        if(pending.kind=="profit_batch")return batchResult(current,pending)
        return finish(pending,transport.post(pending.scope,"/finance/result",pending.resultRequest()))
    }
    @Synchronized fun retrySameDay(current: DirectBusinessV115.Scope): Map<String,Any?> {
        val pending=journal.load(current) ?: error("DIRECT_OPERATION_NOT_PENDING")
        check(current==pending.scope) { "DIRECT_OPERATION_DAY_CHANGED" }
        return send(current,pending)
    }
    private fun send(current:DirectBusinessV115.Scope,pending:DirectBusinessV115.Pending):Map<String,Any?> {
        val reply=transport.post(pending.scope,pending.endpoint,pending.wireBody())
        if(!pending.isNativeJournal)return finish(pending,reply)
        // Do not accept an unverified commit response as a receipt. No second
        // mutation occurs here; a timeout leaves the original journal intact.
        require(reply["status"] in setOf("committed","already_committed"))
        return if(pending.kind=="profit_batch")batchResult(current,pending) else cutoffResult(current,pending)
    }
    private fun cutoffResult(current:DirectBusinessV115.Scope,pending:DirectBusinessV115.Pending):Map<String,Any?> {
        val reply=transport.post(current,"/finance/cutoff/result",current.body()+("operation_id" to pending.operationId))
        DirectBusinessV115.verifyCutoffResult(current,pending,reply)
        journal.clear(pending)
        return reply
    }
    private fun batchResult(current:DirectBusinessV115.Scope,pending:DirectBusinessV115.Pending):Map<String,Any?> {
        val reply=transport.post(current,"/finance/profit-batch/result",current.body()+("operation_id" to pending.operationId))
        DirectProfitBatchV115.verifyResult(current,pending,reply)
        journal.clear(pending)
        return reply
    }
    @Synchronized fun canReviewExpiry(current:DirectBusinessV115.Scope):Boolean {
        val p=journal.load(current) ?: return false
        return p.isNativeJournal && DirectBusinessV115.canRecover(current,p) && current.day>p.scope.day
    }
    @Synchronized fun releaseExpired(current:DirectBusinessV115.Scope,acknowledged:Boolean):Map<String,Any?> {
        require(acknowledged)
        val p=journal.load(current) ?: error("DIRECT_OPERATION_NOT_PENDING")
        val request=p.expiryRequest(current)
        val reply=transport.post(current,"/finance/cutoff/expired",request)
        DirectBusinessV115.verifyExpiry(current,p,reply)
        // Exact server fence is rechecked on every explicit release; no writes,
        // no regenerated operation, and no inference about bank movement.
        journal.clear(p)
        return reply
    }
    private fun normalized(v: Any?): Any? = when(v) {
        is Int -> v.toLong()
        is Map<*,*> -> v.mapValues { normalized(it.value) }
        is List<*> -> v.map(::normalized)
        else -> v
    }
    private fun same(a: DirectBusinessV115.Pending,b: DirectBusinessV115.Pending):Boolean =
        a.scope==b.scope && a.endpoint==b.endpoint && a.operationId==b.operationId && a.kind==b.kind && normalized(a.body)==normalized(b.body)
    private fun finish(pending: DirectBusinessV115.Pending, receipt: Map<String,Any?>): Map<String,Any?> {
        DirectBusinessV115.verifyReceipt(pending,receipt)
        journal.clear(pending)
        return receipt
    }
}
