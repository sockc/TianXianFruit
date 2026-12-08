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

    @Test fun priorityRequiresPermissionsAndCleanPurchaseDependencies() {
        val policy = PendingPurchasePriorityPolicy
        val allowed = policy.tables.map { it to "UPSERT" }.toSet()
        assertTrue(policy.canStart(allowed, emptySet(), 0, setOf("store_daily_record")))
        assertFalse(policy.canStart(allowed - ("purchase_collaboration" to "UPSERT"), emptySet(), 0, emptySet()))
        assertFalse(policy.canStart(allowed, emptySet(), 1, emptySet()))
        assertFalse(policy.canStart(allowed, setOf("purchase_plan"), 0, emptySet()))
        assertFalse(policy.canStart(allowed, emptySet(), 0, setOf("partner")))
        assertFalse(policy.canStart(allowed, emptySet(), 0, setOf("purchase_order")))
    }

    @Test fun priorityPreservesParentItemCollaborationOrderAndBounds() {
        val policy = PendingPurchasePriorityPolicy
        assertEquals("purchase_plan", policy.nextTable(listOf("purchase_collaboration", "purchase_plan_item", "purchase_plan")))
        assertEquals("purchase_plan_item", policy.nextTable(listOf("purchase_collaboration", "purchase_plan_item")))
        assertEquals("purchase_collaboration", policy.nextTable(listOf("purchase_collaboration")))
        assertNull(policy.nextTable(listOf("purchase_order")))
        assertNull(policy.nextTable(List(101) { "purchase_plan_item" }))
    }

    @Test fun priorityNeverMovesCompletedDeletedOrLinkedPurchaseRecords() {
        val policy = PendingPurchasePriorityPolicy
        fun eligible(table: String, op: String = "UPSERT", deleted: Int = 0, status: Int = 0,
                     item: String = "item", order: String = "", completed: Long = 0L,
                     quantity: Double = 0.0, amount: Double = 0.0) =
            policy.eligible(table, op, deleted, status, item, order, completed, quantity, amount)
        assertTrue(eligible("purchase_plan"))
        assertTrue(eligible("purchase_plan_item"))
        assertTrue(eligible("purchase_collaboration"))
        assertFalse(eligible("purchase_plan_item", status = 1))
        assertFalse(eligible("purchase_plan_item", status = 2))
        assertFalse(eligible("purchase_plan", op = "DELETE", deleted = 1))
        assertFalse(eligible("purchase_collaboration", order = "official-order"))
        assertFalse(eligible("purchase_collaboration", completed = 1L))
        assertFalse(eligible("purchase_collaboration", amount = 100.0))
        assertFalse(eligible("purchase_collaboration", quantity = 1.0))
        assertFalse(eligible("purchase_collaboration", item = ""))
        assertFalse(eligible("purchase_order"))
        assertFalse(eligible("daily_cash_settlement"))
    }

    @Test fun receiptFenceBlocksStalePendingButNotNewerItemOrCollaboration() {
        val fence = SharedPurchaseReceiptFence(4L, 5L, 1000L)
        assertTrue(fence.blocks(4L, 5L, 1001L))
        assertTrue(fence.blocks(3L, 4L, 1001L))
        assertFalse(fence.blocks(5L, 5L, 1001L))
        assertFalse(fence.blocks(4L, 6L, 1001L))
        assertFalse(fence.blocks(0L, 5L, 1001L))
        assertFalse(fence.blocks(4L, 5L, 1001L + SharedPurchaseReceiptFence.RETENTION_MS))
        assertTrue(fence.blocks(4L, 5L, 900L))
    }

    @Test fun refreshHintIsScopedToAccountServerLedgerAndDate() {
        val hint = SharedPurchaseRefreshHint("https://server/", "owner", "A", "2026-12-08")
        assertTrue(hint.matches("https://server", "owner", "A", "2026-12-08"))
        assertFalse(hint.matches("https://other", "owner", "A", "2026-12-08"))
        assertFalse(hint.matches("https://server", "other", "A", "2026-12-08"))
        assertFalse(hint.matches("https://server", "owner", "B", "2026-12-08"))
        assertFalse(hint.matches("https://server", "owner", "A", "2026-12-09"))
        assertTrue(hint.copy(bookId = null, purchaseDate = null)
            .matches("https://server", "owner", null, "2026-12-09"))
    }

    @Test fun invitationSuccessRequiresExactAcceptedBookReadback() {
        val initial = ScopedPurchaseInvitationClient.Invitation(
            "invitation", "session", "A", "2026-12-08", "PENDING", 3L, "")
        val accepted = initial.copy(status = "ACCEPTED", revision = 4L, recipientBookId = "B")
        val policy = SharedPurchaseBindingPolicy
        assertTrue(policy.verifiedAcceptance(initial, "B", listOf(accepted)))
        assertFalse(policy.verifiedAcceptance(initial, "B", emptyList()))
        assertFalse(policy.verifiedAcceptance(initial, "B", listOf(initial)))
        assertFalse(policy.verifiedAcceptance(initial, "B", listOf(accepted.copy(recipientBookId = null))))
        assertFalse(policy.verifiedAcceptance(initial, "B", listOf(accepted.copy(recipientBookId = "C"))))
        assertFalse(policy.verifiedAcceptance(initial, "B", listOf(accepted.copy(purchaseDate = "2026-12-09"))))
        assertFalse(policy.verifiedAcceptance(initial, "B", listOf(accepted.copy(revision = 2L))))
        assertFalse(policy.verifiedAcceptance(initial, "B", listOf(accepted, accepted)))
        assertTrue(policy.verifiedAcceptance(initial, null, listOf(accepted.copy(recipientBookId = null))))
        assertTrue(policy.boundElsewhere("B", "C"))
        assertFalse(policy.boundElsewhere("B", "B"))
        assertFalse(policy.boundElsewhere(null, "B"))
    }

    @Test fun periodCoversExactCalendarDaysAndRemembersAllowedDuration() {
        val policy = SharedPurchasePeriodPolicy
        assertEquals(30, policy.preferredDays(0))
        assertEquals(365, policy.preferredDays(365))
        assertTrue(policy.covers("2026-12-08", 7, "2026-12-14"))
        assertFalse(policy.covers("2026-12-08", 7, "2026-12-15"))
        assertFalse(policy.covers("2026-12-08", 7, "2026-12-07"))
        assertEquals("2027-01-06", policy.end("2026-12-08", 30))
        assertEquals("2027-12-07", policy.end("2026-12-08", 365))
        assertFalse(policy.covers("2026-12-08", 31, "2026-12-08"))
        assertFalse(policy.covers("invalid", 7, "2026-12-08"))
        assertFalse(policy.covers("2026-12-08", 1, "2026-12-09"))
    }

    @Test fun importedMirrorIsReadOnlyIndependentOfSharingSettings() {
        assertTrue(SharedPurchaseMirrorPolicy.isMirror("shared-import-v84-123"))
        assertFalse(SharedPurchaseMirrorPolicy.isMirror("collab-v73-order-123"))
        assertFalse(SharedPurchaseMirrorPolicy.isMirror("shared-import-v83-123"))
        assertFalse(SharedPurchaseMirrorPolicy.isMirror("abc-shared-import-v84-123"))
        assertFalse(SharedPurchaseMirrorPolicy.isMirror(null))
    }
}
