package com.tianxian.fruit.sync

/**
 * Client-side OWNER preflight for already-existing (normal) ledgers.
 *
 * Ledger names must never be an access-control or test-account mechanism.
 * The server independently authorizes each request using an explicitly enrolled
 * immutable book UUID, the authenticated OWNER, and the current invitation.
 */
internal object ScopedPurchaseOwnerUiPolicy {
    fun mayOfferInvites(
        cloudEnabled: Boolean,
        bookPermission: String
    ): Boolean = cloudEnabled && bookPermission == "OWNER"
}
