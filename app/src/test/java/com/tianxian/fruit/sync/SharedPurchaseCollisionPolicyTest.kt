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

    @Test fun recoveryOnlyForExactLiveOrderLinkReset() {
        val guard = SharedPurchaseCollisionPolicy.liveOrderGuard
        assertTrue(SharedPurchaseCollisionPolicy.canRecoverReset(409, "purchase_collaboration", guard))
        assertFalse(SharedPurchaseCollisionPolicy.canRecoverReset(409, "purchase_collaboration", detail))
        assertFalse(SharedPurchaseCollisionPolicy.canRecoverReset(409, "purchase_order", guard))
        assertFalse(SharedPurchaseCollisionPolicy.canRecoverReset(403, "purchase_collaboration", guard))
        assertTrue(SharedPurchaseCollisionPolicy.isReset("UPSERT", 0, "", 0L, 0.0, 0.0))
        assertFalse(SharedPurchaseCollisionPolicy.isReset("UPSERT", 0, "another-order", 0L, 0.0, 0.0))
        assertFalse(SharedPurchaseCollisionPolicy.isReset("DELETE", 1, "", 0L, 0.0, 0.0))
        assertFalse(SharedPurchaseCollisionPolicy.isReset("UPSERT", 0, "", 1L, 0.0, 0.0))
        assertFalse(SharedPurchaseCollisionPolicy.isReset("UPSERT", 0, "", 0L, 1.0, 0.0))
    }

    @Test fun onlyAlreadyQueuedCanonicalOrderTombstonesCanBePrioritized() {
        val sid = "collab-v73-order-12345678-1234-1234-1234-123456789abc"
        assertTrue(SharedPurchaseCollisionPolicy.isCanonicalDelete("purchase_order", "DELETE", sid, 1))
        assertFalse(SharedPurchaseCollisionPolicy.isCanonicalDelete("purchase_order", "UPSERT", sid, 1))
        assertFalse(SharedPurchaseCollisionPolicy.isCanonicalDelete("purchase_order", "DELETE", sid, 0))
        assertFalse(SharedPurchaseCollisionPolicy.isCanonicalDelete("purchase_item", "DELETE", sid, 1))
        assertFalse(SharedPurchaseCollisionPolicy.isCanonicalDelete("purchase_order", "DELETE", "ordinary-order", 1))
        assertFalse(SharedPurchaseCollisionPolicy.isCanonicalDelete("purchase_order", "DELETE", "shared-import-v84-123", 1))
        assertFalse(SharedPurchaseCollisionPolicy.isCanonicalDelete("purchase_order", "DELETE", "collab-v73-order-invalid", 1))
    }

    @Test fun recoveryRequiresExactNextVersion() {
        assertTrue(SharedPurchaseCollisionPolicy.nextVersion(3L, 4L))
        assertFalse(SharedPurchaseCollisionPolicy.nextVersion(3L, 3L))
        assertFalse(SharedPurchaseCollisionPolicy.nextVersion(3L, 5L))
        assertFalse(SharedPurchaseCollisionPolicy.nextVersion(-1L, 0L))
        assertFalse(SharedPurchaseCollisionPolicy.nextVersion(Long.MAX_VALUE, Long.MIN_VALUE))
    }

    @Test fun warningRetainsData() {
        assertTrue(SharedPurchaseCollisionPolicy.userMessage.contains("本机数据已保留"))
        assertTrue(SharedPurchaseCollisionPolicy.userMessage.contains("本批未上传"))
    }
}
