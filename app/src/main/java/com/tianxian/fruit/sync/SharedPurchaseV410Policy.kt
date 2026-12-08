package com.tianxian.fruit.sync

/** Never select another owned ledger simply because the current one is absent.
 * Both account ownership and consent must refer to the same selected ledger. */
internal object SharedPurchaseBindingPolicy {
    data class Selection(val bookId: String?, val requiresLedger: Boolean)
    fun resolve(currentCloudId: String, verifiedOwnedBookIds: Set<String>, localOwner: Boolean): Selection {
        if (currentCloudId in verifiedOwnedBookIds) return Selection(currentCloudId, false)
        return Selection(null, localOwner || verifiedOwnedBookIds.isNotEmpty())
    }

    /** The accepted invitation must bind the exact intended ledger, not just
     * return HTTP success. Do not treat missing or stale readback as consent. */
    fun verifiedAcceptance(original: ScopedPurchaseInvitationClient.Invitation,
                           expectedBook: String?,
                           observed: List<ScopedPurchaseInvitationClient.Invitation>): Boolean {
        val row = observed.singleOrNull { it.invitationId == original.invitationId } ?: return false
        return row.status == "ACCEPTED" && row.purchaseDate == original.purchaseDate &&
            row.revision >= original.revision && row.recipientBookId == expectedBook &&
            row.durationDays == original.durationDays
    }

    fun boundElsewhere(boundBook: String?, currentBook: String?): Boolean =
        boundBook != null && boundBook != currentBook
}

internal object SharedPurchaseDispatchPolicy {
    fun matches(original: SimpleSharedPurchaseClient.Completion,
                row: SimpleSharedPurchaseClient.DailyRow): Boolean =
        row.sourceBookId == original.sourceBookId && row.invitationId == original.invitationId &&
            row.sessionId == original.sessionId && row.item.syncId == original.itemSyncId &&
            row.item.status == "PENDING" && row.canComplete &&
            row.item.itemVersion == original.itemVersion &&
            row.item.collaborationVersion == original.collaborationVersion &&
            (original.grantRevision == null || row.grantRevision == original.grantRevision)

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

// Only the three uncompleted plan tables may move ahead of unrelated writes.
internal object PendingPurchasePriorityPolicy {
    val tables = listOf("purchase_plan", "purchase_plan_item", "purchase_collaboration")
    val dependencies = setOf("fruit", "partner", "store",
        "purchase_order", "purchase_item", "purchase_activity")

    fun canStart(allowed: Set<Pair<String, String>>, blocked: Set<String>,
                 pendingDependencies: Int, conflicts: Set<String>): Boolean =
        pendingDependencies == 0 && tables.all { (it to "UPSERT") in allowed } &&
            (blocked + conflicts).none { it in tables || it in dependencies }

    fun eligible(table: String, operation: String, deleted: Int, status: Int,
                 itemId: String, orderId: String, completedAt: Long,
                 actualQuantity: Double, actualAmount: Double): Boolean =
        operation == "UPSERT" && deleted == 0 && when (table) {
            "purchase_plan", "purchase_plan_item" -> status == 0
            "purchase_collaboration" -> itemId.isNotBlank() && orderId.isBlank() &&
                completedAt == 0L && actualQuantity == 0.0 && actualAmount == 0.0
            else -> false
        }

    fun nextTable(candidates: List<String>): String? =
        if (candidates.isEmpty() || candidates.size > 100 || candidates.any { it !in tables }) null
        else tables.firstOrNull { it in candidates }
}

/** A confirmed receipt suppresses only the original (or older) pending revision.
 * A later legitimate edit/restoration with a newer version is not suppressed. */
internal data class SharedPurchaseReceiptFence(
    val itemVersion: Long, val collaborationVersion: Long, val confirmedAt: Long
) {
    fun blocks(itemVersion: Long, collaborationVersion: Long, now: Long): Boolean =
        isRetained(now) && itemVersion in 1..this.itemVersion &&
            collaborationVersion in 1..this.collaborationVersion

    fun isRetained(now: Long): Boolean = confirmedAt > 0L &&
        (now <= confirmedAt || now - confirmedAt <= RETENTION_MS)

    companion object { const val RETENTION_MS = 7L * 24 * 60 * 60 * 1000 }
}

/** Process-local refresh hints never grant permissions or substitute for server readback. */
internal data class SharedPurchaseRefreshHint(
    val baseUrl: String, val username: String, val bookId: String? = null,
    val purchaseDate: String? = null
) {
    fun matches(baseUrl: String, username: String, bookId: String?, date: String): Boolean =
        this.baseUrl.trimEnd('/') == baseUrl.trimEnd('/') && this.username == username &&
            (this.bookId == null || this.bookId == bookId) &&
            (purchaseDate == null || purchaseDate == date)
}

/** Server calendar dates, never the device's elapsed-time approximation. */
internal object SharedPurchasePeriodPolicy {
    val choices = listOf(7, 30, 365)
    fun preferredDays(value: Int): Int = value.takeIf { it in choices } ?: 30
    fun covers(start: String, days: Int, date: String): Boolean = runCatching {
        if (days != 1 && days !in choices) return false
        val first = java.time.LocalDate.parse(start)
        val day = java.time.LocalDate.parse(date)
        !day.isBefore(first) && day.isBefore(first.plusDays(days.toLong()))
    }.getOrDefault(false)
    fun end(start: String, days: Int): String = runCatching {
        if (days != 1 && days !in choices) return start
        java.time.LocalDate.parse(start).plusDays(days.toLong() - 1L).toString()
    }.getOrDefault(start)
}

/** Imported purchases remain server-managed even when sharing is disabled. */
internal object SharedPurchaseMirrorPolicy {
    const val READ_ONLY_MESSAGE = "共享入账采购请在来源账本修改或删除"
    fun isMirror(syncId: String?): Boolean = syncId?.startsWith("shared-import-v84-") == true
}
