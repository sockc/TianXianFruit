package com.tianxian.fruit.sync

/**
 * Client-side safety policy for a future server-authorized cross-book purchase session.
 *
 * This is deliberately NOT a replacement for backend authorization. The returned
 * decisions only control the future UI and request preflight; the server MUST
 * enforce book/session/item scope, account identity, revision and idempotency.
 *
 * Do not add these permissions to BookPermissions: an invited purchaser must
 * never acquire membership in the originating ledger.
 */
internal enum class PurchaseInviteStatus {
    PENDING, ACCEPTED, REJECTED, REVOKED, EXPIRED
}

internal enum class PurchaseTaskStatus {
    PENDING, COMPLETED, CANCELLED
}

internal enum class PurchaseInviteScope {
    VIEW_ITEMS, CLAIM_UNASSIGNED, COMPLETE_OWN, ADD_TEMPORARY
}

internal data class ScopedPurchaseInvitation(
    val invitationId: String,
    val hostBookId: String,
    val sessionId: String,
    val recipientAccountId: String,
    val status: PurchaseInviteStatus,
    val expiresAtMillis: Long,
    val scopes: Set<PurchaseInviteScope>,
    /** Populated only from a successful authenticated invitation API response. */
    val serverVerified: Boolean
)

internal data class ScopedPurchaseTask(
    val itemId: String,
    val hostBookId: String,
    val sessionId: String,
    val status: PurchaseTaskStatus,
    val assigneeAccountId: String?,
    /** Server-issued item revision, never computed from local modified time. */
    val revision: Long
)

internal object ScopedPurchaseAccessPolicy {
    private fun validId(value: String): Boolean =
        value.isNotBlank() && value == value.trim() && value.length <= 128

    private fun validGrant(
        invitation: ScopedPurchaseInvitation,
        actorAccountId: String,
        nowMillis: Long,
        capabilityEnabledByServer: Boolean,
        desiredScope: PurchaseInviteScope
    ): Boolean =
        capabilityEnabledByServer &&
            invitation.serverVerified &&
            invitation.status == PurchaseInviteStatus.ACCEPTED &&
            nowMillis >= 0L &&
            invitation.expiresAtMillis > nowMillis &&
            validId(invitation.invitationId) &&
            validId(invitation.hostBookId) &&
            validId(invitation.sessionId) &&
            validId(invitation.recipientAccountId) &&
            validId(actorAccountId) &&
            invitation.recipientAccountId == actorAccountId &&
            desiredScope in invitation.scopes

    fun canAccept(
        invitation: ScopedPurchaseInvitation,
        actorAccountId: String,
        nowMillis: Long,
        capabilityEnabledByServer: Boolean
    ): Boolean =
        capabilityEnabledByServer &&
            invitation.serverVerified &&
            invitation.status == PurchaseInviteStatus.PENDING &&
            invitation.expiresAtMillis > nowMillis &&
            nowMillis >= 0L &&
            validId(invitation.hostBookId) &&
            validId(invitation.sessionId) &&
            validId(invitation.invitationId) &&
            validId(actorAccountId) &&
            invitation.recipientAccountId == actorAccountId

    fun canListTasks(
        invitation: ScopedPurchaseInvitation,
        actorAccountId: String,
        nowMillis: Long,
        capabilityEnabledByServer: Boolean
    ): Boolean = validGrant(
        invitation, actorAccountId, nowMillis,
        capabilityEnabledByServer, PurchaseInviteScope.VIEW_ITEMS
    )

    private fun taskMatches(
        invitation: ScopedPurchaseInvitation,
        task: ScopedPurchaseTask,
        expectedRevision: Long
    ): Boolean =
        validId(task.itemId) &&
            task.hostBookId == invitation.hostBookId &&
            task.sessionId == invitation.sessionId &&
            task.status == PurchaseTaskStatus.PENDING &&
            task.revision >= 0L &&
            expectedRevision == task.revision

    fun canClaim(
        invitation: ScopedPurchaseInvitation,
        task: ScopedPurchaseTask,
        actorAccountId: String,
        expectedRevision: Long,
        nowMillis: Long,
        capabilityEnabledByServer: Boolean
    ): Boolean =
        validGrant(invitation, actorAccountId, nowMillis, capabilityEnabledByServer,
            PurchaseInviteScope.CLAIM_UNASSIGNED) &&
            taskMatches(invitation, task, expectedRevision) &&
            task.assigneeAccountId.isNullOrBlank()

    /**
     * Both the item revision and operation id are required for a write request.
     * Backend must additionally enforce UNIQUE(host_book_id, operation_id).
     */
    fun canComplete(
        invitation: ScopedPurchaseInvitation,
        task: ScopedPurchaseTask,
        actorAccountId: String,
        expectedRevision: Long,
        operationId: String,
        nowMillis: Long,
        capabilityEnabledByServer: Boolean
    ): Boolean =
        validGrant(invitation, actorAccountId, nowMillis, capabilityEnabledByServer,
            PurchaseInviteScope.COMPLETE_OWN) &&
            taskMatches(invitation, task, expectedRevision) &&
            task.assigneeAccountId == actorAccountId &&
            operationId.matches(Regex("[A-Za-z0-9_-]{16,128}"))

    /** Explicit allowlist for projection of invitee-facing task data. */
    fun isTaskFieldAllowed(field: String): Boolean =
        field in setOf(
            "item_id", "session_id", "fruit_name", "quantity", "unit",
            "estimated_amount", "status", "assignee_name",
            "actual_quantity", "actual_amount", "revision"
        )
}
