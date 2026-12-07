package com.tianxian.fruit.sync

/** Never select another owned ledger simply because the current one is absent.
 * Both account ownership and consent must refer to the same selected ledger. */
internal object SharedPurchaseBindingPolicy {
    data class Selection(val bookId: String?, val requiresLedger: Boolean)
    fun resolve(currentCloudId: String, verifiedOwnedBookIds: Set<String>, localOwner: Boolean): Selection {
        if (currentCloudId in verifiedOwnedBookIds) return Selection(currentCloudId, false)
        return Selection(null, localOwner || verifiedOwnedBookIds.isNotEmpty())
    }
}

internal object SharedPurchaseDispatchPolicy {
    fun matches(original: SimpleSharedPurchaseClient.Completion,
                row: SimpleSharedPurchaseClient.DailyRow): Boolean =
        row.sourceBookId == original.sourceBookId && row.invitationId == original.invitationId &&
            row.sessionId == original.sessionId && row.item.syncId == original.itemSyncId &&
            row.item.status == "PENDING" && row.canComplete &&
            row.item.itemVersion == original.itemVersion &&
            row.item.collaborationVersion == original.collaborationVersion

    fun sameSourceItem(a: SimpleSharedPurchaseClient.Completion,
                       b: SimpleSharedPurchaseClient.Completion): Boolean =
        a.itemSyncId == b.itemSyncId &&
            (if (a.sourceBookId != null && b.sourceBookId != null) a.sourceBookId == b.sourceBookId
             else a.sessionId == b.sessionId)

    // Only the plan revision can be renewed before the first network send.
    // The operation UUID, source ledger, item version, buyer version and actual
    // quantities/amounts may never change.
    fun canPrepare(original: SimpleSharedPurchaseClient.Completion,
                   prepared: SimpleSharedPurchaseClient.Completion): Boolean =
        prepared.planVersion > 0 && original.copy(planVersion = prepared.planVersion) == prepared
}
