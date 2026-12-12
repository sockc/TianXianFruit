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
        return finish(command,transport.post(command.scope,command.endpoint,command.body))
    }
    @Synchronized fun recover(current: DirectBusinessV115.Scope): Map<String,Any?>? {
        val pending=journal.load(current) ?: return null
        check(DirectBusinessV115.canRecover(current,pending)) { "DIRECT_OPERATION_SCOPE_CHANGED" }
        // Even on 404 or timeout keep the exact original journal. Never submit
        // a new UUID automatically, especially after operating day rollover.
        return finish(pending,transport.post(pending.scope,"/finance/result",pending.resultRequest()))
    }
    @Synchronized fun retrySameDay(current: DirectBusinessV115.Scope): Map<String,Any?> {
        val pending=journal.load(current) ?: error("DIRECT_OPERATION_NOT_PENDING")
        check(current==pending.scope) { "DIRECT_OPERATION_DAY_CHANGED" }
        return finish(pending,transport.post(pending.scope,pending.endpoint,pending.body))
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
