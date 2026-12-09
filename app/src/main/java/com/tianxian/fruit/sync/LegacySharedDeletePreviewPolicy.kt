package com.tianxian.fruit.sync

import java.math.BigDecimal

/** Client admission to a delete confirmation preview, NOT authorization to mutate.
 * The server rechecks the linked aggregate, collector details, finance and versions.
 * Never use this for a current-day record, normal editing, or a mixed aggregate. */
internal object LegacySharedDeletePreviewPolicy {
    fun allowed(deleting:Boolean,historical:Boolean,summary:SharedOwnSummary,grant:UnifiedGrant,row:SharedBusinessRow,store:String):Boolean {
        if(!deleting || !historical || summary.current || summary.hasOwn || summary.closedReference ||
            summary.sources!=1 || summary.version<=0L || grant.state!="ACTIVE" || grant.module!=SharingModule.BUSINESS ||
            grant.access!=SharingAccess.EDIT || grant.revision<=0L || grant.source==grant.recipient ||
            !row.directOriginal || !row.referenceKnown || row.referenceRecordId.isNullOrBlank() ||
            !row.mapped || row.targetStoreId!=store || row.version<=0L || row.referenceSourceVersion!=row.version) return false
        return runCatching {
            val own=BigDecimal(summary.own)
            val total=BigDecimal(summary.total)
            own.signum()==0 && total.signum()>0 && total.compareTo(BigDecimal(summary.shared))==0 &&
                total.compareTo(BigDecimal(row.revenue))==0
        }.getOrDefault(false)
    }
}
