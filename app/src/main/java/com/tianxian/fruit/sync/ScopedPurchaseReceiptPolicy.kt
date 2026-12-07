package com.tianxian.fruit.sync

/**
 * A vague success response is never enough to discard an offline financial
 * operation. V73 order sync IDs are deterministic from the immutable operation
 * UUID, so they also bind the receipt to this exact submission.
 */
internal object ScopedPurchaseReceiptPolicy {
    fun confirmed(
        created: Boolean,
        receiptSessionId: String,
        receiptItemSyncId: String,
        receiptOrderSyncId: String,
        expectedSessionId: String,
        expectedItemSyncId: String,
        expectedOperationId: String
    ): Boolean =
        created &&
            receiptSessionId == expectedSessionId &&
            receiptItemSyncId == expectedItemSyncId &&
            receiptOrderSyncId == "collab-v73-order-" + expectedOperationId
}
