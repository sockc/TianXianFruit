package com.tianxian.fruit.sync

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScopedPurchaseReceiptPolicyTest {
    private val arguments = arrayOf(
        true, "session-1", "item-1", "collab-v73-order-operation-1",
        "session-1", "item-1", "operation-1"
    )

    private fun checked(
        created: Boolean = true,
        session: String = "session-1",
        item: String = "item-1",
        order: String = "collab-v73-order-operation-1"
    ) = ScopedPurchaseReceiptPolicy.confirmed(
        created, session, item, order, "session-1", "item-1", "operation-1"
    )

    @Test fun exactServerReceiptAllowsJournalCleanup() {
        assertTrue(checked())
    }

    @Test fun mismatchingOrUnconfirmedFinancialReceiptMustKeepJournal() {
        assertFalse(checked(created = false))
        assertFalse(checked(session = "session-2"))
        assertFalse(checked(item = "item-2"))
        assertFalse(checked(order = "collab-v73-order-operation-2"))
        assertFalse(checked(order = ""))
    }
}
