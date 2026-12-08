package com.tianxian.fruit.sync

/** Match only the exact legacy-write V82 guards, not arbitrary 409s. */
internal object SharedPurchaseCollisionPolicy {
    private val purchaseTables = setOf("purchase_order", "purchase_item", "purchase_collaboration")
    const val liveOrderGuard = "共享采购已有正式采购单，请先核对原订单"
    private val guards = setOf(
        liveOrderGuard,
        "该商品已关联另一笔正式采购单，请同步原记录，不可重复生成采购单"
    )

    const val userMessage = "共享采购已在云端完成，本机另有待上传采购。请先核对双方原采购记录；本批未上传，本机数据已保留。不要重复完成、清空或覆盖账本。"

    private val canonicalOrder = Regex("collab-v73-order-[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")

    // Only the explicit link-reset guard can be unblocked by an existing
    // locally queued tombstone. Never synthesize a delete or a new identity.
    fun canRecoverReset(status: Int, table: String, detail: String): Boolean =
        status == 409 && table == "purchase_collaboration" && detail == liveOrderGuard

    fun isReset(operation: String, deleted: Int, order: String, completedAt: Long,
                quantity: Double, amount: Double): Boolean =
        operation == "UPSERT" && deleted == 0 && order.isBlank() &&
            completedAt == 0L && quantity == 0.0 && amount == 0.0

    fun isCanonicalDelete(table: String, operation: String, syncId: String, deleted: Int): Boolean =
        table == "purchase_order" && operation == "DELETE" && deleted == 1 &&
            canonicalOrder.matches(syncId)

    fun nextVersion(remote: Long, local: Long): Boolean =
        remote in 1 until Long.MAX_VALUE && local == remote + 1L

    fun matches(status: Int, table: String, detail: String): Boolean =
        status == 409 && table in purchaseTables && detail in guards
}

/** Exact identity for a previously verified existing tombstone. No fallback
 * to date, amount, or display name; no new order creation in this lane. */
internal object SharedRecoveryOrderPolicy {
    const val maxDispatches = 8
    data class Identity(val linkId: String, val linkVersion: Long,
        val orderId: String, val orderVersion: Long, val day: String)
    fun matches(expected: Identity, fresh: Identity?): Boolean =
        fresh != null && fresh == expected && expected.linkId.isNotBlank() &&
            expected.linkVersion > 0 && expected.orderVersion > 0 &&
            SharedPurchaseIsolationPolicy.validDate(expected.day) &&
            SharedPurchaseCollisionPolicy.isCanonicalDelete("purchase_order","DELETE",expected.orderId,1)
}
