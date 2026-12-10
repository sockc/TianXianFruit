package com.tianxian.fruit.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SharedBusinessVisibilityPolicyTest {
    private val p=SharedBusinessVisibilityPolicy
    @Test fun excludesBeforeAcceptanceGapFutureAndInactiveGrant() {
        val periods=listOf(SharedBusinessVisibilityPolicy.Period("2026-12-01","2026-12-06"),SharedBusinessVisibilityPolicy.Period("2026-12-09",null))
        for (d in listOf("2026-11-30","2026-12-06","2026-12-08","2026-12-12"))
            assertFalse(p.mayPull(d,"2026-12-11",true,periods))
        for (d in listOf("2026-12-01","2026-12-05","2026-12-09","2026-12-11"))
            assertTrue(p.mayPull(d,"2026-12-11",true,periods))
        assertFalse(p.mayPull("2026-12-10","2026-12-11",false,periods))
        assertFalse(p.mayPull("2026-12-10","2026-12-11",true,emptyList()))
    }
    private fun state()=JSONObject().put("book_id","source").put("business_day","2026-12-10")
        .put("server_day","2026-12-11").put("default_enabled",true)
        .put("current_default_enabled",false).put("default_revision",2).put("effective_day","2026-12-12")
        .put("records",JSONArray().put(JSONObject().put("original_record_id","record").put("row_version",1)
            .put("enabled",false).put("revision",0)))
    @Test fun configuredDefaultDoesNotOverrideRecordState() {
        val own=p.ownState(state(),"source","2026-12-10")
        assertTrue(own.defaultEnabled)
        assertFalse(own.currentDefaultEnabled)
        assertFalse(own.records.single().enabled)
        assertEquals("2026-12-12",own.effectiveDay)
    }
    @Test fun rejectsMismatchedIdentityAndDuplicateRows() {
        assertTrue(runCatching { p.ownState(state(),"other","2026-12-10") }.isFailure)
        assertTrue(runCatching { p.ownState(state(),"source","2026-12-09") }.isFailure)
        val dup=state()
        dup.getJSONArray("records").put(dup.getJSONArray("records").getJSONObject(0))
        assertTrue(runCatching { p.ownState(dup,"source","2026-12-10") }.isFailure)
    }
}
