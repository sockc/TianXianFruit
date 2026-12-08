package com.tianxian.fruit.sync

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Process-local display hints from authenticated import discovery. No write
 * permissions, persisted financial state or extra network requests. */
internal object SharedPurchaseImportStatusBus {
    internal data class Observation(val scope: String,val source: String,val date: String,
        val statuses: Map<String,String>,val observedAt: Long)
    private val signals=MutableSharedFlow<Observation>(extraBufferCapacity=8,onBufferOverflow=BufferOverflow.DROP_OLDEST)
    val events=signals.asSharedFlow()
    fun scope(session: CloudSession,book: String): String =
        SharedImportRecoveryPolicy.scope(session.baseUrl,session.username,session.token,book)
    fun publish(session: CloudSession,book: String,source: String,date: String,
        candidates: List<SimpleSharedPurchaseClient.ImportCandidate>) {
        val statuses=candidates.groupBy { it.orderId }.mapNotNull { (id,rows) ->
            rows.singleOrNull()?.let { id to it.status }
        }.toMap()
        if (statuses.isNotEmpty()) signals.tryEmit(Observation(scope(session,book),source,date,statuses,
            android.os.SystemClock.elapsedRealtime()))
    }
    fun label(status: String,localAccounted: Boolean): String = when(status) {
        "ALREADY_IMPORTED" -> if(localAccounted) "本机已入账" else "云端已入账 · 待同步"
        "READY_FOR_IMPORT" -> "待自动入账"
        "READY_FOR_CORRECTION" -> "来源已修改 · 待更正"
        "READY_FOR_RETRACTION" -> "来源已删除 · 待撤销"
        "ALREADY_RETRACTED" -> "云端已撤销 · 待同步"
        "DISABLED" -> "未开启自动入账"
        "PAYER_UNVERIFIED","PAYER_MAPPING_REQUIRED" -> "采购人待映射"
        "SETTLEMENT_PROTECTED","SOURCE_CHANGED_PROTECTED_REVIEW" -> "结算或入账设置保护"
        "PRODUCT_UNVERIFIED","PRODUCT_MAPPING_REQUIRED","PRODUCT_IDENTITY_REVIEW" -> "商品待核对"
        "SOURCE_NOT_FINALIZED","ORDER_NOT_FULLY_SYNCED" -> "等待来源整单同步"
        "POSSIBLE_EXISTING_PURCHASE_REVIEW" -> "可能重复采购 · 待核对"
        "HISTORICAL_OR_UNVERIFIED" -> "历史采购或时间待核对"
        else -> "入账异常 · 待核对"
    }
}
