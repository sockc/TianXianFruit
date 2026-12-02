package com.tianxian.fruit.data

/**
 * Historical names are labels, not separate financial identities. Combine
 * only positive numeric IDs, preserving unresolved rows and all original
 * historical records. This changes grouping, never the settlement formula.
 */
internal object PartnerMoneyIdentity {
    fun mergeHistoricalNames(
        rows: List<PartnerMoneySummary>,
        currentName: (Long) -> String?
    ): List<PartnerMoneySummary> {
        val known = rows.filter { it.partnerId > 0L }.groupBy { it.partnerId }
        if (known.values.none { it.size > 1 }) return rows
        val merged = known.values.map { group ->
            val first = group.first()
            if (group.size == 1) first
            else PartnerMoneySummary(
                first.partnerId,
                currentName(first.partnerId)?.takeIf { it.isNotBlank() } ?: first.partnerName,
                group.sumOf { it.amount }
            )
        }
        return (merged + rows.filter { it.partnerId <= 0L }).sortedByDescending { it.amount }
    }
}
