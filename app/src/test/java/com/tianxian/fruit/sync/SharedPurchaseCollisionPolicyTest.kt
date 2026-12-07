package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class SharedPurchaseCollisionPolicyTest {
    private val detail = "该商品已关联另一笔正式采购单，请同步原记录，不可重复生成采购单"

    @Test fun recognizesOnlyExactPurchaseGuard() {
        for (table in listOf("purchase_order", "purchase_item", "purchase_collaboration")) {
            assertTrue(SharedPurchaseCollisionPolicy.matches(409, table, detail))
            assertTrue(SharedPurchaseCollisionPolicy.matches(409, table, "共享采购已有正式采购单，请先核对原订单"))
        }
    }

    @Test fun unrelatedConflictsStayOnOriginalPath() {
        assertFalse(SharedPurchaseCollisionPolicy.matches(403, "purchase_order", detail))
        assertFalse(SharedPurchaseCollisionPolicy.matches(409, "daily_cash_settlement", detail))
        assertFalse(SharedPurchaseCollisionPolicy.matches(409, "purchase_order", "版本冲突"))
        assertFalse(SharedPurchaseCollisionPolicy.matches(409, "purchase_order", detail + "x"))
    }

    @Test fun warningRetainsData() {
        assertTrue(SharedPurchaseCollisionPolicy.userMessage.contains("本机数据已保留"))
        assertTrue(SharedPurchaseCollisionPolicy.userMessage.contains("本批未上传"))
    }
}
