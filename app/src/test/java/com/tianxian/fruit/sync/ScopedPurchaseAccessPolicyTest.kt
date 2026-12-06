package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class ScopedPurchaseAccessPolicyTest {
    private val now = 1_800_000_000_000L
    private val user = "account-100"
    private val approved = ScopedPurchaseInvitation(
        invitationId = "invite-1",
        hostBookId = "book-A",
        sessionId = "purchase-session-A",
        recipientAccountId = user,
        status = PurchaseInviteStatus.ACCEPTED,
        expiresAtMillis = now + 60_000,
        scopes = setOf(
            PurchaseInviteScope.VIEW_ITEMS,
            PurchaseInviteScope.CLAIM_UNASSIGNED,
            PurchaseInviteScope.COMPLETE_OWN
        ),
        serverVerified = true
    )
    private val unclaimed = ScopedPurchaseTask(
        itemId = "item-1",
        hostBookId = "book-A",
        sessionId = "purchase-session-A",
        status = PurchaseTaskStatus.PENDING,
        assigneeAccountId = null,
        revision = 7
    )

    @Test fun acceptanceRequiresExactRecipientAndServerVerification() {
        val pending = approved.copy(status = PurchaseInviteStatus.PENDING)
        assertTrue(ScopedPurchaseAccessPolicy.canAccept(pending, user, now, true))
        assertFalse(ScopedPurchaseAccessPolicy.canAccept(pending, "other", now, true))
        assertFalse(ScopedPurchaseAccessPolicy.canAccept(pending.copy(serverVerified = false), user, now, true))
        assertFalse(ScopedPurchaseAccessPolicy.canAccept(pending, user, now, false))
        assertFalse(ScopedPurchaseAccessPolicy.canAccept(pending.copy(expiresAtMillis = now), user, now, true))
        assertFalse(ScopedPurchaseAccessPolicy.canAccept(approved, user, now, true))
    }

    @Test fun inviteeMayNeverInheritAnotherAccountsPurchaseGrant() {
        assertTrue(ScopedPurchaseAccessPolicy.canListTasks(approved, user, now, true))
        assertFalse(ScopedPurchaseAccessPolicy.canListTasks(approved, "account-101", now, true))
        assertFalse(ScopedPurchaseAccessPolicy.canListTasks(approved, " account-100 ", now, true))
        assertFalse(ScopedPurchaseAccessPolicy.canListTasks(approved, user, now, false))
    }

    @Test fun revokedRejectedOrExpiredInvitationsHaveNoAccess() {
        for (status in listOf(
            PurchaseInviteStatus.REVOKED, PurchaseInviteStatus.REJECTED,
            PurchaseInviteStatus.EXPIRED, PurchaseInviteStatus.PENDING
        )) {
            assertFalse(ScopedPurchaseAccessPolicy.canListTasks(
                approved.copy(status = status), user, now, true))
        }
        assertFalse(ScopedPurchaseAccessPolicy.canListTasks(
            approved.copy(expiresAtMillis = now), user, now, true))
        assertFalse(ScopedPurchaseAccessPolicy.canListTasks(
            approved.copy(serverVerified = false), user, now, true))
    }

    @Test fun claimIsOnlyForAnUnassignedPendingTaskInTheInvitedSession() {
        assertTrue(ScopedPurchaseAccessPolicy.canClaim(approved, unclaimed, user, 7, now, true))
        assertFalse(ScopedPurchaseAccessPolicy.canClaim(approved, unclaimed.copy(hostBookId = "book-B"), user, 7, now, true))
        assertFalse(ScopedPurchaseAccessPolicy.canClaim(approved, unclaimed.copy(sessionId = "other"), user, 7, now, true))
        assertFalse(ScopedPurchaseAccessPolicy.canClaim(approved, unclaimed.copy(assigneeAccountId = "account-2"), user, 7, now, true))
        assertFalse(ScopedPurchaseAccessPolicy.canClaim(approved, unclaimed, user, 6, now, true))
        assertFalse(ScopedPurchaseAccessPolicy.canClaim(approved, unclaimed.copy(status = PurchaseTaskStatus.COMPLETED), user, 7, now, true))
    }

    @Test fun completionNeedsAssignmentRevisionAndUniqueLookingOperationId() {
        val own = unclaimed.copy(assigneeAccountId = user)
        assertTrue(ScopedPurchaseAccessPolicy.canComplete(
            approved, own, user, 7, "purchase-op-00000001", now, true))
        assertFalse(ScopedPurchaseAccessPolicy.canComplete(
            approved, unclaimed, user, 7, "purchase-op-00000001", now, true))
        assertFalse(ScopedPurchaseAccessPolicy.canComplete(
            approved, own, user, 6, "purchase-op-00000001", now, true))
        assertFalse(ScopedPurchaseAccessPolicy.canComplete(
            approved, own, user, 7, "short", now, true))
        assertFalse(ScopedPurchaseAccessPolicy.canComplete(
            approved, own.copy(status = PurchaseTaskStatus.CANCELLED),
            user, 7, "purchase-op-00000001", now, true))
        assertFalse(ScopedPurchaseAccessPolicy.canComplete(
            approved.copy(scopes = setOf(PurchaseInviteScope.VIEW_ITEMS)),
            own, user, 7, "purchase-op-00000001", now, true))
        assertFalse(ScopedPurchaseAccessPolicy.canComplete(
            approved.copy(hostBookId = "other-ledger"),
            own, user, 7, "purchase-op-00000001", now, true))
    }

    @Test fun financeAndMembershipFieldsNeverAppearInInviteeProjection() {
        for (name in listOf("profit", "settlement", "cash_balance",
            "ledger_members", "member_permissions", "other_book_data",
            "payment_account", "transfer_history", "business_revenue")) {
            assertFalse(ScopedPurchaseAccessPolicy.isTaskFieldAllowed(name))
        }
        assertTrue(ScopedPurchaseAccessPolicy.isTaskFieldAllowed("fruit_name"))
        assertTrue(ScopedPurchaseAccessPolicy.isTaskFieldAllowed("actual_amount"))
    }
}
