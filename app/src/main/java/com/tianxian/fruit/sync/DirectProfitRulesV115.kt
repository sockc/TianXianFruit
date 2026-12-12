package com.tianxian.fruit.sync

/** Convert the server-verified identity directory to native rule identities;
 * matching display names alone is never sufficient. */
internal object DirectProfitRulesV115 {
    data class Rule(val nativeId: Long, val milliPercent: Long)
    data class Draft(val rules: List<Rule>, val centerId: Long)
    fun draft(partners: List<DirectBusinessV115Finance.Partner>, ratios: Map<String,String>, center: String,
              nativePartners: Map<Long,String>): Draft {
        val parsed = DirectBusinessV115FinanceForm.ratios(partners, ratios)
        val ids = partners.associate { p ->
            val id = p.nativeId.toLong().also { require(it > 0 && it.toString() == p.nativeId) }
            require(nativePartners[id] == p.name) { "合伙人资料尚未同步一致" }
            p.id to id
        }
        require(ids.size == partners.size && ids.values.toSet() == nativePartners.keys && ids.values.distinct().size == ids.size)
        return Draft(parsed.map { Rule(ids.getValue(it.partner), it.milliPercent) }, ids.getValue(center))
    }
    fun canWrite(pendingChanges: Int, conflicts: Int, journalPending: Boolean, current: Boolean): Boolean =
        pendingChanges == 0 && conflicts == 0 && !journalPending && current
}
