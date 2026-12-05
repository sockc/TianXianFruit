package com.tianxian.fruit.shared

enum class HistoricalSettlementState { UNKNOWN, NO_SAVED_RECORD, SAVED_UNPAID, SAVED_PARTIAL, SAVED_COMPLETE }

/** Inputs are validated read-only evidence, not values to write into a ledger. */
data class HistoricalTransferEvidence(val amount: Double, val settledAmount: Double, val verifiedCutoffDate: String?)
data class HistoricalSettlementResult(val state: HistoricalSettlementState, val latestCutoffDate: String = "")

/**
 * Shadow of Android effectiveDailyCashSettlementStatus, after the adapter
 * proves unique parent, complete authoritative snapshot, child linkage and
 * cutoff coverage using the existing Android query semantics.
 * Never infer absence or completion from a partial pull.
 */
object HistoricalSettlementRead {
    fun classify(
        completeAuthoritativeEvidence: Boolean,
        uniqueParentCount: Int,
        transfers: List<HistoricalTransferEvidence>
    ): HistoricalSettlementResult {
        val unknown = HistoricalSettlementResult(HistoricalSettlementState.UNKNOWN)
        if (!completeAuthoritativeEvidence || uniqueParentCount !in 0..1) return unknown
        if (uniqueParentCount == 0) {
            return if (transfers.isEmpty()) HistoricalSettlementResult(HistoricalSettlementState.NO_SAVED_RECORD)
            else unknown
        }
        if (transfers.any {
            !it.amount.isFinite() || !it.settledAmount.isFinite() ||
                it.amount < 0 || it.settledAmount < 0 || it.settledAmount > it.amount + 0.005 ||
                (it.verifiedCutoffDate != null && !it.verifiedCutoffDate.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")))
        }) return unknown
        var fullyCovered = 0
        var hasAnySettlement = false
        var latestCutoffDate = ""
        for (transfer in transfers) {
            if (transfer.settledAmount + 0.005 >= transfer.amount) {
                fullyCovered++
                hasAnySettlement = true
                continue
            }
            if (transfer.settledAmount > 0.005) hasAnySettlement = true
            val cutoff = transfer.verifiedCutoffDate
            if (cutoff != null) {
                fullyCovered++
                hasAnySettlement = true
                if (cutoff > latestCutoffDate) latestCutoffDate = cutoff
            }
        }
        val state = when {
            fullyCovered == transfers.size -> HistoricalSettlementState.SAVED_COMPLETE
            hasAnySettlement -> HistoricalSettlementState.SAVED_PARTIAL
            else -> HistoricalSettlementState.SAVED_UNPAID
        }
        return HistoricalSettlementResult(state, latestCutoffDate)
    }
}
