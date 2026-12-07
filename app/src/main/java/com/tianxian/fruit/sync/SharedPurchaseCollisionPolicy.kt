package com.tianxian.fruit.sync

/** Match only the exact legacy-write V82 guards, not arbitrary 409s. */
internal object SharedPurchaseCollisionPolicy {
    private val purchaseTables = setOf("purchase_order", "purchase_item", "purchase_collaboration")
    private val guards = setOf(
        "共享采购已有正式采购单，请先核对原订单",
        "该商品已关联另一笔正式采购单，请同步原记录，不可重复生成采购单"
    )

    const val userMessage = "共享采购已在云端完成，本机另有待上传采购。请先核对双方原采购记录；本批未上传，本机数据已保留。不要重复完成、清空或覆盖账本。"

    fun matches(status: Int, table: String, detail: String): Boolean =
        status == 409 && table in purchaseTables && detail in guards
}
