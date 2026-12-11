package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class SharedBusinessCachePolicyV129Test {
    private val p=SharedBusinessCachePolicyV129
    private val serverDay="2026-12-11"
    private val scope=SharedBusinessCachePolicyV129.Scope(true,5L,
        listOf(SharedBusinessVisibilityPolicy.Period("2026-01-01","2026-06-01"),
            SharedBusinessVisibilityPolicy.Period("2026-07-01",null)))

    @Test fun oldAuthorizedHistoryDoesNotExpire() {
        assertTrue(p.visible(true,"2026-01-01",5,serverDay,scope,true))
        assertTrue(p.visible(true,"2026-12-11",5,serverDay,scope,true))
    }
    @Test fun missingOrInactiveGrantDeniesPersistedSnapshot() {
        assertFalse(p.visible(true,"2026-12-01",5,serverDay,null,true))
        assertFalse(p.visible(true,"2026-12-01",5,serverDay,scope.copy(active=false),true))
    }
    @Test fun revisionMismatchNeverReusesOldAuthorization() {
        assertFalse(p.visible(true,"2026-12-01",4,serverDay,scope,true))
        assertFalse(p.visible(true,"2026-12-01",6,serverDay,scope,true))
        assertFalse(p.visible(true,"2026-12-01",0,serverDay,scope,true))
    }
    @Test fun gapsBeforeInvitationAndFutureDatesDenied() {
        assertFalse(p.visible(true,"2025-12-31",5,serverDay,scope,true))
        assertFalse(p.visible(true,"2026-06-01",5,serverDay,scope,true))
        assertFalse(p.visible(true,"2026-12-12",5,serverDay,scope,true))
    }
    @Test fun previouslyValidatedLegacyCacheCanBeReadOnlyWithoutManifest() {
        assertTrue(p.visible(true,"2026-01-01",5,null,null,false))
        assertFalse(p.visible(false,"2026-01-01",5,null,null,false))
        assertFalse(p.visible(false,"2026-12-11",5,serverDay,scope,true))
    }
    @Test fun transportAndServerFailuresKeepDisplayCache() {
        for(status in listOf(null,408,429,500,502,503,504)) {
            assertEquals(SharedBusinessCachePolicyV129.ReadFailure.KEEP_READ_ONLY,p.readFailure(status))
            assertEquals(SharedBusinessCachePolicyV129.ReadFailure.KEEP_READ_ONLY,p.readFailure(status,true))
        }
    }
    @Test fun explicitDenialHasNarrowScope() {
        val f=SharedBusinessCachePolicyV129.ReadFailure.CLEAR_ACCOUNT
        assertEquals(f,p.readFailure(401))
        assertEquals(f,p.readFailure(403,true))
        assertEquals(f,p.readFailure(404,true))
        assertEquals(SharedBusinessCachePolicyV129.ReadFailure.REMOVE_SOURCE,p.readFailure(403))
        for(status in listOf(404,409,422))
            assertEquals(SharedBusinessCachePolicyV129.ReadFailure.REMOVE_DAY,p.readFailure(status))
    }
}
