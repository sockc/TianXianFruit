package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class LegacySharedDeletePreviewPolicyTest {
    private val summary=SharedOwnSummary(1L,false,"0.00","800.00","800.00",false,1,emptyList())
    private val grant=UnifiedGrant("source","recipient",SharingModule.BUSINESS,"ACTIVE",SharingAccess.EDIT,false,1L)
    private val row=SharedBusinessRow("original","高山","800.00",1L,true,"target","reference",1L,true,true)
    private fun allowed(deleting:Boolean=true,historical:Boolean=true,s:SharedOwnSummary=summary,g:UnifiedGrant=grant,r:SharedBusinessRow=row)=
        LegacySharedDeletePreviewPolicy.allowed(deleting,historical,s,g,r,"target")
    @Test fun exactHistoricalDeletePreviewOnly(){
        assertTrue(allowed())
        assertFalse(allowed(deleting=false))
        assertFalse(allowed(historical=false))
        assertFalse(allowed(s=summary.copy(current=true)))
        assertFalse(allowed(s=summary.copy(hasOwn=true)))
        assertFalse(allowed(s=summary.copy(sources=2)))
        assertFalse(allowed(s=summary.copy(closedReference=true)))
    }
    @Test fun noUnverifiedIdentityOrMoney(){
        assertFalse(allowed(r=row.copy(revenue="801.00")))
        assertFalse(allowed(r=row.copy(referenceSourceVersion=2L)))
        assertFalse(allowed(r=row.copy(targetStoreId="other")))
        assertFalse(allowed(r=row.copy(mapped=false)))
        assertFalse(allowed(r=row.copy(directOriginal=false)))
        assertFalse(allowed(g=grant.copy(access=SharingAccess.NONE)))
        assertFalse(allowed(s=summary.copy(own="1.00")))
    }
}
