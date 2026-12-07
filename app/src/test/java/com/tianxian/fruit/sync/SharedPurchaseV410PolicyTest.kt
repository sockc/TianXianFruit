package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class SharedPurchaseV410PolicyTest {
    private val body = SimpleSharedPurchaseClient.Completion(
        "session", "item-1", 4, 8, 5, "operation-1", "device-1",
        "3", "100", "0", "invitation", "source-book", "2026-12-08", "viewer-book")
    private val row = SimpleSharedPurchaseClient.DailyRow(
        "source-book", "其他账本", "invitation", "session",
        SimpleSharedPurchaseClient.Item("item-1", "红提", "3", "件", "", "子鸣",
            "PENDING", "", "", "", true, 4, 5, "100"),
        9, canComplete = true)

    @Test fun selectedOwnedBookBindsEvenWhenLocalMetadataWasStale() {
        val choice = SharedPurchaseBindingPolicy.resolve("book-a", setOf("book-a", "book-b"), false)
        assertEquals("book-a", choice.bookId)
        assertFalse(choice.requiresLedger)
    }

    @Test fun neverSilentlyBindsAnotherBookOrDropsReverseBinding() {
        val choice = SharedPurchaseBindingPolicy.resolve("book-c", setOf("book-a"), true)
        assertNull(choice.bookId)
        assertTrue(choice.requiresLedger)
        assertTrue(SharedPurchaseBindingPolicy.resolve("local", emptySet(), true).requiresLedger)
    }

    @Test fun noOwnedLedgerCanAssistWithoutGrantingAnotherBook() {
        val choice = SharedPurchaseBindingPolicy.resolve("viewer", emptySet(), false)
        assertNull(choice.bookId)
        assertFalse(choice.requiresLedger)
    }

    @Test fun independentItemsDoNotBlockEachOther() {
        assertFalse(SharedPurchaseDispatchPolicy.sameSourceItem(body, body.copy(itemSyncId = "item-2")))
        assertFalse(SharedPurchaseDispatchPolicy.sameSourceItem(body, body.copy(sourceBookId = "another-book")))
        assertTrue(SharedPurchaseDispatchPolicy.sameSourceItem(body, body.copy(invitationId = "another-invite", operationId = "op2")))
        assertTrue(SharedPurchaseDispatchPolicy.sameSourceItem(body, body.copy(sourceBookId = null)))
    }

    @Test fun planRevisionCanChangeBeforeFirstSendOnlyWhenOriginalItemIsUnchanged() {
        assertTrue(SharedPurchaseDispatchPolicy.matches(body, row))
        assertFalse(SharedPurchaseDispatchPolicy.matches(body, row.copy(item = row.item.copy(itemVersion = 6))))
        assertFalse(SharedPurchaseDispatchPolicy.matches(body, row.copy(item = row.item.copy(collaborationVersion = 6))))
        assertFalse(SharedPurchaseDispatchPolicy.matches(body, row.copy(item = row.item.copy(status = "COMPLETED"))))
        assertFalse(SharedPurchaseDispatchPolicy.matches(body, row.copy(sourceBookId = "another-book")))
        assertFalse(SharedPurchaseDispatchPolicy.matches(body, row.copy(invitationId = "another-invite")))
        assertFalse(SharedPurchaseDispatchPolicy.matches(body, row.copy(canComplete = false)))
    }

    @Test fun preparationCannotAlterActualAmountIdentityOrItemRevision() {
        assertTrue(SharedPurchaseDispatchPolicy.canPrepare(body, body.copy(planVersion = 9)))
        assertFalse(SharedPurchaseDispatchPolicy.canPrepare(body, body.copy(planVersion = 0)))
        assertFalse(SharedPurchaseDispatchPolicy.canPrepare(body, body.copy(planVersion = 9, amount = "101")))
        assertFalse(SharedPurchaseDispatchPolicy.canPrepare(body, body.copy(planVersion = 9, operationId = "other")))
        assertFalse(SharedPurchaseDispatchPolicy.canPrepare(body, body.copy(planVersion = 9, itemVersion = 6)))
    }

    @Test fun consecutiveItemsRefreshOnlyTheirOwnPlanRevision() {
        val second = body.copy(itemSyncId = "item-2", operationId = "operation-2")
        val third = body.copy(itemSyncId = "item-3", operationId = "operation-3")
        val secondRow = row.copy(item = row.item.copy(syncId = second.itemSyncId), planVersion = 10)
        val thirdRow = row.copy(item = row.item.copy(syncId = third.itemSyncId), planVersion = 11)
        assertTrue(SharedPurchaseDispatchPolicy.matches(body, row))
        assertTrue(SharedPurchaseDispatchPolicy.matches(second, secondRow))
        assertTrue(SharedPurchaseDispatchPolicy.matches(third, thirdRow))
        assertFalse(SharedPurchaseDispatchPolicy.matches(second, row))
        assertFalse(SharedPurchaseDispatchPolicy.sameSourceItem(second, third))
        assertTrue(SharedPurchaseDispatchPolicy.canPrepare(second, second.copy(planVersion = secondRow.planVersion)))
        assertTrue(SharedPurchaseDispatchPolicy.canPrepare(third, third.copy(planVersion = thirdRow.planVersion)))
        assertFalse(SharedPurchaseDispatchPolicy.canPrepare(second, third.copy(planVersion = thirdRow.planVersion)))
        // A later change to an individual item must not permit automatic rebasing.
        assertFalse(SharedPurchaseDispatchPolicy.matches(second,
            secondRow.copy(item = secondRow.item.copy(itemVersion = second.itemVersion + 1))))
        assertTrue(SharedPurchaseDispatchPolicy.matches(third, thirdRow))
    }
}
