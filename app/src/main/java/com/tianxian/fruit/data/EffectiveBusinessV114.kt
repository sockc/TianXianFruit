package com.tianxian.fruit.data

import java.time.LocalDate

/**
 * V114 RC1 read-only reference projection. No production caller or database
 * migration yet. Inputs must come from an authenticated, verified adapter,
 * not shared UI cache. Money is integral fen, not floating point.
 */
internal object EffectiveBusinessV114 {
    private fun id(value:String) {
        require(value.isNotBlank() && value.length<=80 && value==value.trim()) {"IDENTITY"}
    }
    private fun sum(values:Iterable<Long>):Long=values.fold(0L) { a,b ->
        require(b>=0) {"NEGATIVE_VALUE"}
        Math.addExact(a,b)
    }
    data class Scope(val book:String,val day:String) {
        init { id(book);require(LocalDate.parse(day).toString()==day) {"BUSINESS_DAY"} }
    }
    data class SourceKey(val book:String,val record:String) {
        init { id(book);id(record) }
    }
    data class Split(val partner:String,val wechat:Long,val alipay:Long,val cash:Long) {
        val amount:Long=sum(listOf(wechat,alipay,cash))
        init { id(partner);require(amount>0) {"EMPTY_SPLIT"} }
    }
    class Amounts(val wechat:Long,val alipay:Long,val cash:Long,val expense:Long,
        val payer:String?,splits:List<Split>,val opening:Long=0,val closing:Long=0,val customers:Long=0) {
        val splits:List<Split> = java.util.Collections.unmodifiableList(splits.toList())
        val revenue:Long=sum(listOf(wechat,alipay,cash))
        init {
            require(listOf(expense,opening,closing,customers).all { it>=0 }) {"NEGATIVE_VALUE"}
            payer?.let(::id)
            require(expense==0L || payer!=null) {"EXPENSE_PAYER_REQUIRED"}
            require(this.splits.map { it.partner }.distinct().size==this.splits.size) {"DUPLICATE_PARTNER"}
            require(sum(this.splits.map { it.wechat })==wechat &&
                sum(this.splits.map { it.alipay })==alipay &&
                sum(this.splits.map { it.cash })==cash) {"SPLIT_CHANNEL_MISMATCH"}
        }
    }
    data class Accepted(val scope:Scope,val key:SourceKey,val sourceVersion:Long,val grantRevision:Long,
        val mappingRevision:Long,val sourceLocation:String,val localLocation:String?,val amounts:Amounts) {
        init {
            id(sourceLocation);localLocation?.let(::id)
            require(listOf(sourceVersion,grantRevision,mappingRevision).all { it>0 }) {"VERSION_REQUIRED"}
            require(amounts.opening==0L && amounts.closing==0L && amounts.customers==0L) {"SHARED_NON_INCOME_FIELDS"}
        }
    }
    enum class State { NOT_INCLUDED,EXCLUDED,INCLUDED_CURRENT,INCLUDED_PENDING_UPDATE,INCLUDED_REVIEW }
    data class Reference(val scope:Scope,val key:SourceKey,val accepted:Accepted?,
        val observedVersion:Long?,val observedRevenue:Long?,val excluded:Boolean=false) {
        init {
            require((observedVersion==null)==(observedRevenue==null)) {"OBSERVATION_PAIR"}
            if(observedVersion!=null) require(observedVersion>0 && requireNotNull(observedRevenue)>=0) {"OBSERVATION_INVALID"}
            if(accepted!=null) {
                require(accepted.scope==scope && accepted.key==key && !excluded) {"ACCEPTED_IDENTITY"}
                if(observedVersion==accepted.sourceVersion) require(observedRevenue==accepted.amounts.revenue) {"SOURCE_VERSION_CONTENT_CHANGED"}
            }
        }
        val state:State get()=when {
            accepted==null -> if(excluded) State.EXCLUDED else State.NOT_INCLUDED
            observedVersion==null || observedVersion<accepted.sourceVersion -> State.INCLUDED_REVIEW
            observedVersion==accepted.sourceVersion -> State.INCLUDED_CURRENT
            else -> State.INCLUDED_PENDING_UPDATE
        }
    }
    // An opaque retained legacy group stays in its original form until a verified
    // atomic migration. Every embedded source identity must be enumerated.
    class Native(val scope:Scope,val record:String,val location:String,val amounts:Amounts,
        embedded:List<SourceKey> = emptyList()) {
        val embedded:List<SourceKey> = java.util.Collections.unmodifiableList(embedded.toList())
        init {
            id(record);id(location)
            require(this.embedded.distinct().size==this.embedded.size) {"DUPLICATE_EMBEDDED"}
        }
    }
    enum class Origin { OWN,LEGACY,SHARED }
    data class Location(val sourceBook:String?,val identity:String)
    data class Component(val origin:Origin,val record:String,val sourceBook:String?,val location:Location,val amounts:Amounts)
    class Projection(val scope:Scope,components:List<Component>) {
        val components:List<Component> = java.util.Collections.unmodifiableList(components.toList())
        val revenue=sum(this.components.map { it.amounts.revenue })
        val expense=sum(this.components.map { it.amounts.expense })
        val locations:Set<Location> get()=components.map { it.location }.toSet()
        fun receipts():Map<String,Long> = components.flatMap { it.amounts.splits }
            .groupBy { it.partner }.mapValues { (_,splits)->sum(splits.map { it.amount }) }
        fun expenses():Map<String,Long> = components.map { it.amounts }.filter { it.expense>0 }
            .groupBy { requireNotNull(it.payer) }.mapValues { (_,rows)->sum(rows.map { it.expense }) }
    }
    fun project(scope:Scope,native:List<Native>,references:List<Reference>):Projection {
        require(native.all { it.scope==scope } && references.all { it.scope==scope }) {"SCOPE_MISMATCH"}
        require(native.map { it.record }.distinct().size==native.size) {"DUPLICATE_NATIVE"}
        require(native.map { it.location }.distinct().size==native.size) {"DUPLICATE_NATIVE_LOCATION"}
        val embedded=native.flatMap { it.embedded }
        require(embedded.distinct().size==embedded.size) {"DUPLICATE_EMBEDDED"}
        val keys=references.map { it.key }
        require(keys.distinct().size==keys.size) {"DUPLICATE_REFERENCE"}
        require((embedded+keys).none { it.book==scope.book }) {"SELF_REFERENCE"}
        require(embedded.toSet().intersect(keys.toSet()).isEmpty()) {"LEGACY_REFERENCE_OVERLAP"}
        val result=Projection(scope,native.map {
            Component(if(it.embedded.isEmpty()) Origin.OWN else Origin.LEGACY,it.record,null,Location(null,it.location),it.amounts)
        }+references.mapNotNull { r ->
            r.accepted?.let { a ->
                Component(Origin.SHARED,a.key.record,a.key.book,
                    if(a.localLocation!=null) Location(null,a.localLocation) else Location(a.key.book,a.sourceLocation),a.amounts)
            }
        })
        result.receipts();result.expenses()
        return result
    }
}
